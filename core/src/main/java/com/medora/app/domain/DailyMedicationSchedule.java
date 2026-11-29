package com.medora.app.domain;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;

/** One fixed daily local-clock reminder. A schedule edit creates a new scheduleId. */
public final class DailyMedicationSchedule {
    private final String scheduleId;
    private final String medicationId;
    private final LocalTime localTime;
    private final LocalDate effectiveFrom;
    private final LocalDate effectiveThrough;

    public DailyMedicationSchedule(String scheduleId, String medicationId, LocalTime localTime,
            LocalDate effectiveFrom, LocalDate effectiveThrough) {
        if (scheduleId == null || scheduleId.trim().isEmpty() || medicationId == null || medicationId.trim().isEmpty())
            throw new IllegalArgumentException("Schedule and medication IDs are required");
        this.scheduleId = scheduleId;
        this.medicationId = medicationId;
        this.localTime = Objects.requireNonNull(localTime, "localTime");
        this.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        if (effectiveThrough != null && effectiveThrough.isBefore(effectiveFrom))
            throw new IllegalArgumentException("Schedule end precedes start");
        this.effectiveThrough = effectiveThrough;
    }

    public String getScheduleId() { return scheduleId; }
    public String getMedicationId() { return medicationId; }
    public LocalTime getLocalTime() { return localTime; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public LocalDate getEffectiveThrough() { return effectiveThrough; }
    public boolean appliesOn(LocalDate date) {
        return !date.isBefore(effectiveFrom) && (effectiveThrough == null || !date.isAfter(effectiveThrough));
    }
}
