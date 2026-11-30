package com.medora.app.auth;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;
import com.medora.app.R;
import com.medora.app.domain.AuthInputValidator;
import com.medora.app.domain.AuthLaunchRouter;
import com.medora.app.reminder.ReminderReceiver;
import com.medora.app.ui.MedoraLoadingActivity;

/**
 * Authentication-first launcher activity for MEDORA.
 * Existing authenticated sessions skip straight to the MEDORA loading screen;
 * unauthenticated users must sign in or create an account before accessing the app.
 */
public final class AuthActivity extends Activity {
    public static final String EXTRA_AUTH_NOTICE = "com.medora.app.EXTRA_AUTH_NOTICE";
    public static final String EXTRA_ACCOUNT_NOTICE = "com.medora.app.EXTRA_ACCOUNT_NOTICE";
    private static final String STATE_CREATE_MODE = "state_create_mode";

    private FirebaseAuthRepository authRepository;
    private boolean createAccountMode;
    private boolean inFlight;
    private boolean navigated;
    private boolean passwordVisible;
    private boolean confirmVisible;

    private TextView headlineView;
    private TextView subtitleView;
    private Button signInTabButton;
    private Button createTabButton;
    private LinearLayout statusCard;
    private TextView statusTitleView;
    private TextView statusMessageView;
    private LinearLayout nameGroup;
    private EditText nameInput;
    private EditText emailInput;
    private EditText passwordInput;
    private ImageButton passwordToggle;
    private TextView passwordHelper;
    private LinearLayout confirmGroup;
    private EditText confirmInput;
    private ImageButton confirmToggle;
    private LinearLayout forgotRow;
    private Button forgotButton;
    private LinearLayout loadingRow;
    private TextView loadingLabel;
    private Button submitButton;
    private Button switchModeButton;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        authRepository = new FirebaseAuthRepository(this);

        FirebaseUser currentUser = authRepository.currentUser();
        if (AuthLaunchRouter.routeFromEntry(currentUser != null) == AuthLaunchRouter.Destination.LOADING) {
            routeToLoading(null);
            return;
        }

        getWindow().setStatusBarColor(getColor(R.color.medora_canvas));
        getWindow().setNavigationBarColor(getColor(R.color.medora_canvas));
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        setContentView(R.layout.activity_auth);

