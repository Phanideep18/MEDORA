package com.medora.app.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

public final class RefillReminderScheduler {
    private RefillReminderScheduler() {}

    public static void schedule(Context context, String medicationId, long atEpochMs) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null || atEpochMs <= System.currentTimeMillis()) return;
        PendingIntent pending = pendingIntent(context, medicationId, PendingIntent.FLAG_UPDATE_CURRENT);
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

    public static void cancel(Context context, String medicationId) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pending = pendingIntent(context, medicationId, PendingIntent.FLAG_NO_CREATE);
        if (manager != null && pending != null) manager.cancel(pending);
        if (pending != null) pending.cancel();
    }

    private static PendingIntent pendingIntent(Context context, String medicationId, int mode) {
        Intent intent = new Intent(context, RefillReminderReceiver.class)
                .putExtra(RefillReminderReceiver.EXTRA_MEDICATION_ID, medicationId);
        int flags = mode | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(context, medicationId.hashCode() ^ 0x4d4544, intent, flags);
    }
}
