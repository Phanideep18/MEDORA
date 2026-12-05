package com.medora.app.domain;

import java.util.Objects;

/** Per-medication adherence totals for a reporting period. */
public final class MedicationAdherenceBreakdown {
    private final String medicationId;
    private final String medicationName;
    private final String dosage;
    private final String dosageForm;
    private final AdherenceSummary summary;

    public MedicationAdherenceBreakdown(
            String medicationId,
            String medicationName,
            String dosage,
            String dosageForm,
            AdherenceSummary summary) {
        this.medicationId = Objects.requireNonNull(medicationId, "medicationId");
        this.medicationName = Objects.requireNonNull(medicationName, "medicationName");
        this.dosage = dosage;
        this.dosageForm = dosageForm;
        this.summary = Objects.requireNonNull(summary, "summary");
    }

    public String getMedicationId() { return medicationId; }
    public String getMedicationName() { return medicationName; }
    public String getDosage() { return dosage; }
    public String getDosageForm() { return dosageForm; }
    public AdherenceSummary getSummary() { return summary; }
}
