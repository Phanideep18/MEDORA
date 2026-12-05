package com.medora.app.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.Nullable;

import com.medora.app.MainActivity;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;

public final class ReminderScheduler {
    public static final String EXTRA_USER_UID = "com.medora.app.EXTRA_USER_UID";

    private ReminderScheduler() {}

    public static void schedule(Context context, String uid, DoseOccurrenceEntity dose, MedicationEntity medication) {
        if (uid == null || uid.trim().isEmpty()) return;
        if (!medication.remindersEnabled || medication.archived || medication.paused) return;
        long now = System.currentTimeMillis();
        long fireAt = dose.snoozedUntilEpochMs != null && dose.snoozedUntilEpochMs > now
                ? dose.snoozedUntilEpochMs : dose.scheduledAtEpochMs;
        if (fireAt < now || !"UNCONFIRMED".equals(dose.status)) return;
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (manager == null) return;
        PendingIntent pending = pendingIntent(context, uid, dose.occurrenceId, PendingIntent.FLAG_UPDATE_CURRENT);

        boolean canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms();
        if (canExact) {
            // setAlarmClock fires at the exact millisecond without Doze throttling or batching delay.
            Intent showIntent = new Intent(context, MainActivity.class)
                    .putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, dose.occurrenceId)
                    .putExtra(EXTRA_USER_UID, uid)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int showFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent showPending = PendingIntent.getActivity(
                    context, requestCode(uid, dose.occurrenceId) ^ 0x414C4D, showIntent, showFlags);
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

    public static void cancel(Context context, @Nullable String uid, String occurrenceId) {
        AlarmManager manager = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (uid != null && !uid.trim().isEmpty()) {
            PendingIntent scoped = pendingIntent(context, uid, occurrenceId, PendingIntent.FLAG_NO_CREATE);
            if (manager != null && scoped != null) manager.cancel(scoped);
            if (scoped != null) scoped.cancel();
        }
        // Also cancel any legacy unscoped alarm for the same occurrence ID.
        PendingIntent legacy = pendingIntent(context, null, occurrenceId, PendingIntent.FLAG_NO_CREATE);
        if (manager != null && legacy != null) manager.cancel(legacy);
        if (legacy != null) legacy.cancel();
    }

    public static void cancelAllForUser(Context context, String uid, MedicationDao dao) {
        if (uid == null || uid.trim().isEmpty() || dao == null) return;
        for (DoseOccurrenceEntity occurrence : dao.allOccurrences()) {
            cancel(context, uid, occurrence.occurrenceId);
        }
    }

    static PendingIntent pendingIntent(Context context, @Nullable String uid, String occurrenceId, int mode) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        if (uid != null && !uid.trim().isEmpty()) {
            intent.putExtra(EXTRA_USER_UID, uid);
        }
        int flags = mode | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        return PendingIntent.getBroadcast(context, requestCode(uid, occurrenceId), intent, flags);
    }

    private static int requestCode(@Nullable String uid, String occurrenceId) {
        return uid == null || uid.trim().isEmpty()
                ? occurrenceId.hashCode()
                : (uid.trim() + ":" + occurrenceId).hashCode();
    }
}
