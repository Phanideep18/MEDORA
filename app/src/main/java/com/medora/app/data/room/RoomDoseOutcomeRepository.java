package com.medora.app.data.room;

import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.DoseStatus;
import com.medora.app.domain.AdherenceCalculator;
import com.medora.app.domain.AdherenceSummary;
import com.medora.app.data.DoseOutcomeRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Room-backed dose outcome storage. Call from a repository executor, never the main thread. */
public final class RoomDoseOutcomeRepository implements DoseOutcomeRepository {
    private final MedicationDao dao;

    public RoomDoseOutcomeRepository(MedicationDao dao) { this.dao = dao; }

    public void materializeOccurrences(List<DoseOccurrenceEntity> occurrences) {
        for (DoseOccurrenceEntity occurrence : occurrences) dao.insertOccurrenceIfAbsent(occurrence);
    }

    @Override public DoseOccurrence findByOccurrenceId(String occurrenceId) {
        DoseOccurrenceEntity row = dao.findOccurrence(occurrenceId);
        return row == null ? null : toDomain(row);
    }

    @Override public void recordOutcome(String occurrenceId, DoseStatus status, Instant recordedAt) {
        if (status == DoseStatus.UNCONFIRMED) throw new IllegalArgumentException("UNCONFIRMED is not a reported outcome");
        if (recordedAt == null) throw new IllegalArgumentException("recordedAt is required");
        int changed = dao.recordOutcomeOnce(occurrenceId, status.name(), recordedAt.toEpochMilli());
        if (changed != 1) throw new IllegalStateException("Unknown occurrence or outcome already recorded: " + occurrenceId);
    }

    public void snooze(String occurrenceId, Instant until) {
        int changed = dao.setSnooze(occurrenceId, until == null ? null : until.toEpochMilli());
        if (changed != 1) throw new IllegalArgumentException("Unknown occurrence: " + occurrenceId);
    }

    public List<DoseOccurrence> loadEligibleDue(long startInclusive, long endExclusive, long now) {
        List<DoseOccurrence> result = new ArrayList<>();
        for (DoseOccurrenceEntity row : dao.dueOccurrences(startInclusive, endExclusive, now)) result.add(toDomain(row));
        return result;
    }

    /** Single reporting path for Home, Insights, and caregiver summaries. */
    public AdherenceSummary summarize(Instant startInclusive, Instant endExclusive, Instant now) {
        return AdherenceCalculator.summarize(loadEligibleDue(startInclusive.toEpochMilli(),
                endExclusive.toEpochMilli(), now.toEpochMilli()), startInclusive, endExclusive, now);
    }

    private static DoseOccurrence toDomain(DoseOccurrenceEntity row) {
        return new DoseOccurrence(row.occurrenceId, row.medicationId,
                Instant.ofEpochMilli(row.scheduledAtEpochMs),
                row.recordedAtEpochMs == null ? null : Instant.ofEpochMilli(row.recordedAtEpochMs),
                DoseStatus.valueOf(row.status));
    }
}
