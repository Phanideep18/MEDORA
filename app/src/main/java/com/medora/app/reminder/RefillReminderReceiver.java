package com.medora.app.reminder;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.MainActivity;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.RoomStockRepository;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.Executors;

public final class RefillReminderReceiver extends BroadcastReceiver {
    public static final String EXTRA_MEDICATION_ID = "com.medora.app.EXTRA_REFILL_MEDICATION_ID";
    public static final String CHANNEL_ID = "medora_refill_reminders";
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault());

    @Override public void onReceive(Context context, Intent intent) {
        String medicationId = intent.getStringExtra(EXTRA_MEDICATION_ID);
        if (medicationId == null) return;
        FirebaseUser activeUser = new FirebaseAuthRepository(context).currentUser();
        if (activeUser == null) return;
        String targetUid = intent.getStringExtra(ReminderScheduler.EXTRA_USER_UID);
        if (targetUid != null && !targetUid.equals(activeUser.getUid())) return;
        final String uid = activeUser.getUid();

        PendingResult result = goAsync();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                MedicationDao dao = MedoraDatabaseProvider.get(context, uid).medicationDao();
                MedicationEntity med = dao.medication(medicationId);
                long now = System.currentTimeMillis();
                if (med == null || med.archived || med.refillReminderAtEpochMs == null || med.refillReminderAtEpochMs > now) return;
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
                ReminderReceiver.ensureChannel(context);
                android.app.NotificationManager nm = context.getSystemService(NotificationManager.class);
                if (nm == null) return;
                if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(new android.app.NotificationChannel(CHANNEL_ID, "Refill reminders", NotificationManager.IMPORTANCE_DEFAULT));
                }

                RoomStockRepository.StockSummary summary = new RoomStockRepository(dao)
                        .computeForMedication(med, dao.activeSchedules(medicationId), now, ZoneId.systemDefault());
                String unit = med.stockUnitLabel == null || med.stockUnitLabel.trim().isEmpty() ? "units" : med.stockUnitLabel.trim();
                String text = "Review your stock for " + med.name + ".";
                if (summary.currentRemaining != null) {
                    int rem = Math.max(0, summary.currentRemaining);
                    if (summary.prediction.getEstimatedDaysRemaining() != null && summary.prediction.getPredictedRunOutDate() != null) {
                        text = "About " + rem + " " + unit + " left for " + med.name
                                + " (~" + summary.prediction.getEstimatedDaysRemaining() + " days, until "
                                + summary.prediction.getPredictedRunOutDate().format(SHORT_DATE) + ").";
                    } else {
                        text = "About " + rem + " " + unit + " left for " + med.name + ". Tap to review stock.";
                    }
                }

                med.refillReminderAtEpochMs = null;
                med.updatedAtEpochMs = now;
                dao.updateMedication(med);

                Intent open = new Intent(context, MainActivity.class)
                        .putExtra(EXTRA_MEDICATION_ID, medicationId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                PendingIntent content = PendingIntent.getActivity(context, medicationId.hashCode() ^ 0x524546,
                        open, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                Notification notification = new Notification.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                        .setContentTitle("Refill reminder · " + med.name)
                        .setContentText(text)
                        .setStyle(new Notification.BigTextStyle().bigText(text))
                        .setContentIntent(content).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
                        .setPriority(Notification.PRIORITY_DEFAULT).build();
                nm.notify(medicationId.hashCode() ^ 0x524546, notification);
            } finally { result.finish(); }
        });
    }
}
