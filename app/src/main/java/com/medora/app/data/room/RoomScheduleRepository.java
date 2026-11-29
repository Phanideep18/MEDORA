package com.medora.app.data.room;

import com.medora.app.domain.DailyMedicationSchedule;
import com.medora.app.domain.MedicationScheduleEngine;
import com.medora.app.domain.ScheduledOccurrence;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Materializes stable daily occurrences without mutating prior outcome rows. */
public final class RoomScheduleRepository {
    private final MedicationDao dao;

    public RoomScheduleRepository(MedicationDao dao) { this.dao = dao; }

    public void materialize(MedicationScheduleEntity row, LocalDate firstDay, LocalDate lastDay,
            ZoneId currentZone, Instant now) {
        DailyMedicationSchedule schedule = new DailyMedicationSchedule(row.scheduleId, row.medicationId,
                LocalTime.parse(row.localTime), LocalDate.ofEpochDay(row.effectiveFromEpochDay),
                row.effectiveThroughEpochDay == null ? null : LocalDate.ofEpochDay(row.effectiveThroughEpochDay));
        List<ScheduledOccurrence> generated = MedicationScheduleEngine.generate(schedule, firstDay, lastDay, currentZone);
        List<DoseOccurrenceEntity> entities = new ArrayList<>(generated.size());
        for (ScheduledOccurrence occurrence : generated) {
            dao.rescheduleFutureUnconfirmed(occurrence.getOccurrenceId(), occurrence.getScheduledAt().toEpochMilli(), now.toEpochMilli());
            entities.add(new DoseOccurrenceEntity(occurrence.getOccurrenceId(), occurrence.getMedicationId(),
                    occurrence.getScheduleId(), occurrence.getLocalDateEpochDay(), occurrence.getScheduledAt().toEpochMilli(), null,
                    "UNCONFIRMED", null));
        }
        dao.insertOccurrences(entities);
    }

    /** Edits are represented as an ended schedule plus a new schedule row. History stays attached to old IDs. */
    public void replaceSchedule(MedicationScheduleEntity replacement, String priorScheduleId, long priorLastDayEpoch) {
        dao.replaceSchedule(replacement, priorScheduleId, priorLastDayEpoch);
    }
}