        View root = findViewById(R.id.auth_root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(
                    view.getPaddingLeft(),
                    insets.getSystemWindowInsetTop() + dp(16),
                    view.getPaddingRight(),
                    insets.getSystemWindowInsetBottom() + dp(24));
            return insets.consumeSystemWindowInsets();
        });
        root.requestApplyInsets();

        bindViews();
        createAccountMode = savedInstanceState != null && savedInstanceState.getBoolean(STATE_CREATE_MODE, false);
        applyModeUi(false);

        String authNotice = getIntent().getStringExtra(EXTRA_AUTH_NOTICE);
        if (authNotice != null && !authNotice.trim().isEmpty()) {
            showStatus(false, getString(R.string.auth_notice_title), authNotice);
        } else if (!authRepository.isConfigured()) {
            showStatus(true, getString(R.string.auth_error_title),
                    "MEDORA could not load Firebase configuration for this app. Check google-services.json and try again.");
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_CREATE_MODE, createAccountMode);
    }

    private void bindViews() {
        headlineView = findViewById(R.id.auth_headline);
        subtitleView = findViewById(R.id.auth_subtitle);
        signInTabButton = findViewById(R.id.auth_tab_sign_in);
        createTabButton = findViewById(R.id.auth_tab_create_account);
        statusCard = findViewById(R.id.auth_status_card);
        statusTitleView = findViewById(R.id.auth_status_title);
        statusMessageView = findViewById(R.id.auth_status_message);
        nameGroup = findViewById(R.id.auth_name_group);
        nameInput = findViewById(R.id.auth_name_input);
        emailInput = findViewById(R.id.auth_email_input);
        passwordInput = findViewById(R.id.auth_password_input);
        passwordToggle = findViewById(R.id.auth_password_toggle);
        passwordHelper = findViewById(R.id.auth_password_helper);
        confirmGroup = findViewById(R.id.auth_confirm_group);
        confirmInput = findViewById(R.id.auth_confirm_input);
        confirmToggle = findViewById(R.id.auth_confirm_toggle);
        forgotRow = findViewById(R.id.auth_forgot_row);
        forgotButton = findViewById(R.id.auth_forgot_button);
        loadingRow = findViewById(R.id.auth_loading_row);
        loadingLabel = findViewById(R.id.auth_loading_label);
        submitButton = findViewById(R.id.auth_submit_button);
        switchModeButton = findViewById(R.id.auth_switch_mode_button);

        signInTabButton.setOnClickListener(v -> {
            if (!inFlight && createAccountMode) {
                createAccountMode = false;
                applyModeUi(true);
            }
        });
        createTabButton.setOnClickListener(v -> {
            if (!inFlight && !createAccountMode) {
                createAccountMode = true;
                applyModeUi(true);
            }
        });
        switchModeButton.setOnClickListener(v -> {
            if (!inFlight) {
                createAccountMode = !createAccountMode;
                applyModeUi(true);
            }
        });

        passwordToggle.setOnClickListener(v -> {
            passwordVisible = !passwordVisible;
            applyPasswordVisibility(passwordInput, passwordToggle, passwordVisible);
        });
        confirmToggle.setOnClickListener(v -> {
            confirmVisible = !confirmVisible;
            applyPasswordVisibility(confirmInput, confirmToggle, confirmVisible);
        });

        forgotButton.setOnClickListener(v -> handlePasswordReset());
        submitButton.setOnClickListener(v -> handleSubmit());

        passwordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (!createAccountMode && actionId == EditorInfo.IME_ACTION_DONE) {
                handleSubmit();
                return true;
            }
            return false;
        });
        confirmInput.setOnEditorActionListener((v, actionId, event) -> {
            if (createAccountMode && actionId == EditorInfo.IME_ACTION_DONE) {
                handleSubmit();
                return true;
            }
            return false;
        });

        TextWatcher clearErrorsOnType = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                clearStatus();
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        emailInput.addTextChangedListener(clearErrorsOnType);
        passwordInput.addTextChangedListener(clearErrorsOnType);
        confirmInput.addTextChangedListener(clearErrorsOnType);
    }

    private void applyModeUi(boolean clearNotice) {
        if (clearNotice) {
            clearStatus();
            emailInput.setError(null);
            passwordInput.setError(null);
            confirmInput.setError(null);
        }

        if (createAccountMode) {
            headlineView.setText(R.string.auth_create_title);
            subtitleView.setText(R.string.auth_create_subtitle);
            signInTabButton.setBackgroundResource(android.R.color.transparent);
            signInTabButton.setTextColor(getColor(R.color.medora_muted));
            createTabButton.setBackgroundResource(R.drawable.bg_segmented_active);
            createTabButton.setTextColor(getColor(R.color.medora_deep_teal));
            nameGroup.setVisibility(View.VISIBLE);
            passwordHelper.setVisibility(View.VISIBLE);
            confirmGroup.setVisibility(View.VISIBLE);
            forgotRow.setVisibility(View.GONE);
            passwordInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
            submitButton.setText(R.string.auth_action_create_account);
            switchModeButton.setText(R.string.auth_switch_to_sign_in);
        } else {
            headlineView.setText(R.string.auth_sign_in_title);
            subtitleView.setText(R.string.auth_sign_in_subtitle);
            signInTabButton.setBackgroundResource(R.drawable.bg_segmented_active);
            signInTabButton.setTextColor(getColor(R.color.medora_deep_teal));
            createTabButton.setBackgroundResource(android.R.color.transparent);
            createTabButton.setTextColor(getColor(R.color.medora_muted));
            nameGroup.setVisibility(View.GONE);
            passwordHelper.setVisibility(View.GONE);
            confirmGroup.setVisibility(View.GONE);
            forgotRow.setVisibility(View.VISIBLE);
            passwordInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
            submitButton.setText(R.string.auth_action_sign_in);
            switchModeButton.setText(R.string.auth_switch_to_create);
        }
    }

    private void applyPasswordVisibility(EditText field, ImageButton toggle, boolean visible) {
        int selectionStart = field.getSelectionStart();
        int selectionEnd = field.getSelectionEnd();
        field.setTransformationMethod(visible
                ? HideReturnsTransformationMethod.getInstance()
                : PasswordTransformationMethod.getInstance());
        toggle.setImageResource(visible ? R.drawable.ic_visibility : R.drawable.ic_visibility_off);
        toggle.setContentDescription(getString(visible ? R.string.auth_hide_password : R.string.auth_show_password));
        if (selectionStart >= 0 && selectionEnd >= 0) {
            field.setSelection(selectionStart, selectionEnd);
        }
    }

    private void handleSubmit() {
        if (inFlight || navigated) return;
        clearStatus();
        emailInput.setError(null);
        passwordInput.setError(null);
        confirmInput.setError(null);

        if (!authRepository.isConfigured()) {
            showStatus(true, getString(R.string.auth_error_title),
                    "Firebase Authentication is not configured for this app.");
            return;
        }

        String rawEmail = textOf(emailInput);
        String password = passwordInput.getText() == null ? "" : passwordInput.getText().toString();

        if (createAccountMode) {
            String confirm = confirmInput.getText() == null ? "" : confirmInput.getText().toString();
            AuthInputValidator.ValidationResult result =
                    AuthInputValidator.validateCreateAccount(rawEmail, password, confirm);
            if (!result.valid) {
                presentValidationError(result);
                return;
            }
            String displayName = AuthInputValidator.normalizeDisplayName(textOf(nameInput));
            setBusy(true, getString(R.string.auth_busy_create_account));
            authRepository.createAccount(result.normalizedEmail, password, displayName, (success, message) ->
                    runOnUiThread(() -> onAuthFinished(success, message, true)));
        } else {
            AuthInputValidator.ValidationResult result =
                    AuthInputValidator.validateSignIn(rawEmail, password);
            if (!result.valid) {
                presentValidationError(result);
                return;
            }
            setBusy(true, getString(R.string.auth_busy_sign_in));
            authRepository.signIn(result.normalizedEmail, password, (success, message) ->
                    runOnUiThread(() -> onAuthFinished(success, message, false)));
        }
    }

    private void handlePasswordReset() {
        if (inFlight || navigated) return;
        clearStatus();
        emailInput.setError(null);

        if (!authRepository.isConfigured()) {
            showStatus(true, getString(R.string.auth_error_title),
                    "Firebase Authentication is not configured for this app.");
            return;
        }

        AuthInputValidator.ValidationResult result = AuthInputValidator.validateEmailOnly(textOf(emailInput));
        if (!result.valid) {
            presentValidationError(result);
            return;
        }

        setBusy(true, getString(R.string.auth_busy_reset));
        authRepository.sendPasswordReset(result.normalizedEmail, (success, message) ->
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    setBusy(false, null);
                    showStatus(!success,
                            getString(success ? R.string.auth_notice_title : R.string.auth_error_title),
                            message);
                }));
    }

    private void presentValidationError(AuthInputValidator.ValidationResult result) {
        EditText target;
        switch (result.invalidField) {
            case EMAIL: target = emailInput; break;
            case CONFIRM_PASSWORD: target = confirmInput; break;
            default: target = passwordInput; break;
        }
        target.setError(result.message);
        target.requestFocus();
        showStatus(true, getString(R.string.auth_error_title), result.message);
    }

    private void onAuthFinished(boolean success, String message, boolean createdAccount) {
        if (isFinishing() || isDestroyed()) return;
        setBusy(false, null);

        FirebaseUser user = authRepository.currentUser();
        if (!success || user == null) {
            showStatus(true, getString(R.string.auth_error_title), message);
            return;
        }

        String accountNotice = createdAccount || !user.isEmailVerified() ? message : null;
        routeToLoading(accountNotice);
    }

    private void routeToLoading(@Nullable String accountNotice) {
        if (navigated) return;
        navigated = true;

        Intent next = new Intent(this, MedoraLoadingActivity.class);
        String occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId != null) {
            next.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        }
        if (accountNotice != null && !accountNotice.trim().isEmpty()) {
            next.putExtra(EXTRA_ACCOUNT_NOTICE, accountNotice);
        }
        next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(next);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    private void setBusy(boolean busy, @Nullable String busyText) {
        inFlight = busy;
        loadingRow.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (busyText != null) loadingLabel.setText(busyText);

        submitButton.setEnabled(!busy);
        submitButton.setText(busy
                ? (busyText != null ? busyText : getString(R.string.auth_busy_sign_in))
                : getString(createAccountMode ? R.string.auth_action_create_account : R.string.auth_action_sign_in));
        signInTabButton.setEnabled(!busy);
        createTabButton.setEnabled(!busy);
        switchModeButton.setEnabled(!busy);
        forgotButton.setEnabled(!busy);
        nameInput.setEnabled(!busy);
        emailInput.setEnabled(!busy);
        passwordInput.setEnabled(!busy);
        confirmInput.setEnabled(!busy);
    }

    private void showStatus(boolean isError, String title, String message) {
        statusCard.setBackgroundResource(isError ? R.drawable.bg_status_error : R.drawable.bg_status_info);
        statusTitleView.setTextColor(getColor(isError ? R.color.medora_alert : R.color.medora_deep_teal));
        statusTitleView.setText(title);
        statusMessageView.setText(message);
        statusCard.setVisibility(View.VISIBLE);
    }

    private void clearStatus() {
        if (statusCard != null) statusCard.setVisibility(View.GONE);
    }

    private static String textOf(EditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
