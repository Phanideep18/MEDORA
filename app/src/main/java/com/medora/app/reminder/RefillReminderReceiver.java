package com.medora.app.reminder;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import com.medora.app.MainActivity;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;

import java.util.concurrent.Executors;

public final class RefillReminderReceiver extends BroadcastReceiver {
    public static final String EXTRA_MEDICATION_ID = "com.medora.app.EXTRA_REFILL_MEDICATION_ID";
    private static final String CHANNEL_ID = "medora_refill_reminders";

    @Override public void onReceive(Context context, Intent intent) {
        String medicationId = intent.getStringExtra(EXTRA_MEDICATION_ID);
        if (medicationId == null) return;
        PendingResult result = goAsync();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                var dao = MedoraDatabaseProvider.get(context).medicationDao();
                MedicationEntity med = dao.medication(medicationId);
                long now = System.currentTimeMillis();
                if (med == null || med.archived || med.refillReminderAtEpochMs == null || med.refillReminderAtEpochMs > now) return;
                med.refillReminderAtEpochMs = null;
                med.updatedAtEpochMs = now;
                dao.updateMedication(med);
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
                ReminderReceiver.ensureChannel(context);
                android.app.NotificationManager nm = context.getSystemService(NotificationManager.class);
                if (nm == null) return;
                if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(new android.app.NotificationChannel(CHANNEL_ID, "Refill reminders", NotificationManager.IMPORTANCE_DEFAULT));
                }
                Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent content = PendingIntent.getActivity(context, medicationId.hashCode() ^ 0x524546,
                        open, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                Notification notification = new Notification.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                        .setContentTitle("Refill reminder")
                        .setContentText("Review your stock for " + med.name + ".")
                        .setContentIntent(content).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
                        .setPriority(Notification.PRIORITY_DEFAULT).build();
                nm.notify(medicationId.hashCode() ^ 0x524546, notification);
            } finally { result.finish(); }
        });
    }
}
