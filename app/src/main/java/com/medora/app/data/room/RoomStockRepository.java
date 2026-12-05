package com.medora.app.data.room;

import androidx.annotation.Nullable;

import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.DoseStatus;
import com.medora.app.domain.RefillPrediction;
import com.medora.app.domain.RefillPredictionCalculator;
import com.medora.app.domain.StockEstimateCalculator;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;

/** Room-backed stock estimation, refill logging, and prediction helper. Call off the main thread. */
public final class RoomStockRepository {
    public static final class StockSummary {
        @Nullable public final Integer currentRemaining;
        public final boolean estimatedFromDoses;
        public final RefillPrediction prediction;
        public final List<StockEventEntity> recentEvents;

        public StockSummary(@Nullable Integer currentRemaining, boolean estimatedFromDoses,
                            RefillPrediction prediction, List<StockEventEntity> recentEvents) {
            this.currentRemaining = currentRemaining;
            this.estimatedFromDoses = estimatedFromDoses;
            this.prediction = prediction;
            this.recentEvents = recentEvents;
        }
    }

    private final MedicationDao dao;

    public RoomStockRepository(MedicationDao dao) {
        this.dao = dao;
    }

    public StockSummary computeForMedication(MedicationEntity med,
                                             List<MedicationScheduleEntity> activeSchedules,
                                             long nowMs,
                                             ZoneId zone) {
        Integer remaining = med.stockCount;
        boolean estimatedFromDoses = false;
        Instant nowInstant = Instant.ofEpochMilli(nowMs);

        if (med.stockCount != null && med.stockUnitsPerDose != null
                && med.stockUnitsPerDose > 0 && med.stockBaselineAtEpochMs != null) {
            List<DoseOccurrence> stockRecords = new ArrayList<>();
            for (DoseOccurrenceEntity dose : dao.stockTakenOccurrences(med.medicationId, med.stockBaselineAtEpochMs, nowMs)) {
                stockRecords.add(new DoseOccurrence(dose.occurrenceId, dose.medicationId,
                        Instant.ofEpochMilli(dose.scheduledAtEpochMs),
                        Instant.ofEpochMilli(dose.recordedAtEpochMs == null ? dose.scheduledAtEpochMs : dose.recordedAtEpochMs),
                        DoseStatus.TAKEN));
            }
            OptionalInt estimated = StockEstimateCalculator.estimateRemaining(
                    med.stockCount, med.stockUnitsPerDose,
                    Instant.ofEpochMilli(med.stockBaselineAtEpochMs), nowInstant, stockRecords);
            if (estimated.isPresent()) {
                remaining = estimated.getAsInt();
                estimatedFromDoses = true;
            }
        }

        long windowStartMs = nowInstant.minus(14, ChronoUnit.DAYS).toEpochMilli();
        List<DoseOccurrence> recent = new ArrayList<>();
        for (DoseOccurrenceEntity row : dao.recentOccurrencesForMedication(med.medicationId, windowStartMs, nowMs)) {
            DoseStatus status = DoseStatus.valueOf(row.status);
            Instant recordedAt = status == DoseStatus.UNCONFIRMED ? null
                    : Instant.ofEpochMilli(row.recordedAtEpochMs == null ? row.scheduledAtEpochMs : row.recordedAtEpochMs);
            recent.add(new DoseOccurrence(row.occurrenceId, row.medicationId,
                    Instant.ofEpochMilli(row.scheduledAtEpochMs), recordedAt, status));
        }

        LocalDate today = nowInstant.atZone(zone).toLocalDate();
        LocalDate courseEnd = med.endDateEpochDay == null ? null : LocalDate.ofEpochDay(med.endDateEpochDay);
        int activeScheduleCount = 0;
        if (activeSchedules != null) {
            for (MedicationScheduleEntity s : activeSchedules) {
                if (!s.active) continue;
                if (s.effectiveThroughEpochDay != null && s.effectiveThroughEpochDay < today.toEpochDay()) continue;
                activeScheduleCount++;
            }
        }

        RefillPrediction prediction = RefillPredictionCalculator.predict(
                remaining,
                med.stockUnitsPerDose,
                activeScheduleCount,
                med.paused,
                today,
                courseEnd,
                med.lowStockThreshold,
                med.refillLeadDays,
                nowInstant,
                recent);

        List<StockEventEntity> events = dao.recentStockEvents(med.medicationId);
        return new StockSummary(remaining, estimatedFromDoses, prediction, events);
    }

    @Nullable
    public MedicationEntity recordRefill(String medicationId, int addedUnits,
                                         @Nullable Long nextReminderAtEpochMs,
                                         @Nullable String note, long nowMs, ZoneId zone) {
        if (addedUnits < 1) throw new IllegalArgumentException("Added refill units must be at least 1");
        MedicationEntity med = dao.medication(medicationId);
        if (med == null) return null;

        StockSummary current = computeForMedication(med, dao.activeSchedules(medicationId), nowMs, zone);
        int base = current.currentRemaining == null ? 0 : Math.max(0, current.currentRemaining);
        int newBaseline = base + addedUnits;

        med.stockCount = newBaseline;
        med.stockBaselineAtEpochMs = nowMs;
        med.lastRefillQuantity = addedUnits;
        med.lastRefilledAtEpochMs = nowMs;
        med.refillReminderAtEpochMs = nextReminderAtEpochMs;
        if (med.stockUnitLabel == null || med.stockUnitLabel.trim().isEmpty()) {
            med.stockUnitLabel = defaultUnit(med.dosageForm);
        }
        med.updatedAtEpochMs = nowMs;

        StockEventEntity event = new StockEventEntity(
                UUID.randomUUID().toString(),
                medicationId,
                StockEventEntity.TYPE_REFILL,
                addedUnits,
                newBaseline,
                nowMs,
                note);
        dao.applyStockBaselineChange(med, event);
        return med;
    }

    @Nullable
    public MedicationEntity updateManualCount(String medicationId, int countedUnits,
                                              @Nullable String note, long nowMs, ZoneId zone) {
        if (countedUnits < 0) throw new IllegalArgumentException("Counted units cannot be negative");
        MedicationEntity med = dao.medication(medicationId);
        if (med == null) return null;

        StockSummary current = computeForMedication(med, dao.activeSchedules(medicationId), nowMs, zone);
        int prev = current.currentRemaining == null ? 0 : current.currentRemaining;
        String eventType = med.stockCount == null ? StockEventEntity.TYPE_INITIAL : StockEventEntity.TYPE_MANUAL_ADJUSTMENT;

        med.stockCount = countedUnits;
        med.stockBaselineAtEpochMs = nowMs;
        if (med.stockUnitLabel == null || med.stockUnitLabel.trim().isEmpty()) {
            med.stockUnitLabel = defaultUnit(med.dosageForm);
        }
        med.updatedAtEpochMs = nowMs;

        StockEventEntity event = new StockEventEntity(
                UUID.randomUUID().toString(),
                medicationId,
                eventType,
                countedUnits - prev,
                countedUnits,
                nowMs,
                note);
        dao.applyStockBaselineChange(med, event);
        return med;
    }

    private static String defaultUnit(String form) {
        if ("Liquid".equalsIgnoreCase(form)) return "bottles";
        if ("Capsule".equalsIgnoreCase(form)) return "capsules";
        return "tablets";
    }
}
