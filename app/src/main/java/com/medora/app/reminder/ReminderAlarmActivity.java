package com.medora.app.reminder;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.MainActivity;
import com.medora.app.R;
import com.medora.app.auth.AuthActivity;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.domain.DoseStatus;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-screen Android alarm experience for due medication reminders.
 * Renders immediately from launch extras and plays alarm tone/vibration without DB wait.
 */
public final class ReminderAlarmActivity extends Activity {
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault());
    private static final long[] VIBRATION_PATTERN = {0L, 500L, 350L, 500L, 700L};

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private String activeUid;
    private String occurrenceId;
    private TextView promptView;
    private TextView timeView;
    private TextView nameView;
    private TextView dosageView;

    @Nullable private MediaPlayer mediaPlayer;
    @Nullable private Vibrator vibrator;
    @Nullable private AnimatorSet pulseAnimator;
    private boolean actionHandled;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureLockScreenBehavior();

        FirebaseUser user = new FirebaseAuthRepository(this).currentUser();
        if (user == null) {
            Intent authIntent = new Intent(this, AuthActivity.class);
            String occ = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
            if (occ != null) authIntent.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occ);
            authIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(authIntent);
            finish();
            return;
        }
        String targetUid = getIntent().getStringExtra(ReminderScheduler.EXTRA_USER_UID);
        if (targetUid != null && !targetUid.equals(user.getUid())) {
            finish();
            return;
        }
        activeUid = user.getUid();

        occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId == null) {
            finish();
            return;
        }

        setContentView(R.layout.activity_reminder_alarm);

        View root = findViewById(R.id.alarm_root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(
                    view.getPaddingLeft(),
                    insets.getSystemWindowInsetTop() + dp(24),
                    view.getPaddingRight(),
                    insets.getSystemWindowInsetBottom() + dp(24));
            return insets.consumeSystemWindowInsets();
        });
        root.requestApplyInsets();

        promptView = findViewById(R.id.alarm_action_prompt);
        timeView = findViewById(R.id.alarm_time_label);
        nameView = findViewById(R.id.alarm_med_name);
        dosageView = findViewById(R.id.alarm_med_dosage);

        Button takenButton = findViewById(R.id.alarm_taken_button);
        Button snoozeButton = findViewById(R.id.alarm_snooze_button);
        Button notTakenButton = findViewById(R.id.alarm_not_taken_button);
        Button dismissButton = findViewById(R.id.alarm_dismiss_button);

        takenButton.setOnClickListener(v -> recordOutcome(DoseStatus.TAKEN));
        snoozeButton.setOnClickListener(v -> snoozeDose());
        notTakenButton.setOnClickListener(v -> recordOutcome(DoseStatus.MARKED_NOT_TAKEN));
        dismissButton.setOnClickListener(v -> dismissAlarmOnly());

        startPulseAnimation();
        bindFromIntentOrLoad(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String nextId = intent.getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (nextId != null && !nextId.equals(occurrenceId)) {
            stopAlarmAudioAndVibration();
            occurrenceId = nextId;
            actionHandled = false;
            bindFromIntentOrLoad(intent);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopAlarmAudioAndVibration();
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
        io.shutdown();
    }

    private void configureLockScreenBehavior() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            KeyguardManager km = getSystemService(KeyguardManager.class);
            if (km != null) km.requestDismissKeyguard(this, null);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                            | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void bindFromIntentOrLoad(Intent intent) {
        String medName = intent.getStringExtra(ReminderReceiver.EXTRA_MED_NAME);
        long scheduledAt = intent.getLongExtra(ReminderReceiver.EXTRA_SCHEDULED_AT, -1L);
        if (medName != null && !medName.trim().isEmpty() && scheduledAt > 0L) {
            String dosage = intent.getStringExtra(ReminderReceiver.EXTRA_MED_DOSAGE);
            String form = intent.getStringExtra(ReminderReceiver.EXTRA_MED_FORM);
            bindAlarmViews(medName, dosage, form, scheduledAt);
            startAlarmAudioAndVibration();
            return;
        }
        loadDoseAndStartAlert();
    }

    private void bindAlarmViews(String medName, @Nullable String dosage, @Nullable String dosageForm, long scheduledAtEpochMs) {
        String formWord = dosageForm == null || dosageForm.trim().isEmpty()
                ? "medicine"
                : dosageForm.trim().toLowerCase(Locale.getDefault());
        promptView.setText("Use this " + formWord + " now");
        String formattedTime = Instant.ofEpochMilli(scheduledAtEpochMs)
                .atZone(ZoneId.systemDefault())
                .toLocalTime()
                .format(TIME_FORMAT);
        timeView.setText("Scheduled for " + formattedTime);
        nameView.setText(medName);
        String dosageText = dosage == null || dosage.trim().isEmpty() ? "As prescribed" : dosage;
        String formLabel = dosageForm == null || dosageForm.trim().isEmpty() ? "Medicine" : dosageForm;
        dosageView.setText(dosageText + " · " + formLabel);
    }

    private void loadDoseAndStartAlert() {
        final String targetId = occurrenceId;
        final String uid = activeUid;
        io.execute(() -> {
            MedicationDao dao = MedoraDatabaseProvider.get(getApplicationContext(), uid).medicationDao();
            DoseOccurrenceEntity dose = dao.occurrence(targetId);
            MedicationEntity med = dose == null ? null : dao.medication(dose.medicationId);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (dose == null || med == null || !"UNCONFIRMED".equals(dose.status)
                        || med.archived || med.paused || !med.remindersEnabled) {
                    clearNotification();
                    finish();
                    return;
                }
                bindAlarmViews(med.name, med.dosage, med.dosageForm, dose.scheduledAtEpochMs);
                startAlarmAudioAndVibration();
            });
        });
    }

    private void startAlarmAudioAndVibration() {
        stopAlarmAudioAndVibration();
        try {
            Uri alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (alarmUri == null) alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (alarmUri != null) {
                MediaPlayer player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                player.setDataSource(this, alarmUri);
                player.setLooping(true);
                player.setOnPreparedListener(mp -> {
                    if (!actionHandled && !isFinishing() && !isDestroyed()) {
                        mp.start();
                    }
                });
                player.prepareAsync();
                mediaPlayer = player;
            }
        } catch (Exception ignored) {
            // Notification channel sound still plays even if MediaPlayer cannot start.
        }

        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    v.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, 0),
                            new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ALARM)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build());
                } else {
                    v.vibrate(VIBRATION_PATTERN, 0);
                }
                vibrator = v;
            }
        } catch (Exception ignored) {
        }
    }

    private void stopAlarmAudioAndVibration() {
        if (mediaPlayer != null) {
            try {
                if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        if (vibrator != null) {
            try {
                vibrator.cancel();
            } catch (Exception ignored) {
            }
            vibrator = null;
        }
    }

    private void startPulseAnimation() {
        View outerHalo = findViewById(R.id.alarm_halo_outer);
        View innerHalo = findViewById(R.id.alarm_halo_inner);
        ObjectAnimator outer = ObjectAnimator.ofPropertyValuesHolder(
                outerHalo,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.9f, 1.08f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.9f, 1.08f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.35f, 0.9f));
        outer.setDuration(1100L);
        outer.setRepeatCount(ValueAnimator.INFINITE);
        outer.setRepeatMode(ValueAnimator.REVERSE);
        outer.setInterpolator(new AccelerateDecelerateInterpolator());

        ObjectAnimator inner = ObjectAnimator.ofPropertyValuesHolder(
                innerHalo,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.95f, 1.05f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.95f, 1.05f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 1.0f));
        inner.setDuration(900L);
        inner.setRepeatCount(ValueAnimator.INFINITE);
        inner.setRepeatMode(ValueAnimator.REVERSE);
        inner.setInterpolator(new AccelerateDecelerateInterpolator());

        pulseAnimator = new AnimatorSet();
        pulseAnimator.playTogether(outer, inner);
        pulseAnimator.start();
    }

    private void recordOutcome(DoseStatus status) {
        if (actionHandled) return;
        actionHandled = true;
        stopAlarmAudioAndVibration();
        clearNotification();
        final String targetId = occurrenceId;
        final String uid = activeUid;
        io.execute(() -> {
            MedicationDao dao = MedoraDatabaseProvider.get(getApplicationContext(), uid).medicationDao();
            int changed = dao.recordOutcomeOnce(targetId, status.name(), System.currentTimeMillis());
            if (changed == 1 && status == DoseStatus.TAKEN) {
                StockAlertEvaluator.evaluateAfterDoseTaken(getApplicationContext(), uid, targetId);
            }
            ReminderScheduler.cancel(getApplicationContext(), uid, targetId);
            sendBroadcast(new Intent(ReminderReceiver.ACTION_ALARM_FIRED).setPackage(getPackageName()));
            runOnUiThread(() -> {
                Toast.makeText(this,
                        status == DoseStatus.TAKEN ? "Recorded as Taken." : "Recorded as Did not take.",
                        Toast.LENGTH_SHORT).show();
                openHomeAndFinish();
            });
        });
    }

    private void snoozeDose() {
        if (actionHandled) return;
        actionHandled = true;
        stopAlarmAudioAndVibration();
        clearNotification();
        final String targetId = occurrenceId;
        final String uid = activeUid;
        final long until = Instant.now().plusSeconds(10 * 60L).toEpochMilli();
        io.execute(() -> {
            MedicationDao dao = MedoraDatabaseProvider.get(getApplicationContext(), uid).medicationDao();
            dao.setSnooze(targetId, until);
            DoseOccurrenceEntity updated = dao.occurrence(targetId);
            MedicationEntity med = updated == null ? null : dao.medication(updated.medicationId);
            if (updated != null && med != null) {
                ReminderScheduler.schedule(getApplicationContext(), uid, updated, med);
            }
            sendBroadcast(new Intent(ReminderReceiver.ACTION_ALARM_FIRED).setPackage(getPackageName()));
            runOnUiThread(() -> {
                Toast.makeText(this, "Reminder snoozed for 10 minutes.", Toast.LENGTH_LONG).show();
                openHomeAndFinish();
            });
        });
    }

    private void dismissAlarmOnly() {
        if (actionHandled) return;
        actionHandled = true;
        stopAlarmAudioAndVibration();
        clearNotification();
        sendBroadcast(new Intent(ReminderReceiver.ACTION_ALARM_FIRED).setPackage(getPackageName()));
        openHomeAndFinish();
    }

    private void openHomeAndFinish() {
        Intent home = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(home);
        finish();
    }

    private void clearNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && occurrenceId != null) {
            nm.cancel(occurrenceId.hashCode());
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
