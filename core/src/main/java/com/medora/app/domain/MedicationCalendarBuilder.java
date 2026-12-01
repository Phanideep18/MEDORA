package com.medora.app.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Builds a deduplicated, chronological medication timeline for any selected date by combining
 * persisted Room occurrences with read-only future schedule projections from MedicationScheduleEngine.
 */
public final class MedicationCalendarBuilder {
    public static final class DaySummary {
        private final int taken;
        private final int markedNotTaken;
        private final int pastUnconfirmed;
        private final int upcoming;

        public DaySummary(int taken, int markedNotTaken, int pastUnconfirmed, int upcoming) {
            this.taken = taken;
            this.markedNotTaken = markedNotTaken;
            this.pastUnconfirmed = pastUnconfirmed;
            this.upcoming = upcoming;
        }

        public int getTaken() { return taken; }
        public int getMarkedNotTaken() { return markedNotTaken; }
        public int getPastUnconfirmed() { return pastUnconfirmed; }
        public int getUpcoming() { return upcoming; }
        public int getTotal() { return taken + markedNotTaken + pastUnconfirmed + upcoming; }
    }

    private MedicationCalendarBuilder() {}

    public static List<CalendarTimelineItem> buildForDate(
            LocalDate selectedDate,
            ZoneId zone,
            Instant now,
            List<DoseOccurrence> existingOccurrences,
            List<DailyMedicationSchedule> activeSchedules) {
        Objects.requireNonNull(selectedDate, "selectedDate");
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(now, "now");

        Instant dayStart = selectedDate.atStartOfDay(zone).toInstant();
        Instant dayEnd = selectedDate.plusDays(1).atStartOfDay(zone).toInstant();

        List<CalendarTimelineItem> items = new ArrayList<>();
        Set<String> seenOccurrenceIds = new HashSet<>();
        Set<String> seenMedTimeKeys = new HashSet<>();

        if (existingOccurrences != null) {
            for (DoseOccurrence occ : existingOccurrences) {
                Instant at = occ.getScheduledAt();
                if (at.isBefore(dayStart) || !at.isBefore(dayEnd)) continue;
                if (!seenOccurrenceIds.add(occ.getOccurrenceId())) continue;
                seenMedTimeKeys.add(medTimeKey(occ.getMedicationId(), at));
                boolean upcoming = at.isAfter(now);
                items.add(new CalendarTimelineItem(
                        occ.getOccurrenceId(),
                        occ.getMedicationId(),
                        null,
                        at,
                        occ.getRecordedAt(),
                        occ.getStatus(),
                        upcoming,
                        true));
            }
        }

        if (activeSchedules != null) {
            for (DailyMedicationSchedule schedule : activeSchedules) {
                if (!schedule.appliesOn(selectedDate)) continue;
                List<ScheduledOccurrence> generated = MedicationScheduleEngine.generate(
                        schedule, selectedDate, selectedDate, zone);
                for (ScheduledOccurrence projected : generated) {
                    Instant at = projected.getScheduledAt();
                    if (at.isBefore(dayStart) || !at.isBefore(dayEnd)) continue;
                    if (!at.isAfter(now)) continue;
                    if (seenOccurrenceIds.contains(projected.getOccurrenceId())) continue;
                    String key = medTimeKey(projected.getMedicationId(), at);
                    if (!seenMedTimeKeys.add(key)) continue;
                    seenOccurrenceIds.add(projected.getOccurrenceId());
                    items.add(new CalendarTimelineItem(
                            projected.getOccurrenceId(),
                            projected.getMedicationId(),
                            projected.getScheduleId(),
                            at,
                            null,
                            DoseStatus.UNCONFIRMED,
                            true,
                            false));
                }
            }
        }

        items.sort(Comparator.comparing(CalendarTimelineItem::getScheduledAt)
                .thenComparing(CalendarTimelineItem::getMedicationId));
        return items;
    }

    public static DaySummary summarize(List<CalendarTimelineItem> items) {
        int taken = 0;
        int notTaken = 0;
        int pastUnconfirmed = 0;
        int upcoming = 0;
        if (items != null) {
            for (CalendarTimelineItem item : items) {
                if (item.isUpcoming() && item.getStatus() == DoseStatus.UNCONFIRMED) {
                    upcoming++;
                } else {
                    switch (item.getStatus()) {
                        case TAKEN: taken++; break;
                        case MARKED_NOT_TAKEN: notTaken++; break;
                        case UNCONFIRMED: pastUnconfirmed++; break;
                    }
                }
            }
        }
        return new DaySummary(taken, notTaken, pastUnconfirmed, upcoming);
    }

    private static String medTimeKey(String medicationId, Instant scheduledAt) {
        return medicationId + "@" + scheduledAt.toEpochMilli();
    }
}
