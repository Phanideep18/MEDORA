package com.medora.app.data.room;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Ignore;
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
    /** Optional user-configured days before predicted run-out to raise a refill notice. */
    public Integer refillLeadDays;
    /** Quantity added in the user's most recent refill for quick re-entry. */
    public Integer lastRefillQuantity;
    /** Timestamp of the user's most recent logged refill. */
    public Long lastRefilledAtEpochMs;
    public Long endDateEpochDay;
    public long createdAtEpochMs;
    public long updatedAtEpochMs;

    @Ignore
    public MedicationEntity(@NonNull String medicationId, @NonNull String name, String dosage,
                            @NonNull String dosageForm, boolean archived, Long archivedAtEpochMs, boolean paused, Long pausedAtEpochMs,
                            boolean remindersEnabled, Integer stockCount, Integer lowStockThreshold,
                            Integer stockUnitsPerDose, Long stockBaselineAtEpochMs, String stockUnitLabel,
                            Long endDateEpochDay, String prescriptionImageUri, Long refillReminderAtEpochMs,
                            long createdAtEpochMs, long updatedAtEpochMs) {
        this(medicationId, name, dosage, dosageForm, archived, archivedAtEpochMs, paused, pausedAtEpochMs,
                remindersEnabled, stockCount, lowStockThreshold, stockUnitsPerDose, stockBaselineAtEpochMs,
                stockUnitLabel, endDateEpochDay, prescriptionImageUri, refillReminderAtEpochMs,
                null, null, null, createdAtEpochMs, updatedAtEpochMs);
    }

    public MedicationEntity(@NonNull String medicationId, @NonNull String name, String dosage,
                            @NonNull String dosageForm, boolean archived, Long archivedAtEpochMs, boolean paused, Long pausedAtEpochMs,
                            boolean remindersEnabled, Integer stockCount, Integer lowStockThreshold,
                            Integer stockUnitsPerDose, Long stockBaselineAtEpochMs, String stockUnitLabel,
                            Long endDateEpochDay, String prescriptionImageUri, Long refillReminderAtEpochMs,
                            Integer refillLeadDays, Integer lastRefillQuantity, Long lastRefilledAtEpochMs,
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
        this.refillLeadDays = refillLeadDays;
        this.lastRefillQuantity = lastRefillQuantity;
        this.lastRefilledAtEpochMs = lastRefilledAtEpochMs;
        this.endDateEpochDay = endDateEpochDay;
        this.createdAtEpochMs = createdAtEpochMs;
        this.updatedAtEpochMs = updatedAtEpochMs;
    }
}
