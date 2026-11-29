package com.medora.app.domain;

import java.time.Instant;
import java.util.Objects;

/** One scheduled dose identity. The occurrence ID is stable across schedule edits. */
public final class DoseOccurrence {
    private final String occurrenceId;
    private final String medicationId;
    private final Instant scheduledAt;
    private final Instant recordedAt;
    private final DoseStatus status;

    public DoseOccurrence(String occurrenceId, String medicationId, Instant scheduledAt,
                          Instant recordedAt, DoseStatus status) {
        this.occurrenceId = requireText(occurrenceId, "occurrenceId");
        this.medicationId = requireText(medicationId, "medicationId");
        this.scheduledAt = Objects.requireNonNull(scheduledAt, "scheduledAt");
        this.status = Objects.requireNonNull(status, "status");
        if (status == DoseStatus.UNCONFIRMED && recordedAt != null)
            throw new IllegalArgumentException("Unconfirmed doses have no recordedAt value");
        if (status != DoseStatus.UNCONFIRMED && recordedAt == null)
            throw new IllegalArgumentException("A reported outcome requires recordedAt");
        this.recordedAt = recordedAt;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException(name + " is required");
        return value;
    }

    public String getOccurrenceId() { return occurrenceId; }
    public String getMedicationId() { return medicationId; }
    public Instant getScheduledAt() { return scheduledAt; }
    public Instant getRecordedAt() { return recordedAt; }
    public DoseStatus getStatus() { return status; }
}
