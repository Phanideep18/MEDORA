package com.medora.app.domain;

import java.time.Instant;

/** Generated daily instance, with identity stable across app restarts and schedule edits. */
public final class ScheduledOccurrence {
    private final String occurrenceId;
    private final String scheduleId;
    private final String medicationId;
    private final long localDateEpochDay;
    private final Instant scheduledAt;

    public ScheduledOccurrence(String occurrenceId, String scheduleId, String medicationId, long localDateEpochDay, Instant scheduledAt) {
        this.occurrenceId = occurrenceId;
        this.scheduleId = scheduleId;
        this.medicationId = medicationId;
        this.localDateEpochDay = localDateEpochDay;
        this.scheduledAt = scheduledAt;
    }
    public String getOccurrenceId() { return occurrenceId; }
    public String getScheduleId() { return scheduleId; }
    public String getMedicationId() { return medicationId; }
    public long getLocalDateEpochDay() { return localDateEpochDay; }
    public Instant getScheduledAt() { return scheduledAt; }
}
