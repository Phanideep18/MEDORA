package com.medora.app.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

/**
 * Computes non-prescriptive supply duration and refill date estimates from the user's
 * entered stock count, units per scheduled dose, active daily schedule, and optional
 * reported-taking history.
 */
public final class RefillPredictionCalculator {
    public static final int DEFAULT_REFILL_LEAD_DAYS = 5;
    public static final int CRITICAL_DAYS_THRESHOLD = 2;
    private static final int OBSERVED_WINDOW_DAYS = 14;
    private static final int MIN_OBSERVED_OUTCOMES = 7;

    private RefillPredictionCalculator() {}

    public static RefillPrediction predict(
            Integer remainingUnits,
            Integer unitsPerDose,
            int dailyScheduleCount,
            boolean paused,
            LocalDate today,
            LocalDate courseEndDate,
            Integer lowStockThreshold,
            Integer refillLeadDays,
            Instant now,
            List<DoseOccurrence> recentOccurrences) {
        Objects.requireNonNull(today, "today");
        int effectiveLeadDays = refillLeadDays == null ? DEFAULT_REFILL_LEAD_DAYS : Math.max(0, refillLeadDays);

        if (remainingUnits == null || unitsPerDose == null || unitsPerDose < 1) {
            return new RefillPrediction(remainingUnits, 0, effectiveLeadDays,
                    RefillPrediction.StockLevel.NO_ESTIMATE, null, null, null,
                    courseEndDate, false, null, null);
        }

        if (remainingUnits <= 0) {
            boolean courseEnded = courseEndDate != null && courseEndDate.isBefore(today);
            if (courseEnded) {
                return new RefillPrediction(remainingUnits, 0, effectiveLeadDays,
                        RefillPrediction.StockLevel.COVERED_THROUGH_END_DATE, null, null, null,
                        courseEndDate, true, null, null);
            }
            return new RefillPrediction(remainingUnits,
                    paused ? 0 : Math.max(0, dailyScheduleCount) * unitsPerDose,
                    effectiveLeadDays, RefillPrediction.StockLevel.DEPLETED,
                    0, today, today, courseEndDate, false, null, null);
        }

        boolean thresholdLow = lowStockThreshold != null && remainingUnits <= lowStockThreshold;
        boolean courseEnded = courseEndDate != null && courseEndDate.isBefore(today);
        if (courseEnded) {
            return new RefillPrediction(remainingUnits, 0, effectiveLeadDays,
                    RefillPrediction.StockLevel.COVERED_THROUGH_END_DATE, null, null, null,
                    courseEndDate, true, null, null);
        }

        if (paused || dailyScheduleCount <= 0) {
            RefillPrediction.StockLevel level = thresholdLow
                    ? RefillPrediction.StockLevel.LOW : RefillPrediction.StockLevel.SUFFICIENT;
            return new RefillPrediction(remainingUnits, 0, effectiveLeadDays,
                    level, null, null, null, courseEndDate, false, null, null);
        }

        int scheduledDailyUnits = dailyScheduleCount * unitsPerDose;
        int fullDays = remainingUnits / scheduledDailyUnits;
        LocalDate predictedRunOutDate = today.plusDays(fullDays);

        if (courseEndDate != null && predictedRunOutDate.isAfter(courseEndDate)) {
            return new RefillPrediction(remainingUnits, scheduledDailyUnits, effectiveLeadDays,
                    RefillPrediction.StockLevel.COVERED_THROUGH_END_DATE, fullDays,
                    predictedRunOutDate, null, courseEndDate, true, null, null);
        }

        LocalDate rawSuggested = predictedRunOutDate.minusDays(effectiveLeadDays);
        LocalDate suggestedRefillDate = rawSuggested.isBefore(today) ? today : rawSuggested;

        Double observedDailyUnits = null;
        Integer observedDaysRemaining = null;
        if (now != null && recentOccurrences != null && !recentOccurrences.isEmpty()) {
            Instant windowStart = now.minus(OBSERVED_WINDOW_DAYS, ChronoUnit.DAYS);
            int taken = 0;
            int recorded = 0;
            for (DoseOccurrence occ : recentOccurrences) {
                Instant at = occ.getScheduledAt();
                if (at.isBefore(windowStart) || at.isAfter(now)) continue;
                if (occ.getStatus() == DoseStatus.TAKEN) {
                    taken++;
                    recorded++;
                } else if (occ.getStatus() == DoseStatus.MARKED_NOT_TAKEN) {
                    recorded++;
                }
            }
            if (recorded >= MIN_OBSERVED_OUTCOMES && taken > 0) {
                double rate = (double) taken / recorded;
                double obsDaily = scheduledDailyUnits * rate;
                if (obsDaily > 0.01) {
                    observedDailyUnits = obsDaily;
                    observedDaysRemaining = (int) Math.floor(remainingUnits / obsDaily);
                }
            }
        }

        RefillPrediction.StockLevel level;
        if (fullDays <= CRITICAL_DAYS_THRESHOLD) {
            level = RefillPrediction.StockLevel.CRITICAL;
        } else if (thresholdLow || (effectiveLeadDays > 0 && fullDays <= effectiveLeadDays)) {
            level = RefillPrediction.StockLevel.LOW;
        } else {
            level = RefillPrediction.StockLevel.SUFFICIENT;
        }

        return new RefillPrediction(remainingUnits, scheduledDailyUnits, effectiveLeadDays,
                level, fullDays, predictedRunOutDate, suggestedRefillDate,
                courseEndDate, false, observedDailyUnits, observedDaysRemaining);
    }
}
