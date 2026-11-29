package com.medora.app.data.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "dose_occurrences",
        foreignKeys = {
            @ForeignKey(entity = MedicationEntity.class, parentColumns = "medicationId", childColumns = "medicationId", onDelete = ForeignKey.RESTRICT),
            @ForeignKey(entity = MedicationScheduleEntity.class, parentColumns = "scheduleId", childColumns = "scheduleId", onDelete = ForeignKey.RESTRICT)
        },
        indices = {@Index(value = {"medicationId", "scheduledAtEpochMs"}, unique = true), @Index("scheduledAtEpochMs"), @Index("scheduleId")})
public class DoseOccurrenceEntity {
    @PrimaryKey @NonNull public String occurrenceId;
    @NonNull public String medicationId;
    @NonNull public String scheduleId;
    public long scheduledLocalDateEpochDay;
    public long scheduledAtEpochMs;
    /** Null until the user explicitly records an outcome. */
    public Long recordedAtEpochMs;
    @NonNull public String status;
    /** Reminder state is stored separately from outcome status. */
    public Long snoozedUntilEpochMs;

    public DoseOccurrenceEntity(@NonNull String occurrenceId, @NonNull String medicationId,
            @NonNull String scheduleId, long scheduledLocalDateEpochDay, long scheduledAtEpochMs, Long recordedAtEpochMs,
            @NonNull String status, Long snoozedUntilEpochMs) {
        this.occurrenceId = occurrenceId;
        this.medicationId = medicationId;
        this.scheduleId = scheduleId;
        this.scheduledLocalDateEpochDay = scheduledLocalDateEpochDay;
        this.scheduledAtEpochMs = scheduledAtEpochMs;
        this.recordedAtEpochMs = recordedAtEpochMs;
        this.status = status;
        this.snoozedUntilEpochMs = snoozedUntilEpochMs;
    }
}
