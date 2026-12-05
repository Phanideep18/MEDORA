package com.medora.app.reminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.MedicationEntity;

import java.util.Locale;

public final class ReminderReceiver extends BroadcastReceiver {
    public static final String EXTRA_OCCURRENCE_ID = "com.medora.app.EXTRA_OCCURRENCE_ID";
    public static final String EXTRA_MED_NAME = "com.medora.app.EXTRA_MED_NAME";
    public static final String EXTRA_MED_DOSAGE = "com.medora.app.EXTRA_MED_DOSAGE";
    public static final String EXTRA_MED_FORM = "com.medora.app.EXTRA_MED_FORM";
    public static final String EXTRA_SCHEDULED_AT = "com.medora.app.EXTRA_SCHEDULED_AT";
    public static final String ACTION_ALARM_FIRED = "com.medora.app.ACTION_ALARM_FIRED";
    public static final String CHANNEL_ID = "medora_dose_alarms_v2";
    private static final String LEGACY_CHANNEL_ID = "medora_dose_reminders";
    private static final long[] VIBRATION_PATTERN = {0L, 450L, 250L, 450L, 250L, 450L};
    private static final java.util.concurrent.ExecutorService RECEIVER_EXECUTOR =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override public void onReceive(Context context, Intent intent) {
        String occurrenceId = intent.getStringExtra(EXTRA_OCCURRENCE_ID);
        if (occurrenceId == null) return;
        FirebaseUser activeUser = new FirebaseAuthRepository(context).currentUser();
        if (activeUser == null) return;
        String targetUid = intent.getStringExtra(ReminderScheduler.EXTRA_USER_UID);
        if (targetUid != null && !targetUid.equals(activeUser.getUid())) return;
        final String uid = activeUser.getUid();

        PendingResult pendingResult = goAsync();
        android.os.PowerManager power = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
        android.os.PowerManager.WakeLock lock = power == null ? null : power.newWakeLock(
                android.os.PowerManager.PARTIAL_WAKE_LOCK, "MEDORA:ReminderLookup");
        if (lock != null) lock.acquire(10000L);
        RECEIVER_EXECUTOR.execute(() -> {
            try {
                com.medora.app.data.room.MedicationDao dao = MedoraDatabaseProvider.get(context, uid).medicationDao();
                DoseOccurrenceEntity dose = dao.occurrence(occurrenceId);
                if (dose == null || !"UNCONFIRMED".equals(dose.status)) return;
                MedicationEntity med = dao.medication(dose.medicationId);
                if (med == null || !med.remindersEnabled || med.archived || med.paused) return;
                long now = System.currentTimeMillis();
                long expected = dose.snoozedUntilEpochMs != null && dose.snoozedUntilEpochMs > dose.scheduledAtEpochMs
                        ? dose.snoozedUntilEpochMs : dose.scheduledAtEpochMs;
                if (expected > now + 60_000L) {
                    ReminderScheduler.schedule(context, uid, dose, med);
                    return;
                }

                String formWord = med.dosageForm == null || med.dosageForm.trim().isEmpty()
                        ? "medicine"
                        : med.dosageForm.trim().toLowerCase(Locale.getDefault());
                String dosageText = med.dosage == null || med.dosage.trim().isEmpty() ? "Scheduled dose" : med.dosage;

                Intent alarmIntent = new Intent(context, ReminderAlarmActivity.class)
                        .putExtra(EXTRA_OCCURRENCE_ID, occurrenceId)
                        .putExtra(ReminderScheduler.EXTRA_USER_UID, uid)
                        .putExtra(EXTRA_MED_NAME, med.name)
                        .putExtra(EXTRA_MED_DOSAGE, med.dosage)
                        .putExtra(EXTRA_MED_FORM, med.dosageForm)
                        .putExtra(EXTRA_SCHEDULED_AT, dose.scheduledAtEpochMs)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP);

                // Launch the full-screen alarm immediately before notification/reschedule work.
                try {
                    context.startActivity(alarmIntent);
                } catch (RuntimeException ignored) {
                    // Full-screen intent / high-priority notification remains active as fallback.
                }

                if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                    ensureChannel(context);
                    PendingIntent fullScreenPending = PendingIntent.getActivity(
                            context,
                            occurrenceId.hashCode() ^ 0x4653,
                            alarmIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                    Uri alarmSound = alarmSoundUri();
                    Notification.Builder builder = new Notification.Builder(context, CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                            .setContentTitle("Use this " + formWord + " now · " + med.name)
                            .setContentText(med.name + " · " + dosageText)
                            .setStyle(new Notification.BigTextStyle().bigText(
                                    "Use this " + formWord + " now: " + med.name + " (" + dosageText
                                            + "). Tap to record or snooze."))
                            .setContentIntent(fullScreenPending)
                            .setFullScreenIntent(fullScreenPending, true)
                            .setAutoCancel(true)
                            .setCategory(Notification.CATEGORY_ALARM)
                            .setVisibility(Notification.VISIBILITY_PUBLIC)
                            .setPriority(Notification.PRIORITY_MAX);
                    if (Build.VERSION.SDK_INT < 26) {
                        if (alarmSound != null) builder.setSound(alarmSound);
                        builder.setVibrate(VIBRATION_PATTERN);
                    }
                    NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                    if (manager != null) manager.notify(occurrenceId.hashCode(), builder.build());
                }

                context.sendBroadcast(new Intent(ACTION_ALARM_FIRED).setPackage(context.getPackageName()));
                context.sendBroadcast(new Intent(context, ReminderRescheduleReceiver.class));
            } finally {
                if (lock != null && lock.isHeld()) lock.release();
                pendingResult.finish();
            }
        });
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null) return;
            if (manager.getNotificationChannel(LEGACY_CHANNEL_ID) != null) {
                manager.deleteNotificationChannel(LEGACY_CHANNEL_ID);
            }
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, "Medication alarms", NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription("Exact-time alarms for scheduled medications.");
                channel.enableVibration(true);
                channel.setVibrationPattern(VIBRATION_PATTERN);
                channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                channel.setBypassDnd(true);
                Uri alarmSound = alarmSoundUri();
                if (alarmSound != null) {
                    AudioAttributes attrs = new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build();
                    channel.setSound(alarmSound, attrs);
                }
                manager.createNotificationChannel(channel);
            }
        }
    }

    private static Uri alarmSoundUri() {
        Uri alarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        return alarm != null ? alarm : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
    }
}
