package com.medora.app.domain;

import java.time.Instant;

/** Reminder delivery state is independent of the user's dose outcome. */
public final class ReminderState {
    private final String occurrenceId;
    private final Instant snoozedUntil;

    public ReminderState(String occurrenceId, Instant snoozedUntil) {
        if (occurrenceId == null || occurrenceId.trim().isEmpty()) throw new IllegalArgumentException("occurrenceId is required");
        this.occurrenceId = occurrenceId;
        this.snoozedUntil = snoozedUntil;
    }

    public String getOccurrenceId() { return occurrenceId; }
    public Instant getSnoozedUntil() { return snoozedUntil; }
}
