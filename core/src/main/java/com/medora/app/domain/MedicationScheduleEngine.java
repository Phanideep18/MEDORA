package com.medora.app.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

public final class MedicationScheduleEngine {
    private MedicationScheduleEngine() {}

    /** Generates daily occurrences using the supplied current local zone and inclusive date range. */
    public static List<ScheduledOccurrence> generate(DailyMedicationSchedule schedule,
            LocalDate firstDay, LocalDate lastDay, ZoneId currentZone) {
        if (firstDay.isAfter(lastDay)) throw new IllegalArgumentException("firstDay must not follow lastDay");
        List<ScheduledOccurrence> result = new ArrayList<>();
        LocalDate date = firstDay;
        while (!date.isAfter(lastDay)) {
            if (schedule.appliesOn(date)) {
                String id = occurrenceId(schedule.getScheduleId(), date);
                result.add(new ScheduledOccurrence(id, schedule.getScheduleId(), schedule.getMedicationId(), date.toEpochDay(),
                        date.atTime(schedule.getLocalTime()).atZone(currentZone).toInstant()));
            }
            date = date.plusDays(1);
        }
        return result;
    }

    private static String occurrenceId(String scheduleId, LocalDate date) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((scheduleId + ":" + date).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(32);
            for (int i = 0; i < 16; i++) hex.append(String.format("%02x", digest[i]));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
