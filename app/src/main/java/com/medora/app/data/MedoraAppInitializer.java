package com.medora.app.data;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedicationScheduleEntity;
import com.medora.app.data.room.MedoraDatabase;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.RoomScheduleRepository;
import com.medora.app.reminder.RefillReminderScheduler;
import com.medora.app.reminder.ReminderReceiver;
import com.medora.app.reminder.ReminderScheduler;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Performs MEDORA's startup data initialization (Room database, schedule materialization,
 * notification channels, and reminder alarms) after Firebase authentication succeeds.
 */
public final class MedoraAppInitializer {
    public interface ProgressListener {
        void onStep(Step step);
    }

    public enum Step {
        PREPARING_DATA,
        SCHEDULING_REMINDERS,
        READY
    }

    @Nullable
    private static volatile String initializedUid;

    private MedoraAppInitializer() {}

    public static boolean isInitializedFor(@Nullable String uid) {
        return uid != null && uid.equals(initializedUid);
    }

    public static void reset() {
        initializedUid = null;
    }

    /** Must be called on a background thread with an authenticated FirebaseUser. */
    public static void initialize(Context context, FirebaseUser user, @Nullable ProgressListener listener) {
        if (user == null) {
            throw new IllegalStateException("Cannot initialize MEDORA without an authenticated user.");
        }
        Context appContext = context.getApplicationContext();
        if (listener != null) listener.onStep(Step.PREPARING_DATA);

        String uid = user.getUid();
        ReminderReceiver.ensureChannel(appContext);
        MedoraDatabase database = MedoraDatabaseProvider.get(appContext, uid);
        MedicationDao dao = database.medicationDao();

        LocalDate today = LocalDate.now();
        ZoneId zone = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        Instant nowInstant = Instant.ofEpochMilli(now);

        List<MedicationEntity> medications = dao.allMedications();
        Map<String, MedicationEntity> medsById = new HashMap<>();
        RoomScheduleRepository scheduleRepo = new RoomScheduleRepository(dao);

        for (MedicationEntity med : medications) {
            medsById.put(med.medicationId, med);
            if (med.archived) continue;
            if (!med.paused && med.refillReminderAtEpochMs != null) {
                RefillReminderScheduler.schedule(appContext, uid, med.medicationId,
                        Math.max(now + 1000L, med.refillReminderAtEpochMs));
            }
            for (MedicationScheduleEntity schedule : dao.activeSchedules(med.medicationId)) {
                LocalDate start = LocalDate.ofEpochDay(schedule.effectiveFromEpochDay);
                if (med.endDateEpochDay != null) {
                    LocalDate medEnd = LocalDate.ofEpochDay(med.endDateEpochDay);
                    if (schedule.effectiveThroughEpochDay == null
                            || medEnd.isBefore(LocalDate.ofEpochDay(schedule.effectiveThroughEpochDay))) {
                        schedule.effectiveThroughEpochDay = med.endDateEpochDay;
                    }
                }
                LocalDate through = schedule.effectiveThroughEpochDay == null
                        ? today.plusDays(14)
                        : LocalDate.ofEpochDay(schedule.effectiveThroughEpochDay);
                if (start.isAfter(through)) continue;
                if (!med.paused) {
                    scheduleRepo.materialize(schedule, start, through, zone, nowInstant);
                }
            }
        }

        if (listener != null) listener.onStep(Step.SCHEDULING_REMINDERS);

        long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
        long alarmHorizon = today.plusDays(14).atStartOfDay(zone).toInstant().toEpochMilli();
        for (DoseOccurrenceEntity occurrence : dao.plannedOccurrences(dayStart, alarmHorizon)) {
            MedicationEntity med = medsById.get(occurrence.medicationId);
            if (med != null && med.remindersEnabled) {
                ReminderScheduler.schedule(appContext, uid, occurrence, med);
            }
        }

        initializedUid = user.getUid();
        if (listener != null) listener.onStep(Step.READY);
    }
}
