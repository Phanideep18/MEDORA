package com.medora.app.data.room;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/** Local audit entry for user-initiated stock initialization, refills, and manual count adjustments. */
@Entity(tableName = "stock_events",
        foreignKeys = @ForeignKey(entity = MedicationEntity.class, parentColumns = "medicationId",
                childColumns = "medicationId", onDelete = ForeignKey.CASCADE),
        indices = {@Index(value = {"medicationId", "createdAtEpochMs"})})
public class StockEventEntity {
    public static final String TYPE_INITIAL = "INITIAL";
    public static final String TYPE_REFILL = "REFILL";
    public static final String TYPE_MANUAL_ADJUSTMENT = "MANUAL_ADJUSTMENT";

    @PrimaryKey @NonNull public String eventId;
    @NonNull public String medicationId;
    @NonNull public String eventType;
    public int deltaUnits;
    public int resultingBaselineCount;
    public long createdAtEpochMs;
    @Nullable public String note;

    public StockEventEntity(@NonNull String eventId, @NonNull String medicationId, @NonNull String eventType,
                            int deltaUnits, int resultingBaselineCount, long createdAtEpochMs, @Nullable String note) {
        this.eventId = eventId;
        this.medicationId = medicationId;
        this.eventType = eventType;
        this.deltaUnits = deltaUnits;
        this.resultingBaselineCount = resultingBaselineCount;
        this.createdAtEpochMs = createdAtEpochMs;
        this.note = note;
    }
}
