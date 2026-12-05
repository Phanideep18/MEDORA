package com.medora.app.domain;

import java.time.Instant;
import java.util.Objects;

/** One chronological entry in the medication calendar for a selected local date. */
public final class CalendarTimelineItem {
    private final String occurrenceId;
    private final String medicationId;
    private final String scheduleId;
    private final Instant scheduledAt;
    private final Instant recordedAt;
    private final DoseStatus status;
    private final boolean upcoming;
    private final boolean materialized;

    public CalendarTimelineItem(
            String occurrenceId,
            String medicationId,
            String scheduleId,
            Instant scheduledAt,
            Instant recordedAt,
            DoseStatus status,
            boolean upcoming,
            boolean materialized) {
        this.occurrenceId = occurrenceId;
        this.medicationId = Objects.requireNonNull(medicationId, "medicationId");
        this.scheduleId = scheduleId;
        this.scheduledAt = Objects.requireNonNull(scheduledAt, "scheduledAt");
        this.recordedAt = recordedAt;
        this.status = Objects.requireNonNull(status, "status");
        this.upcoming = upcoming;
        this.materialized = materialized;
    }

    public String getOccurrenceId() { return occurrenceId; }
    public String getMedicationId() { return medicationId; }
    public String getScheduleId() { return scheduleId; }
    public Instant getScheduledAt() { return scheduledAt; }
    public Instant getRecordedAt() { return recordedAt; }
    public DoseStatus getStatus() { return status; }
    public boolean isUpcoming() { return upcoming; }
    public boolean isMaterialized() { return materialized; }
}
