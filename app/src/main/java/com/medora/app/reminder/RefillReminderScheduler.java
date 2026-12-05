package com.medora.app.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.Nullable;

import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;

public final class RefillReminderScheduler {
    private RefillReminderScheduler() {}

    public static void schedule(Context context, String uid, String medicationId, long atEpochMs) {
        if (uid == null || uid.trim().isEmpty()) return;
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null || atEpochMs <= System.currentTimeMillis()) return;
        PendingIntent pending = pendingIntent(context, uid, medicationId, PendingIntent.FLAG_UPDATE_CURRENT);
        boolean canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms();
        if (canExact) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, pending);
                } else {
                    manager.setExact(AlarmManager.RTC_WAKEUP, atEpochMs, pending);
                }
                return;
            } catch (SecurityException ignored) {
                // Fall back below if exact alarm permission is unavailable.
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atEpochMs, pending);
        else manager.set(AlarmManager.RTC_WAKEUP, atEpochMs, pending);
    }

    public static void cancel(Context context, @Nullable String uid, String medicationId) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (uid != null && !uid.trim().isEmpty()) {
            PendingIntent scoped = pendingIntent(context, uid, medicationId, PendingIntent.FLAG_NO_CREATE);
            if (manager != null && scoped != null) manager.cancel(scoped);
            if (scoped != null) scoped.cancel();
        }
        PendingIntent legacy = pendingIntent(context, null, medicationId, PendingIntent.FLAG_NO_CREATE);
        if (manager != null && legacy != null) manager.cancel(legacy);
        if (legacy != null) legacy.cancel();
    }

    public static void cancelAllForUser(Context context, String uid, MedicationDao dao) {
        if (uid == null || uid.trim().isEmpty() || dao == null) return;
        for (MedicationEntity medication : dao.allMedications()) {
            cancel(context, uid, medication.medicationId);
        }
    }

    private static PendingIntent pendingIntent(Context context, @Nullable String uid, String medicationId, int mode) {
        Intent intent = new Intent(context, RefillReminderReceiver.class)
                .putExtra(RefillReminderReceiver.EXTRA_MEDICATION_ID, medicationId);
        if (uid != null && !uid.trim().isEmpty()) {
            intent.putExtra(ReminderScheduler.EXTRA_USER_UID, uid);
        }
        int flags = mode | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        int code = uid == null || uid.trim().isEmpty()
                ? (medicationId.hashCode() ^ 0x4d4544)
                : ((uid.trim() + ":" + medicationId).hashCode() ^ 0x4d4544);
        return PendingIntent.getBroadcast(context, code, intent, flags);
    }
}
