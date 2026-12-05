package com.medora.app.ui;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.MainActivity;
import com.medora.app.R;
import com.medora.app.auth.AuthActivity;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.MedoraAppInitializer;
import com.medora.app.reminder.ReminderReceiver;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Premium MEDORA loading and data initialization screen shown after authentication
 * succeeds (or when an authenticated session launches the app) before opening the Dashboard.
 */
public final class MedoraLoadingActivity extends Activity {
    private static final long MIN_TRANSITION_MS = 850L;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private FirebaseAuthRepository authRepository;
    private View outerHalo;
    private View innerHalo;
    private ProgressBar progressBar;
    private TextView statusText;
    private TextView userPill;
    private LinearLayout errorCard;
    private TextView errorMessage;

    @Nullable private AnimatorSet pulseAnimator;
    private boolean initializing;
    private boolean navigated;
    @Nullable private Object backCallback;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        authRepository = new FirebaseAuthRepository(this);

        FirebaseUser user = authRepository.currentUser();
        if (user == null) {
            redirectToAuth(null);
            return;
        }

        setContentView(R.layout.activity_loading);

        View root = findViewById(R.id.loading_root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(
                    view.getPaddingLeft(),
                    insets.getSystemWindowInsetTop() + dp(24),
                    view.getPaddingRight(),
                    insets.getSystemWindowInsetBottom() + dp(24));
            return insets.consumeSystemWindowInsets();
        });
        root.requestApplyInsets();

        outerHalo = findViewById(R.id.loading_halo_outer);
        innerHalo = findViewById(R.id.loading_halo_inner);
        progressBar = findViewById(R.id.loading_progress);
        statusText = findViewById(R.id.loading_status_text);
        userPill = findViewById(R.id.loading_user_pill);
        errorCard = findViewById(R.id.loading_error_card);
        errorMessage = findViewById(R.id.loading_error_message);
        Button retryButton = findViewById(R.id.loading_retry_button);
        Button signOutButton = findViewById(R.id.loading_sign_out_button);

        String email = user.getEmail();
        if (email != null && !email.trim().isEmpty()) {
            userPill.setText("Signed in as " + email.trim());
            userPill.setVisibility(View.VISIBLE);
        }

        retryButton.setOnClickListener(v -> startInitialization());
        signOutButton.setOnClickListener(v -> {
            authRepository.signOut();
            MedoraAppInitializer.reset();
            redirectToAuth("Signed out. Sign in again to continue.");
        });

        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = BackApi33.register(this, () -> {
                // Keep initialization uninterrupted; users can cancel only from the error recovery card.
            });
        }

        startHaloAnimation();
        startInitialization();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!navigated && authRepository != null && authRepository.currentUser() == null) {
            redirectToAuth(null);
        }
    }

    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        if (errorCard != null && errorCard.getVisibility() == View.VISIBLE) {
            finishAffinity();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mainHandler.removeCallbacksAndMessages(null);
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            BackApi33.unregister(this, backCallback);
            backCallback = null;
        }
        executor.shutdownNow();
    }

    private void startHaloAnimation() {
        ObjectAnimator outerPulse = ObjectAnimator.ofPropertyValuesHolder(
                outerHalo,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.92f, 1.06f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.92f, 1.06f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.45f, 0.9f));
        outerPulse.setDuration(1500L);
        outerPulse.setRepeatCount(ValueAnimator.INFINITE);
        outerPulse.setRepeatMode(ValueAnimator.REVERSE);
        outerPulse.setInterpolator(new AccelerateDecelerateInterpolator());

        ObjectAnimator innerPulse = ObjectAnimator.ofPropertyValuesHolder(
                innerHalo,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.96f, 1.04f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.96f, 1.04f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.65f, 1.0f));
        innerPulse.setDuration(1200L);
        innerPulse.setRepeatCount(ValueAnimator.INFINITE);
        innerPulse.setRepeatMode(ValueAnimator.REVERSE);
        innerPulse.setInterpolator(new AccelerateDecelerateInterpolator());

        pulseAnimator = new AnimatorSet();
        pulseAnimator.playTogether(outerPulse, innerPulse);
        pulseAnimator.start();
    }

    private void startInitialization() {
        if (initializing || navigated) return;
        FirebaseUser user = authRepository.currentUser();
        if (user == null) {
            redirectToAuth(null);
            return;
        }

        initializing = true;
        errorCard.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        statusText.setText(R.string.loading_step_auth);

        final long startedAtMs = SystemClock.elapsedRealtime();
        executor.execute(() -> {
            try {
                MedoraAppInitializer.initialize(getApplicationContext(), user, step -> mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed() || navigated) return;
                    switch (step) {
                        case PREPARING_DATA:
                            statusText.setText(R.string.loading_step_data);
                            break;
                        case SCHEDULING_REMINDERS:
                            statusText.setText(R.string.loading_step_reminders);
                            break;
                        case READY:
                            statusText.setText(R.string.loading_step_ready);
                            break;
                    }
                }));

                long elapsed = SystemClock.elapsedRealtime() - startedAtMs;
                long remainingDelay = Math.max(0L, MIN_TRANSITION_MS - elapsed);
                mainHandler.postDelayed(() -> {
                    initializing = false;
                    if (!isFinishing() && !isDestroyed()) {
                        openDashboard();
                    }
                }, remainingDelay);
            } catch (Exception failure) {
                mainHandler.post(() -> {
                    initializing = false;
                    if (isFinishing() || isDestroyed()) return;
                    progressBar.setVisibility(View.INVISIBLE);
                    statusText.setText(R.string.loading_error_title);
                    errorMessage.setText(failure.getMessage() == null || failure.getMessage().trim().isEmpty()
                            ? "MEDORA could not finish loading your local data. Please try again."
                            : failure.getMessage());
                    errorCard.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void openDashboard() {
        if (navigated) return;
        FirebaseUser user = authRepository.currentUser();
        if (user == null || !MedoraAppInitializer.isInitializedFor(user.getUid())) {
            redirectToAuth(null);
            return;
        }
        navigated = true;

        Intent dashboard = new Intent(this, MainActivity.class);
        String occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId != null) {
            dashboard.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        }
        String accountNotice = getIntent().getStringExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE);
        if (accountNotice != null && !accountNotice.trim().isEmpty()) {
            dashboard.putExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE, accountNotice);
        }
        dashboard.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(dashboard);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    private void redirectToAuth(@Nullable String notice) {
        if (navigated) return;
        navigated = true;

        Intent authIntent = new Intent(this, AuthActivity.class);
        String occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId != null) {
            authIntent.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        }
        if (notice != null && !notice.trim().isEmpty()) {
            authIntent.putExtra(AuthActivity.EXTRA_AUTH_NOTICE, notice);
        }
        authIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(authIntent);
        finish();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @RequiresApi(33)
    private static final class BackApi33 {
        static Object register(Activity activity, Runnable onBack) {
            android.window.OnBackInvokedCallback callback = onBack::run;
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return callback;
        }

        static void unregister(Activity activity, Object token) {
            if (token instanceof android.window.OnBackInvokedCallback) {
                activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) token);
            }
        }
    }
}
