package com.medora.app.data.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "medications")
public class MedicationEntity {
    @PrimaryKey @NonNull public String medicationId;
    @NonNull public String name;
    public String dosage;
    @NonNull public String dosageForm;
    public boolean archived;
    public Long archivedAtEpochMs;
    public boolean paused;
    public Long pausedAtEpochMs;
    public boolean remindersEnabled;
    public Integer stockCount;
    public Integer lowStockThreshold;
    /** Optional, user-entered units consumed per scheduled occurrence; never inferred from dosage text. */
    public Integer stockUnitsPerDose;
    /** Time at which stockCount was last checked by the user. */
    public Long stockBaselineAtEpochMs;
    /** User-defined unit shared by stockCount and stockUnitsPerDose. */
    public String stockUnitLabel;
    /** Optional user-selected local document URI; never transmitted by MEDORA. */
    public String prescriptionImageUri;
    /** Optional reminder time for user-reviewed refill; independent of dose outcomes. */
    public Long refillReminderAtEpochMs;
    public Long endDateEpochDay;
    public long createdAtEpochMs;
    public long updatedAtEpochMs;

    public MedicationEntity(@NonNull String medicationId, @NonNull String name, String dosage,
                            @NonNull String dosageForm, boolean archived, Long archivedAtEpochMs, boolean paused, Long pausedAtEpochMs,
                            boolean remindersEnabled, Integer stockCount, Integer lowStockThreshold,
                            Integer stockUnitsPerDose, Long stockBaselineAtEpochMs, String stockUnitLabel,
                            Long endDateEpochDay, String prescriptionImageUri, Long refillReminderAtEpochMs,
                            long createdAtEpochMs, long updatedAtEpochMs) {
        this.medicationId = medicationId;
        this.name = name;
        this.dosage = dosage;
        this.dosageForm = dosageForm;
        this.archived = archived;
        this.archivedAtEpochMs = archivedAtEpochMs;
        this.paused = paused;
        this.pausedAtEpochMs = pausedAtEpochMs;
        this.remindersEnabled = remindersEnabled;
        this.stockCount = stockCount;
        this.lowStockThreshold = lowStockThreshold;
        this.stockUnitsPerDose = stockUnitsPerDose;
        this.stockBaselineAtEpochMs = stockBaselineAtEpochMs;
        this.stockUnitLabel = stockUnitLabel;
        this.prescriptionImageUri = prescriptionImageUri;
        this.refillReminderAtEpochMs = refillReminderAtEpochMs;
        this.endDateEpochDay = endDateEpochDay;
        this.createdAtEpochMs = createdAtEpochMs;
        this.updatedAtEpochMs = updatedAtEpochMs;
    }
}
