package com.medora.app.reminder;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import com.medora.app.MainActivity;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.RoomStockRepository;
import com.medora.app.domain.AccountStorageKey;
import com.medora.app.domain.RefillPrediction;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Evaluates medication supply immediately after a dose is recorded as Taken
 * and surfaces at most one gentle low-stock notification per stock baseline.
 */
public final class StockAlertEvaluator {
    private static final String KEY_PREFIX = "alerted_baseline_";
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.getDefault());

    private StockAlertEvaluator() {}

    public static void evaluateAfterDoseTaken(Context context, String uid, String occurrenceId) {
        if (occurrenceId == null || uid == null || uid.trim().isEmpty()) return;
        Context appContext = context.getApplicationContext();
        MedicationDao dao = MedoraDatabaseProvider.get(appContext, uid).medicationDao();
        DoseOccurrenceEntity dose = dao.occurrence(occurrenceId);
        if (dose == null) return;
        MedicationEntity med = dao.medication(dose.medicationId);
        if (med == null || med.archived || med.paused || med.stockBaselineAtEpochMs == null) return;

        long now = System.currentTimeMillis();
        RoomStockRepository.StockSummary summary = new RoomStockRepository(dao)
                .computeForMedication(med, dao.activeSchedules(med.medicationId), now, ZoneId.systemDefault());
        RefillPrediction prediction = summary.prediction;
        if (!prediction.needsAttention() || summary.currentRemaining == null) return;

        SharedPreferences prefs = appContext.getSharedPreferences(
                AccountStorageKey.stockAlertPrefsName(uid), Context.MODE_PRIVATE);
        long alertedBaseline = prefs.getLong(KEY_PREFIX + med.medicationId, -1L);
        if (alertedBaseline == med.stockBaselineAtEpochMs) return;

        if (Build.VERSION.SDK_INT >= 33
                && appContext.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = appContext.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(RefillReminderReceiver.CHANNEL_ID) == null) {
            nm.createNotificationChannel(new NotificationChannel(
                    RefillReminderReceiver.CHANNEL_ID, "Refill reminders", NotificationManager.IMPORTANCE_DEFAULT));
        }

        prefs.edit().putLong(KEY_PREFIX + med.medicationId, med.stockBaselineAtEpochMs).apply();

        String unit = med.stockUnitLabel == null || med.stockUnitLabel.trim().isEmpty()
                ? "units" : med.stockUnitLabel.trim();
        int remaining = Math.max(0, summary.currentRemaining);
        String body;
        if (prediction.getLevel() == RefillPrediction.StockLevel.DEPLETED) {
            body = "Estimated stock for " + med.name + " has reached 0 " + unit + ". Check your supply.";
        } else if (prediction.getEstimatedDaysRemaining() != null && prediction.getPredictedRunOutDate() != null) {
            body = "About " + remaining + " " + unit + " left for " + med.name
                    + " (~" + prediction.getEstimatedDaysRemaining() + " days, until "
                    + prediction.getPredictedRunOutDate().format(SHORT_DATE) + ").";
        } else {
            body = "About " + remaining + " " + unit + " left for " + med.name + ". Review your supply.";
        }

        Intent open = new Intent(appContext, MainActivity.class)
                .putExtra(RefillReminderReceiver.EXTRA_MEDICATION_ID, med.medicationId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(appContext,
                med.medicationId.hashCode() ^ 0x4C4F57,
                open,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));

        Notification notification = new Notification.Builder(appContext, RefillReminderReceiver.CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(prediction.getLevel() == RefillPrediction.StockLevel.DEPLETED
                        ? "Stock check · " + med.name : "Low stock notice · " + med.name)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(content)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setPriority(Notification.PRIORITY_DEFAULT)
                .build();
        nm.notify(med.medicationId.hashCode() ^ 0x4C4F57, notification);
    }
}
