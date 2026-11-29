package com.medora.app.data.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "medication_schedules",
        foreignKeys = @ForeignKey(entity = MedicationEntity.class, parentColumns = "medicationId", childColumns = "medicationId", onDelete = ForeignKey.CASCADE),
        indices = {@Index("medicationId")})
public class MedicationScheduleEntity {
    @PrimaryKey @NonNull public String scheduleId;
    @NonNull public String medicationId;
    /** Local clock time in ISO-8601 format; interpreted in the phone's current zone. */
    @NonNull public String localTime;
    public boolean active;
    public long effectiveFromEpochDay;
    public Long effectiveThroughEpochDay;

    public MedicationScheduleEntity(@NonNull String scheduleId, @NonNull String medicationId,
            @NonNull String localTime, boolean active, long effectiveFromEpochDay, Long effectiveThroughEpochDay) {
        this.scheduleId = scheduleId;
        this.medicationId = medicationId;
        this.localTime = localTime;
        this.active = active;
        this.effectiveFromEpochDay = effectiveFromEpochDay;
        this.effectiveThroughEpochDay = effectiveThroughEpochDay;
    }
}
