package com.medora.app.reminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import com.medora.app.MainActivity;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.MedicationEntity;

public final class ReminderReceiver extends BroadcastReceiver {
    public static final String EXTRA_OCCURRENCE_ID = "com.medora.app.EXTRA_OCCURRENCE_ID";
    public static final String CHANNEL_ID = "medora_dose_reminders";

    @Override public void onReceive(Context context, Intent intent) {
        String occurrenceId = intent.getStringExtra(EXTRA_OCCURRENCE_ID);
        if (occurrenceId == null) return;
        PendingResult pendingResult = goAsync();
        android.os.PowerManager power = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
        android.os.PowerManager.WakeLock lock = power == null ? null : power.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "MEDORA:ReminderLookup");
        if (lock != null) lock.acquire(10000L);
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            try {
                com.medora.app.data.room.MedicationDao dao = MedoraDatabaseProvider.get(context).medicationDao();
                DoseOccurrenceEntity dose = dao.occurrence(occurrenceId);
                if (dose == null || !"UNCONFIRMED".equals(dose.status)) return;
                MedicationEntity med = dao.medication(dose.medicationId);
                if (med == null || !med.remindersEnabled || med.archived || med.paused) return;
                long now = System.currentTimeMillis();
                long expected = dose.snoozedUntilEpochMs != null && dose.snoozedUntilEpochMs > dose.scheduledAtEpochMs
                        ? dose.snoozedUntilEpochMs : dose.scheduledAtEpochMs;
                if (expected > now + 60_000L) {
                    ReminderScheduler.schedule(context, dose, med);
                    return;
                }
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
                ensureChannel(context);
                Intent open = new Intent(context, MainActivity.class).putExtra(EXTRA_OCCURRENCE_ID, occurrenceId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent content = PendingIntent.getActivity(context, occurrenceId.hashCode(), open,
                        PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                Notification notification = new Notification.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                        .setContentTitle("MEDORA reminder")
                        .setContentText(med.name + " · " + (med.dosage == null ? "Scheduled dose" : med.dosage))
                        .setStyle(new Notification.BigTextStyle().bigText("Your scheduled dose is ready to record. MEDORA records your report; it does not verify ingestion."))
                        .setContentIntent(content).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
                        .setPriority(Notification.PRIORITY_DEFAULT).build();
                NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (manager != null) manager.notify(occurrenceId.hashCode(), notification);
                context.sendBroadcast(new Intent(context, ReminderRescheduleReceiver.class));
            } finally {
                if (lock != null && lock.isHeld()) lock.release();
                pendingResult.finish();
                executor.shutdown();
            }
        });
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null && manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, "Medication reminders", NotificationManager.IMPORTANCE_DEFAULT));
            }
        }
    }
}
