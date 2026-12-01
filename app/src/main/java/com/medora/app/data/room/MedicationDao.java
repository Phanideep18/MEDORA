package com.medora.app.data.room;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Update;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import java.util.List;

@Dao
public abstract class MedicationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertMedication(MedicationEntity medication);

    @Update
    public abstract int updateMedication(MedicationEntity medication);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract long insertMedicationIfAbsent(MedicationEntity medication);

    @Update
    public abstract int updateSchedule(MedicationScheduleEntity schedule);

    @Update
    public abstract int updateOccurrence(DoseOccurrenceEntity occurrence);

    @Transaction
    public void saveMedicationAndSchedules(MedicationEntity medication, List<MedicationScheduleEntity> replacements,
                                           boolean isNew, long previousThroughEpochDay, long nowEpochMs) {
        if (isNew) {
            insertMedication(medication);
            insertSchedules(replacements);
            return;
        }
        updateMedication(medication);
        List<MedicationScheduleEntity> active = activeSchedules(medication.medicationId);
        List<MedicationScheduleEntity> toInsert = new java.util.ArrayList<>(replacements);
        for (MedicationScheduleEntity old : active) {
            MedicationScheduleEntity sameTime = null;
            for (MedicationScheduleEntity candidate : replacements) {
                if (candidate.localTime.equals(old.localTime)) { sameTime = candidate; break; }
            }
            if (sameTime == null) {
                deleteFutureUnconfirmedForSchedule(old.scheduleId, nowEpochMs);
                endSchedule(old.scheduleId, previousThroughEpochDay);
            } else {
                updateScheduleEndDate(old.scheduleId, sameTime.effectiveThroughEpochDay);
                toInsert.remove(sameTime);
            }
        }
        if (!toInsert.isEmpty()) insertSchedules(toInsert);
    }

    @Transaction
    public void pauseMedication(String medicationId, long nowEpochMs, long throughDay) {
        for (MedicationScheduleEntity row : activeSchedules(medicationId)) {
            deleteFutureUnconfirmedForSchedule(row.scheduleId, nowEpochMs);
            endSchedule(row.scheduleId, throughDay);
        }
        setPaused(medicationId, true, nowEpochMs, nowEpochMs);
    }

    @Transaction
    public void resumeMedication(String medicationId, List<MedicationScheduleEntity> replacements, long nowEpochMs) {
        setPaused(medicationId, false, null, nowEpochMs);
        if (!replacements.isEmpty()) insertSchedules(replacements);
    }

    @Transaction
    public void archiveMedication(String medicationId, long archivedAt, long throughDay) {
        for (MedicationScheduleEntity row : activeSchedules(medicationId)) {
            deleteFutureUnconfirmedForSchedule(row.scheduleId, archivedAt);
            endSchedule(row.scheduleId, throughDay);
        }
        setArchived(medicationId, true, archivedAt, archivedAt);
    }

    @Transaction
    public void restoreMedication(String medicationId, List<MedicationScheduleEntity> replacements, long updatedAt) {
        setArchived(medicationId, false, null, updatedAt);
        if (!replacements.isEmpty()) insertSchedules(replacements);
    }

    @Query("SELECT * FROM medications ORDER BY archived ASC, name COLLATE NOCASE")
    public abstract List<MedicationEntity> allMedications();

    @Query("SELECT * FROM medication_schedules ORDER BY medicationId, effectiveFromEpochDay, localTime")
    public abstract List<MedicationScheduleEntity> allSchedules();

    @Query("SELECT * FROM dose_occurrences ORDER BY scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> allOccurrences();

    /** Applies a deduplicated cloud snapshot without replacing parent rows or deleting historical outcomes. */
    @Transaction
    public void mergeCloudSnapshot(List<MedicationEntity> medications,
            List<MedicationScheduleEntity> schedules, List<DoseOccurrenceEntity> occurrences) {
        for (MedicationEntity row : medications) {
            if (updateMedication(row) == 0) insertMedicationIfAbsent(row);
        }
        for (MedicationScheduleEntity row : schedules) {
            if (updateSchedule(row) == 0) insertScheduleIfAbsent(row);
        }
        for (DoseOccurrenceEntity row : occurrences) {
            DoseOccurrenceEntity existing = findOccurrence(row.occurrenceId);
            if (existing == null) insertOccurrenceIfAbsent(row); else updateOccurrence(row);
        }
    }

    @Query("SELECT * FROM medications WHERE medicationId = :medicationId LIMIT 1")
    public abstract MedicationEntity medication(String medicationId);

    @Query("SELECT * FROM medication_schedules WHERE medicationId = :medicationId ORDER BY localTime")
    public abstract List<MedicationScheduleEntity> schedulesForMedication(String medicationId);

    @Query("SELECT * FROM medication_schedules WHERE medicationId = :medicationId AND effectiveThroughEpochDay = :day ORDER BY effectiveFromEpochDay DESC, localTime")
    public abstract List<MedicationScheduleEntity> schedulesEndingOn(String medicationId, long day);

    @Query("SELECT * FROM dose_occurrences WHERE medicationId = :medicationId ORDER BY scheduledAtEpochMs DESC")
    public abstract List<DoseOccurrenceEntity> occurrencesForMedication(String medicationId);

    @Query("SELECT * FROM dose_occurrences WHERE medicationId = :medicationId AND scheduledAtEpochMs >= :fromEpochMs AND scheduledAtEpochMs <= :toEpochMs ORDER BY scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> recentOccurrencesForMedication(String medicationId, long fromEpochMs, long toEpochMs);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract long insertStockEvent(StockEventEntity event);

    @Query("SELECT * FROM stock_events WHERE medicationId = :medicationId ORDER BY createdAtEpochMs DESC LIMIT 20")
    public abstract List<StockEventEntity> recentStockEvents(String medicationId);

    @Transaction
    public void applyStockBaselineChange(MedicationEntity medication, StockEventEntity event) {
        updateMedication(medication);
        if (event != null) insertStockEvent(event);
    }

    @Query("SELECT d.* FROM dose_occurrences AS d " +
            "INNER JOIN medication_schedules AS s ON s.scheduleId = d.scheduleId " +
            "INNER JOIN medications AS m ON m.medicationId = d.medicationId " +
            "WHERE d.medicationId = :medicationId AND d.status = 'TAKEN' " +
            "AND d.scheduledAtEpochMs >= :baselineAt AND d.scheduledAtEpochMs <= :now " +
            "AND d.scheduledLocalDateEpochDay >= s.effectiveFromEpochDay " +
            "AND (s.effectiveThroughEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= s.effectiveThroughEpochDay) " +
            "AND (m.endDateEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= m.endDateEpochDay) " +
            "AND (m.archived = 0 OR (m.archivedAtEpochMs IS NOT NULL AND m.archivedAtEpochMs > d.scheduledAtEpochMs)) " +
            "AND (m.paused = 0 OR (m.pausedAtEpochMs IS NOT NULL AND m.pausedAtEpochMs >= d.scheduledAtEpochMs)) " +
            "ORDER BY d.scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> stockTakenOccurrences(String medicationId, long baselineAt, long now);

    @Query("SELECT * FROM dose_occurrences WHERE scheduledAtEpochMs >= :startInclusive AND scheduledAtEpochMs < :endExclusive AND scheduledAtEpochMs <= :now ORDER BY scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> occurrencesInPeriod(long startInclusive, long endExclusive, long now);

    @Query("SELECT * FROM dose_occurrences WHERE scheduledAtEpochMs >= :startInclusive AND scheduledAtEpochMs < :endExclusive ORDER BY scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> occurrencesInScheduledWindow(long startInclusive, long endExclusive);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertSchedule(MedicationScheduleEntity schedule);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract long insertScheduleIfAbsent(MedicationScheduleEntity schedule);

    @Insert(onConflict = OnConflictStrategy.ABORT)
    public abstract void insertSchedules(List<MedicationScheduleEntity> schedules);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract long insertOccurrenceIfAbsent(DoseOccurrenceEntity occurrence);

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public abstract long[] insertOccurrences(List<DoseOccurrenceEntity> occurrences);

    @Query("SELECT * FROM dose_occurrences WHERE occurrenceId = :occurrenceId LIMIT 1")
    public abstract DoseOccurrenceEntity findOccurrence(String occurrenceId);

    @Query("SELECT d.* FROM dose_occurrences AS d " +
            "INNER JOIN medication_schedules AS s ON s.scheduleId = d.scheduleId " +
            "INNER JOIN medications AS m ON m.medicationId = d.medicationId " +
            "WHERE d.scheduledAtEpochMs >= :startInclusive AND d.scheduledAtEpochMs < :endExclusive " +
            "AND d.scheduledAtEpochMs <= :now " +
            "AND d.scheduledLocalDateEpochDay >= s.effectiveFromEpochDay " +
            "AND (s.effectiveThroughEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= s.effectiveThroughEpochDay) " +
            "AND (m.endDateEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= m.endDateEpochDay) " +
            "AND (m.archived = 0 OR (m.archivedAtEpochMs IS NOT NULL AND m.archivedAtEpochMs > d.scheduledAtEpochMs)) " +
            "AND (m.paused = 0 OR (m.pausedAtEpochMs IS NOT NULL AND m.pausedAtEpochMs >= d.scheduledAtEpochMs)) " +
            "ORDER BY d.scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> dueOccurrences(long startInclusive, long endExclusive, long now);

    @Query("UPDATE dose_occurrences SET status = :status, recordedAtEpochMs = :recordedAt WHERE occurrenceId = :occurrenceId AND status = 'UNCONFIRMED' AND recordedAtEpochMs IS NULL AND :status IN ('TAKEN', 'MARKED_NOT_TAKEN')")
    public abstract int recordOutcomeOnce(String occurrenceId, String status, long recordedAt);

    @Query("UPDATE dose_occurrences SET scheduledAtEpochMs = :scheduledAt WHERE occurrenceId = :occurrenceId AND status = 'UNCONFIRMED' AND recordedAtEpochMs IS NULL AND scheduledAtEpochMs > :now")
    public abstract int rescheduleFutureUnconfirmed(String occurrenceId, long scheduledAt, long now);

    @Query("UPDATE dose_occurrences SET snoozedUntilEpochMs = :snoozedUntil WHERE occurrenceId = :occurrenceId")
    public abstract int setSnooze(String occurrenceId, Long snoozedUntil);

    @Query("SELECT * FROM medication_schedules WHERE medicationId = :medicationId AND active = 1 ORDER BY localTime")
    public abstract List<MedicationScheduleEntity> activeSchedules(String medicationId);

    @Query("UPDATE medication_schedules SET active = 0, effectiveThroughEpochDay = :lastDay WHERE scheduleId = :scheduleId")
    public abstract int endSchedule(String scheduleId, long lastDay);

    @Query("UPDATE medication_schedules SET effectiveThroughEpochDay = :endDay WHERE scheduleId = :scheduleId")
    public abstract int updateScheduleEndDate(String scheduleId, Long endDay);

    @Query("DELETE FROM dose_occurrences WHERE scheduleId = :scheduleId AND status = 'UNCONFIRMED' AND recordedAtEpochMs IS NULL AND scheduledAtEpochMs >= :now")
    public abstract int deleteFutureUnconfirmedForSchedule(String scheduleId, long now);

    @Query("UPDATE medications SET archived = :archived, archivedAtEpochMs = :archivedAt, updatedAtEpochMs = :updatedAt WHERE medicationId = :medicationId")
    public abstract int setArchived(String medicationId, boolean archived, Long archivedAt, long updatedAt);

    @Query("UPDATE medications SET paused = :paused, pausedAtEpochMs = :pausedAt, updatedAtEpochMs = :updatedAt WHERE medicationId = :medicationId")
    public abstract int setPaused(String medicationId, boolean paused, Long pausedAt, long updatedAt);

    @Query("UPDATE dose_occurrences SET status = :status, recordedAtEpochMs = :recordedAt WHERE occurrenceId = :occurrenceId AND status IN ('TAKEN', 'MARKED_NOT_TAKEN') AND :status IN ('TAKEN', 'MARKED_NOT_TAKEN')")
    public abstract int changeRecordedOutcome(String occurrenceId, String status, long recordedAt);

    @Query("SELECT d.* FROM dose_occurrences AS d " +
            "INNER JOIN medication_schedules AS s ON s.scheduleId = d.scheduleId " +
            "INNER JOIN medications AS m ON m.medicationId = d.medicationId " +
            "WHERE d.scheduledAtEpochMs >= :startInclusive AND d.scheduledAtEpochMs < :endExclusive " +
            "AND d.scheduledLocalDateEpochDay >= s.effectiveFromEpochDay " +
            "AND (s.effectiveThroughEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= s.effectiveThroughEpochDay) " +
            "AND (m.endDateEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= m.endDateEpochDay) " +
            "AND (" +
            "  (d.scheduledAtEpochMs <= :now " +
            "    AND (m.archived = 0 OR (m.archivedAtEpochMs IS NOT NULL AND m.archivedAtEpochMs > d.scheduledAtEpochMs)) " +
            "    AND (m.paused = 0 OR (m.pausedAtEpochMs IS NOT NULL AND m.pausedAtEpochMs >= d.scheduledAtEpochMs))) " +
            "  OR (d.scheduledAtEpochMs > :now AND m.archived = 0 AND m.paused = 0)" +
            ") " +
            "ORDER BY d.scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> calendarOccurrences(long startInclusive, long endExclusive, long now);

    @Query("SELECT d.* FROM dose_occurrences AS d INNER JOIN medication_schedules AS s ON s.scheduleId = d.scheduleId INNER JOIN medications AS m ON m.medicationId = d.medicationId WHERE d.scheduledAtEpochMs >= :startInclusive AND d.scheduledAtEpochMs < :endExclusive AND d.scheduledLocalDateEpochDay >= s.effectiveFromEpochDay AND (s.effectiveThroughEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= s.effectiveThroughEpochDay) AND (m.endDateEpochDay IS NULL OR d.scheduledLocalDateEpochDay <= m.endDateEpochDay) AND m.archived = 0 AND m.paused = 0 ORDER BY d.scheduledAtEpochMs")
    public abstract List<DoseOccurrenceEntity> plannedOccurrences(long startInclusive, long endExclusive);

    @Query("SELECT * FROM dose_occurrences WHERE occurrenceId = :occurrenceId LIMIT 1")
    public abstract DoseOccurrenceEntity occurrence(String occurrenceId);

    /** A schedule edit archives the old schedule and adds a new one; existing doses are untouched. */
    @Transaction
    public void replaceSchedule(MedicationScheduleEntity replacement, String oldScheduleId, long lastDay) {
        if (oldScheduleId != null) endSchedule(oldScheduleId, lastDay);
        insertSchedule(replacement);
    }
}
