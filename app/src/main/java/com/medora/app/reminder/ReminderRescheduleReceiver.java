package com.medora.app.reminder;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedicationScheduleEntity;
import com.medora.app.data.room.RoomScheduleRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

public final class ReminderRescheduleReceiver extends BroadcastReceiver {
    public static final String ACTION_RESCHEDULE = "com.medora.app.ACTION_RESCHEDULE";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_TIME_CHANGED.equals(action)
                && !Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                && !Intent.ACTION_DATE_CHANGED.equals(action)
                && !"android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED".equals(action)
                && !ACTION_RESCHEDULE.equals(action)) {
            return;
        }
        FirebaseUser activeUser = new FirebaseAuthRepository(context).currentUser();
        if (activeUser == null) return;
        final String uid = activeUser.getUid();
        android.content.BroadcastReceiver.PendingResult result = goAsync();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                MedicationDao dao = MedoraDatabaseProvider.get(context, uid).medicationDao();
                LocalDate today = LocalDate.now();
                ZoneId zone = ZoneId.systemDefault();
                Instant now = Instant.now();
                List<MedicationEntity> meds = dao.allMedications();
                Map<String,MedicationEntity> byId = new HashMap<>();
                long through = today.plusDays(14).atStartOfDay(zone).toInstant().toEpochMilli();
                for (MedicationEntity med : meds) {
                    byId.put(med.medicationId, med);
                    if (!med.archived && med.refillReminderAtEpochMs != null)
                        RefillReminderScheduler.schedule(context, uid, med.medicationId, Math.max(now.toEpochMilli() + 1000L, med.refillReminderAtEpochMs));
                    if (med.archived || med.paused) continue;
                    for (MedicationScheduleEntity schedule : dao.activeSchedules(med.medicationId)) {
                        LocalDate from = LocalDate.ofEpochDay(schedule.effectiveFromEpochDay);
                        LocalDate end = schedule.effectiveThroughEpochDay == null ? today.plusDays(14) : LocalDate.ofEpochDay(schedule.effectiveThroughEpochDay);
                        new RoomScheduleRepository(dao).materialize(schedule, from, end, zone, now);
                    }
                }
                long from = today.atStartOfDay(zone).toInstant().toEpochMilli();
                for (DoseOccurrenceEntity dose : dao.plannedOccurrences(from, through)) {
                    MedicationEntity med = byId.get(dose.medicationId);
                    if (med != null && med.remindersEnabled) ReminderScheduler.schedule(context, uid, dose, med);
                }
            } finally { result.finish(); }
        });
    }
}
