package com.medora.app.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.medora.app.MainActivity;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationEntity;

public final class ReminderScheduler {
    private ReminderScheduler() {}

    public static void schedule(Context context, DoseOccurrenceEntity dose, MedicationEntity medication) {
        if (!medication.remindersEnabled || medication.archived || medication.paused) return;
        long now = System.currentTimeMillis();
        long fireAt = dose.snoozedUntilEpochMs != null && dose.snoozedUntilEpochMs > now
                ? dose.snoozedUntilEpochMs : dose.scheduledAtEpochMs;
        if (fireAt < now || !"UNCONFIRMED".equals(dose.status)) return;
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        PendingIntent pending = pendingIntent(context, dose.occurrenceId, PendingIntent.FLAG_UPDATE_CURRENT);

        boolean canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms();
        if (canExact) {
            // setAlarmClock fires at the exact millisecond without Doze throttling or batching delay.
            Intent showIntent = new Intent(context, MainActivity.class)
                    .putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, dose.occurrenceId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int showFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent showPending = PendingIntent.getActivity(
                    context, dose.occurrenceId.hashCode() ^ 0x414C4D, showIntent, showFlags);
            try {
                manager.setAlarmClock(new AlarmManager.AlarmClockInfo(fireAt, showPending), pending);
                return;
            } catch (SecurityException ignored) {
                // Fall back below if exact alarm permission was revoked mid-flight.
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pending);
        } else {
            manager.setExact(AlarmManager.RTC_WAKEUP, fireAt, pending);
        }
    }

    public static void cancel(Context context, String occurrenceId) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pending = pendingIntent(context, occurrenceId, PendingIntent.FLAG_NO_CREATE);
        if (manager != null && pending != null) manager.cancel(pending);
        if (pending != null) pending.cancel();
    }

    static PendingIntent pendingIntent(Context context, String occurrenceId, int mode) {
        Intent intent = new Intent(context, ReminderReceiver.class).putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        int flags = mode | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(context, occurrenceId.hashCode(), intent, flags);
    }
}
