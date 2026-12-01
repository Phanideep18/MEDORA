package com.medora.app.data.room;

import com.medora.app.domain.CalendarTimelineItem;
import com.medora.app.domain.DailyMedicationSchedule;
import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.DoseStatus;
import com.medora.app.domain.MedicationCalendarBuilder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads deduplicated calendar timelines from Room occurrences plus read-only future
 * projections via MedicationCalendarBuilder without mutating or duplicating Room rows.
 */
public final class RoomCalendarRepository {
    public static final class DayTimeline {
        public final LocalDate date;
        public final List<CalendarTimelineItem> items;
        public final MedicationCalendarBuilder.DaySummary summary;
        public final Map<String, DoseOccurrenceEntity> entitiesByOccurrenceId;

        public DayTimeline(
                LocalDate date,
                List<CalendarTimelineItem> items,
                MedicationCalendarBuilder.DaySummary summary,
                Map<String, DoseOccurrenceEntity> entitiesByOccurrenceId) {
            this.date = date;
            this.items = items;
            this.summary = summary;
            this.entitiesByOccurrenceId = entitiesByOccurrenceId;
        }
    }

    private final MedicationDao dao;

    public RoomCalendarRepository(MedicationDao dao) {
        this.dao = dao;
    }

    public DayTimeline loadDay(LocalDate selectedDate, ZoneId zone, long nowMs) {
        long dayStart = selectedDate.atStartOfDay(zone).toInstant().toEpochMilli();
        long dayEnd = selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        List<DoseOccurrenceEntity> rows = dao.calendarOccurrences(dayStart, dayEnd, nowMs);

        Map<String, DoseOccurrenceEntity> entitiesById = new HashMap<>();
        List<DoseOccurrence> domainOccurrences = new ArrayList<>(rows.size());
        for (DoseOccurrenceEntity row : rows) {
            entitiesById.put(row.occurrenceId, row);
            domainOccurrences.add(toDomain(row));
        }

        List<DailyMedicationSchedule> activeSchedules = loadActiveDomainSchedules();
        List<CalendarTimelineItem> items = MedicationCalendarBuilder.buildForDate(
                selectedDate, zone, Instant.ofEpochMilli(nowMs), domainOccurrences, activeSchedules);
        MedicationCalendarBuilder.DaySummary summary = MedicationCalendarBuilder.summarize(items);
        return new DayTimeline(selectedDate, items, summary, entitiesById);
    }

    public Map<LocalDate, MedicationCalendarBuilder.DaySummary> loadWeekSummaries(
            LocalDate weekStart, ZoneId zone, long nowMs) {
        long rangeStart = weekStart.atStartOfDay(zone).toInstant().toEpochMilli();
        long rangeEnd = weekStart.plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli();
        List<DoseOccurrenceEntity> rows = dao.calendarOccurrences(rangeStart, rangeEnd, nowMs);
        List<DoseOccurrence> allDomain = new ArrayList<>(rows.size());
        for (DoseOccurrenceEntity row : rows) {
            allDomain.add(toDomain(row));
        }
        List<DailyMedicationSchedule> activeSchedules = loadActiveDomainSchedules();
        Instant nowInstant = Instant.ofEpochMilli(nowMs);

        Map<LocalDate, MedicationCalendarBuilder.DaySummary> result = new HashMap<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = weekStart.plusDays(i);
            List<CalendarTimelineItem> items = MedicationCalendarBuilder.buildForDate(
                    day, zone, nowInstant, allDomain, activeSchedules);
            result.put(day, MedicationCalendarBuilder.summarize(items));
        }
        return result;
    }

    private List<DailyMedicationSchedule> loadActiveDomainSchedules() {
        List<MedicationEntity> medications = dao.allMedications();
        List<DailyMedicationSchedule> result = new ArrayList<>();
        for (MedicationEntity med : medications) {
            if (med.archived || med.paused) continue;
            for (MedicationScheduleEntity row : dao.activeSchedules(med.medicationId)) {
                LocalDate from = LocalDate.ofEpochDay(row.effectiveFromEpochDay);
                LocalDate through = row.effectiveThroughEpochDay == null
                        ? null : LocalDate.ofEpochDay(row.effectiveThroughEpochDay);
                if (med.endDateEpochDay != null) {
                    LocalDate medEnd = LocalDate.ofEpochDay(med.endDateEpochDay);
                    if (through == null || medEnd.isBefore(through)) {
                        through = medEnd;
                    }
                }
                if (through != null && through.isBefore(from)) continue;
                try {
                    result.add(new DailyMedicationSchedule(
                            row.scheduleId, row.medicationId, LocalTime.parse(row.localTime), from, through));
                } catch (RuntimeException ignored) {
                    // Ignore malformed schedule time strings safely.
                }
            }
        }
        return result;
    }

    private static DoseOccurrence toDomain(DoseOccurrenceEntity row) {
        return new DoseOccurrence(
                row.occurrenceId,
                row.medicationId,
                Instant.ofEpochMilli(row.scheduledAtEpochMs),
                row.recordedAtEpochMs == null ? null : Instant.ofEpochMilli(row.recordedAtEpochMs),
                DoseStatus.valueOf(row.status));
    }
}
