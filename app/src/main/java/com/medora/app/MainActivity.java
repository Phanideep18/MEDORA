package com.medora.app;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.medora.app.auth.AuthActivity;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.MedoraAppInitializer;
import com.medora.app.data.cloud.FirestoreSyncRepository;
import com.medora.app.domain.AuthLaunchRouter;
import com.medora.app.ui.MedoraLoadingActivity;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.export.DoseHistoryPdfExporter;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedicationScheduleEntity;
import com.medora.app.data.room.MedoraDatabase;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.RoomDoseOutcomeRepository;
import com.medora.app.data.room.RoomScheduleRepository;
import com.medora.app.domain.AdherenceSummary;
import com.medora.app.domain.DoseStatus;
import com.medora.app.domain.NonNegativeQuantityParser;
import com.medora.app.domain.ReminderStatusMessage;
import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.StockEstimateCalculator;
import com.medora.app.domain.SummaryComparison;
import com.medora.app.reminder.ReminderReceiver;
import com.medora.app.reminder.ReminderScheduler;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Native, accessible MEDORA shell. Data and calculations stay in Room/core repositories. */
public final class MainActivity extends Activity {
    private static final int REQUEST_POST_NOTIFICATIONS = 504;
    private static final int REQUEST_EXPORT_PDF = 505;
    private static final int REQUEST_PRESCRIPTION_IMAGE = 506;
    private static final int REQUEST_REFILL_NOTIFICATIONS = 507;
    private static final int DEEP = 0xff123b38;
    private static final int TEAL = 0xff2e6f64;
    private static final int SAGE = 0xffdcece3;
    private static final int CANVAS = 0xfff7f8f3;
    private static final int AMBER = 0xffe6b767;
    private static final int SUCCESS = 0xff418064;
    private static final int ALERT = 0xffb65c54;
    private static final int INK = 0xff213936;
    private static final int MUTED = 0xff63736f;
    private static final int WHITE = 0xffffffff;
    private static final int LINE = 0xffe5e9e3;
    private static final int LILAC = 0xffeee9f6;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault());
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault());

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<LocalTime> formTimes = new ArrayList<>();
    private MedoraDatabase database;
    private MedicationDao dao;
    private FrameLayout host;
    private LinearLayout navigation;
    private String screen = "home";
    private String formReturnScreen = "medicines";
    private String detailsReturnScreen = "medicines";
    private String selectedMedicationId;
    private String selectedOccurrenceId;
    private String editingMedicationId;
    private boolean exactAlarmReceiverRegistered;
    private boolean backCallbackRegistered;
    private final OnBackInvokedCallback backInvokedCallback = this::handleSystemBack;
    private boolean simpleView;
    private FirebaseAuthRepository firebaseAuthRepository;
    private FirestoreSyncRepository firestoreSyncRepository;
    private boolean cloudSyncInProgress;
    private boolean authRedirecting;
    private boolean liveRefreshReceiverRegistered;
    private final android.os.Handler dueRefreshHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final BroadcastReceiver liveRefreshReceiver = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (dao != null && "home".equals(screen) && !isFinishing() && !isDestroyed()) {
                refreshData(false);
            }
        }
    };
    private final FirebaseAuth.AuthStateListener authStateListener = auth -> {
        if (auth.getCurrentUser() == null && !isFinishing() && !isDestroyed()) {
            runOnUiThread(() -> redirectToAuth(null));
        }
    };
    private String accountNotice;
    private float textScale = 1.0f;
    private final BroadcastReceiver exactAlarmStateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(intent.getAction())) refreshData();
        }
    };
    private String formDosageForm = "Tablet";
    private EditText nameInput, dosageInput, stockInput, thresholdInput, stockUnitsInput, stockUnitInput;
    private TextView formTimesValue, formStartValue, formEndValue;
    private Switch remindersSwitch;
    private LocalDate formStart = LocalDate.now();
    private LocalDate formEnd;
    private Snapshot snapshot = new Snapshot();

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        if (!ensureAuthenticatedEntry()) return;

        getWindow().setStatusBarColor(CANVAS);
        getWindow().setNavigationBarColor(CANVAS);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        setContentView(R.layout.activity_main);
        View appRoot = findViewById(R.id.app_root);
        appRoot.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(view.getPaddingLeft(), insets.getSystemWindowInsetTop(),
                    view.getPaddingRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        appRoot.requestApplyInsets();
        host = findViewById(R.id.screen_host);
        navigation = findViewById(R.id.bottom_navigation);
        database = MedoraDatabaseProvider.get(this);
        dao = database.medicationDao();
        simpleView = getPreferences(MODE_PRIVATE).getBoolean("simple_view", false);
        textScale = getPreferences(MODE_PRIVATE).getFloat("text_scale", 1.0f);
        ReminderReceiver.ensureChannel(this);
        IntentFilter exactFilter = new IntentFilter(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(exactAlarmStateReceiver, exactFilter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(exactAlarmStateReceiver, exactFilter);
        exactAlarmReceiverRegistered = true;
        applyLaunchIntent(getIntent());
        buildNavigation();
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backInvokedCallback);
            backCallbackRegistered = true;
        }
        refreshData();
    }

    @Override protected void onStart() {
        super.onStart();
        authRepository().addAuthStateListener(authStateListener);
        if (authRepository().currentUser() == null) {
            redirectToAuth(null);
            return;
        }
        if (!liveRefreshReceiverRegistered) {
            IntentFilter liveFilter = new IntentFilter(ReminderReceiver.ACTION_ALARM_FIRED);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(liveRefreshReceiver, liveFilter, RECEIVER_NOT_EXPORTED);
            else registerReceiver(liveRefreshReceiver, liveFilter);
            liveRefreshReceiverRegistered = true;
        }
    }

    @Override protected void onStop() {
        super.onStop();
        dueRefreshHandler.removeCallbacksAndMessages(null);
        authRepository().removeAuthStateListener(authStateListener);
        if (liveRefreshReceiverRegistered) {
            unregisterReceiver(liveRefreshReceiver);
            liveRefreshReceiverRegistered = false;
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!ensureAuthenticatedEntry()) return;
        applyLaunchIntent(intent);
        if (dao != null) refreshData();
    }

    private void applyLaunchIntent(@Nullable Intent intent) {
        if (intent == null) return;
        String launchedForOccurrence = intent.getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (launchedForOccurrence != null) {
            selectedOccurrenceId = launchedForOccurrence;
            screen = "record";
        }
        String incomingNotice = intent.getStringExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE);
        if (incomingNotice != null && !incomingNotice.trim().isEmpty()) {
            accountNotice = incomingNotice;
        }
    }

    private boolean ensureAuthenticatedEntry() {
        FirebaseUser user = authRepository().currentUser();
        AuthLaunchRouter.Destination destination = AuthLaunchRouter.routeFromDashboardEntry(
                user != null,
                MedoraAppInitializer.isInitializedFor(user == null ? null : user.getUid()));
        if (destination == AuthLaunchRouter.Destination.AUTH) {
            redirectToAuth(null);
            return false;
        }
        if (destination == AuthLaunchRouter.Destination.LOADING) {
            redirectToLoading();
            return false;
        }
        return true;
    }

    private void redirectToLoading() {
        if (authRedirecting || isFinishing()) return;
        authRedirecting = true;
        Intent next = new Intent(this, MedoraLoadingActivity.class);
        String occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId != null) next.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        String notice = getIntent().getStringExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE);
        if (notice != null) next.putExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE, notice);
        next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(next);
        finish();
    }

    private void redirectToAuth(@Nullable String notice) {
        if (authRedirecting || isFinishing()) return;
        authRedirecting = true;
        Intent authIntent = new Intent(this, AuthActivity.class);
        String occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId != null) authIntent.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        if (notice != null && !notice.trim().isEmpty()) authIntent.putExtra(AuthActivity.EXTRA_AUTH_NOTICE, notice);
        authIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(authIntent);
        finish();
    }

    private void performSignOut(String notice) {
        authRepository().removeAuthStateListener(authStateListener);
        authRepository().signOut();
        MedoraAppInitializer.reset();
        redirectToAuth(notice);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (exactAlarmReceiverRegistered) unregisterReceiver(exactAlarmStateReceiver);
        if (Build.VERSION.SDK_INT >= 33 && backCallbackRegistered) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backInvokedCallback);
        }
        io.shutdown();
    }

    @Override public void onBackPressed() {
        if (navigateBack()) return;
        super.onBackPressed();
    }

    private void handleSystemBack() {
        if (!navigateBack()) finish();
    }

    private boolean navigateBack() {
        switch (screen) {
            case "form":
                clearForm();
                screen = formReturnScreen;
                break;
            case "details":
                screen = detailsReturnScreen;
                selectedMedicationId = null;
                break;
            case "history":
                screen = "details";
                break;
            case "record":
                screen = "home";
                selectedOccurrenceId = null;
                break;
            case "archived":
            case "stock":
            case "caregiver-preview":
                screen = "profile";
                break;
            case "help":
            case "account":
                screen = "profile";
                break;
            default:
                return false;
        }
        render();
        return true;
    }

    @Override protected void onResume() {
        super.onResume();
        if (!ensureAuthenticatedEntry()) return;
        if (dao != null) refreshData();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_PRESCRIPTION_IMAGE) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            Uri selected = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(selected, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException failure) {
                Toast.makeText(this, "MEDORA could not keep access to that image. Choose another image.", Toast.LENGTH_LONG).show();
                return;
            }
            String medicationId = selectedMedicationId;
            io.execute(() -> {
                MedicationEntity med = dao.medication(medicationId);
                if (med == null) return;
                Uri previous = med.prescriptionImageUri == null ? null : Uri.parse(med.prescriptionImageUri);
                med.prescriptionImageUri = selected.toString();
                med.updatedAtEpochMs = System.currentTimeMillis();
                dao.updateMedication(med);
                if (previous != null && !previous.equals(selected)) {
                    try { getContentResolver().releasePersistableUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (SecurityException ignored) { }
                }
                runOnUiThread(() -> { refreshData(); Toast.makeText(this, "Prescription image linked on this device.", Toast.LENGTH_LONG).show(); });
            });
            return;
        }
        if (requestCode != REQUEST_EXPORT_PDF || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        MedicationEntity medication = findMedication(selectedMedicationId);
        if (medication == null) return;
        Uri destination = data.getData();
        List<DoseOccurrenceEntity> records = new ArrayList<>(snapshot.history.getOrDefault(medication.medicationId, Collections.emptyList()));
        io.execute(() -> {
            try {
                DoseHistoryPdfExporter.export(getApplicationContext(), destination, medication, records);
                runOnUiThread(() -> Toast.makeText(this, "Dose history PDF saved.", Toast.LENGTH_LONG).show());
            } catch (Exception failure) {
                runOnUiThread(() -> Toast.makeText(this, "Could not save the PDF. Choose another location and try again.", Toast.LENGTH_LONG).show());
            }
        });
    }

    private void buildNavigation() {
        navigation.removeAllViews();
        addNavItem("⌂", "Home", "home");
        addNavItem("▤", "Medicines", "medicines");
        addNavItem("◷", "Insights", "insights");
        addNavItem("○", "Profile", "profile");
    }

    private void addNavItem(String icon, String label, String destination) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(dp(56));
        item.setFocusable(true);
        item.setClickable(true);
        item.setSelected(destination.equals(screen));
        item.setContentDescription(label + " tab" + (destination.equals(screen) ? ", selected" : ""));
        TextView glyph = text(icon, 18, destination.equals(screen) ? DEEP : MUTED, true);
        TextView title = text(label, 12, destination.equals(screen) ? DEEP : MUTED, destination.equals(screen));
        item.addView(glyph);
        item.addView(title);
        item.setOnClickListener(v -> { screen = destination; selectedMedicationId = null; selectedOccurrenceId = null; render(); });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(64), 1);
        navigation.addView(item, params);
    }

    private void refreshData() { refreshData(true); }

    private void refreshData(boolean allowAutomaticCloudSync) {
        if (authRepository().currentUser() == null) {
            redirectToAuth(null);
            return;
        }
        io.execute(() -> {
            LocalDate today = LocalDate.now();
            ZoneId zone = ZoneId.systemDefault();
            long now = System.currentTimeMillis();
            List<MedicationEntity> medications = dao.allMedications();
            for (MedicationEntity med : medications) {
                if (med.archived) continue;
                for (MedicationScheduleEntity schedule : dao.activeSchedules(med.medicationId)) {
                    LocalDate start = LocalDate.ofEpochDay(schedule.effectiveFromEpochDay);
                    if (med.endDateEpochDay != null) {
                        LocalDate medEnd = LocalDate.ofEpochDay(med.endDateEpochDay);
                        if (schedule.effectiveThroughEpochDay == null || medEnd.isBefore(LocalDate.ofEpochDay(schedule.effectiveThroughEpochDay))) {
                            schedule.effectiveThroughEpochDay = med.endDateEpochDay;
                        }
                    }
                    LocalDate through = schedule.effectiveThroughEpochDay == null ? today.plusDays(14)
                            : LocalDate.ofEpochDay(schedule.effectiveThroughEpochDay);
                    if (start.isAfter(through)) continue;
                    if (!med.paused) new RoomScheduleRepository(dao).materialize(schedule, start, through, zone, Instant.ofEpochMilli(now));
                }
            }
            Snapshot loaded = new Snapshot();
            loaded.medications = dao.allMedications();
            for (MedicationEntity med : loaded.medications) {
                List<MedicationScheduleEntity> schedules = dao.activeSchedules(med.medicationId);
                loaded.schedules.put(med.medicationId, schedules);
                if (!med.archived && !med.paused) loaded.activeCount++;
                if (med.paused && !med.archived) loaded.pausedCount++;
                List<DoseOccurrenceEntity> history = new ArrayList<>();
                for (DoseOccurrenceEntity occurrence : dao.occurrencesForMedication(med.medicationId)) {
                    if (occurrence.scheduledAtEpochMs <= now) history.add(occurrence);
                }
                loaded.history.put(med.medicationId, history);
                if (med.stockCount != null && med.stockUnitsPerDose != null && med.stockUnitsPerDose > 0
                        && med.stockBaselineAtEpochMs != null) {
                    List<DoseOccurrence> stockRecords = new ArrayList<>();
                    for (DoseOccurrenceEntity dose : dao.stockTakenOccurrences(med.medicationId, med.stockBaselineAtEpochMs, now)) {
                        stockRecords.add(new DoseOccurrence(dose.occurrenceId, dose.medicationId,
                                Instant.ofEpochMilli(dose.scheduledAtEpochMs),
                                Instant.ofEpochMilli(dose.recordedAtEpochMs == null ? dose.scheduledAtEpochMs : dose.recordedAtEpochMs),
                                DoseStatus.TAKEN));
                    }
                    OptionalInt remaining = StockEstimateCalculator.estimateRemaining(med.stockCount,
                            med.stockUnitsPerDose, Instant.ofEpochMilli(med.stockBaselineAtEpochMs),
                            Instant.ofEpochMilli(now), stockRecords);
                    if (remaining.isPresent()) loaded.stockRemaining.put(med.medicationId, remaining.getAsInt());
                }
            }
            long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
            long tomorrow = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            loaded.todayOccurrences = dao.plannedOccurrences(dayStart, tomorrow);
            Map<String,MedicationEntity> medsById = new HashMap<>();
            for (MedicationEntity med : loaded.medications) medsById.put(med.medicationId, med);
            long alarmHorizon = today.plusDays(14).atStartOfDay(zone).toInstant().toEpochMilli();
            loaded.upcomingOccurrences = dao.plannedOccurrences(dayStart, alarmHorizon);
            for (DoseOccurrenceEntity occurrence : loaded.upcomingOccurrences) {
                MedicationEntity med = medsById.get(occurrence.medicationId);
                if (med != null && med.remindersEnabled) ReminderScheduler.schedule(getApplicationContext(), occurrence, med);
                if (loaded.nextScheduledOccurrence == null && occurrence.scheduledAtEpochMs >= now
                        && DoseStatus.UNCONFIRMED.name().equals(occurrence.status)) {
                    loaded.nextScheduledOccurrence = occurrence;
                }
            }
            RoomDoseOutcomeRepository doseOutcomes = new RoomDoseOutcomeRepository(dao);
            LocalDate weekStart = today.minusDays(6);
            loaded.weekSummary = doseOutcomes.summarize(weekStart.atStartOfDay(zone).toInstant(),
                    today.plusDays(1).atStartOfDay(zone).toInstant(), Instant.ofEpochMilli(now));
            LocalDate previousWeekStart = weekStart.minusDays(7);
            loaded.previousWeekSummary = doseOutcomes.summarize(previousWeekStart.atStartOfDay(zone).toInstant(),
                    weekStart.atStartOfDay(zone).toInstant(), Instant.ofEpochMilli(now));
            LocalDate monthStart = today.minusDays(29);
            loaded.monthSummary = doseOutcomes.summarize(monthStart.atStartOfDay(zone).toInstant(),
                    today.plusDays(1).atStartOfDay(zone).toInstant(), Instant.ofEpochMilli(now));
            LocalDate previousMonthStart = monthStart.minusDays(30);
            loaded.previousMonthSummary = doseOutcomes.summarize(previousMonthStart.atStartOfDay(zone).toInstant(),
                    monthStart.atStartOfDay(zone).toInstant(), Instant.ofEpochMilli(now));
            for (int offset = 6; offset >= 0; offset--) {
                LocalDate date = today.minusDays(offset);
                loaded.days.add(new DaySummary(date, doseOutcomes.summarize(date.atStartOfDay(zone).toInstant(),
                        date.plusDays(1).atStartOfDay(zone).toInstant(), Instant.ofEpochMilli(now))));
            }
            runOnUiThread(() -> {
                if (authRepository().currentUser() == null) {
                    redirectToAuth(null);
                    return;
                }
                snapshot = loaded;
                if (!isFinishing()) {
                    render();
                    if (allowAutomaticCloudSync) syncCloudIfLinked();
                }
            });
        });
    }

    private void render() {
        if (host == null) return;
        host.removeAllViews();
        navigation.setVisibility(isPrimary(screen) ? View.VISIBLE : View.GONE);
        buildNavigation();
        switch (screen) {
            case "home": showHome(); break;
            case "medicines": showMedicines(); break;
            case "insights": showInsights(); break;
            case "profile": showProfile(); break;
            case "account": showAccount(); break;
            case "help": showHelp(); break;
            case "onboarding": showOnboarding(); break;
            case "caregiver-preview": showCaregiverPreview(); break;
            case "stock": showStockReview(); break;
            case "form": showForm(); break;
            case "details": showDetails(); break;
            case "record": showRecordDose(); break;
            case "history": showHistory(); break;
            case "archived": showArchived(); break;
            default: screen = "home"; showHome();
        }
    }

    private boolean isPrimary(String name) {
        return name.equals("home") || name.equals("medicines") || name.equals("insights") || name.equals("profile");
    }

    private LinearLayout beginScreen(String eyebrow, String title, String subtitle) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22), dp(18), dp(22), dp(28));
        page.setBackgroundColor(CANVAS);
        scroll.addView(page);
        host.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        if (eyebrow != null) addBrandHeader(page, eyebrow);
        if (title != null) add(page, text(title, 28, DEEP, true), 0, dp(5));
        if (subtitle != null) add(page, text(subtitle, 16, MUTED, false), 0, dp(14));
        return page;
    }

    private void showOnboarding() {
        LinearLayout page = beginScreen("WELCOME TO MEDORA", "Your medicines, at your pace", "Keep a clear record of the schedule you enter and the dose outcomes you report.");
        infoCard(page, "Your information stays private", "Your dose records stay private to your MEDORA account. Dose records show what you reported; they do not verify that a dose was taken.");
        sectionHeading(page, "Choose a readable text size", null);
        actionButton(page, (textScale < 1.15f ? "✓  " : "") + "Standard text", textScale < 1.15f,
                () -> setTextScale(1.0f));
        actionButton(page, (textScale >= 1.15f ? "✓  " : "") + "Larger text", textScale >= 1.15f,
                () -> setTextScale(1.25f));
        infoCard(page, "Reminders are optional", "MEDORA will explain notification access if you turn reminders on. You can continue without reminders.");
        actionButton(page, "Continue", true, () -> {
            getPreferences(MODE_PRIVATE).edit().putBoolean("setup_complete", true).apply();
            screen = "home";
            render();
        });
    }

    private void setTextScale(float scale) {
        textScale = scale;
        getPreferences(MODE_PRIVATE).edit().putFloat("text_scale", scale).apply();
        render();
    }

    private void addBrandHeader(LinearLayout page, String context) {
        LinearLayout row = horizontal();
        LinearLayout brand = vertical();
        brand.addView(text("MEDORA", 16, DEEP, true));
        brand.addView(text(context, 12, TEAL, true));
        row.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        TextView profile = text("P", 16, DEEP, true);
        profile.setGravity(Gravity.CENTER);
        profile.setBackground(circle(SAGE));
        profile.setContentDescription("Profile");
        profile.setMinimumWidth(dp(44)); profile.setMinimumHeight(dp(44));
        row.addView(profile);
        add(page, row, 0, dp(20));
    }

    private void showHome() {
        LinearLayout page = beginScreen("YOUR CARE, IN RHYTHM", null, null);
        LocalDate today = LocalDate.now();
        boolean largeText = getResources().getConfiguration().fontScale * textScale >= 1.4f;
        FirebaseUser currentUser = authRepository().currentUser();
        String greetingBase = java.time.LocalTime.now().getHour() < 12 ? "Good morning" : java.time.LocalTime.now().getHour() < 18 ? "Good afternoon" : "Good evening";
        String displayName = currentUser == null || currentUser.getDisplayName() == null ? "" : currentUser.getDisplayName().trim();
        String greeting = displayName.isEmpty() ? greetingBase : greetingBase + ", " + displayName;
        add(page, text(today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())).toUpperCase(Locale.getDefault()), 12, TEAL, true), 0, dp(largeText ? 2 : 7));
        add(page, text(greeting, 28, DEEP, true), 0, dp(largeText ? 0 : 3));
        if (!largeText) add(page, text("A little consistency goes a long way.", 16, MUTED, false), 0, dp(16));
        if (accountNotice != null && !accountNotice.trim().isEmpty()) {
            LinearLayout noticeCard = whiteCard(page);
            add(noticeCard, text("Account update", 17, DEEP, true), 0, dp(6));
            add(noticeCard, text(accountNotice, 14, INK, false), 0, dp(10));
            actionButton(noticeCard, "Open Firebase account", false, () -> { screen = "account"; render(); });
            actionButton(noticeCard, "Dismiss", false, () -> { accountNotice = null; render(); });
        }
        DoseOccurrenceEntity nextDose = nextDoseForHome();
        scheduleNextDueRefresh(nextDose);
        boolean nextDueNow = nextDose != null
                && "UNCONFIRMED".equals(nextDose.status)
                && nextDose.scheduledAtEpochMs <= System.currentTimeMillis();
        String nextDate = nextDose == null ? null : LocalDate.ofEpochDay(nextDose.scheduledLocalDateEpochDay)
                .format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()));
        sectionHeading(page, nextDose == null ? "TODAY'S PLAN"
                : (nextDueNow ? "DUE NOW · NEXT SCHEDULED DOSE" : "NEXT SCHEDULED DOSE"), nextDate);
        if (nextDose != null) {
            doseCard(page, nextDose, true);
        } else if (snapshot.todayOccurrences.isEmpty()) {
            infoCard(page, "Nothing scheduled today", "Add a medicine to see your daily plan here.");
        } else {
            infoCard(page, "Today's outcomes are recorded", "There are no more scheduled doses to record today.");
        }
        addReminderPermissionNotice(page);
        card(page, () -> {
            addText(thisPage(), "YOUR DOSE RECORDS", 14, DEEP, true, 0, 12);
            addText(thisPage(), "Last 7 days", 14, MUTED, false, 0, 14);
            metricPair(thisPage(), snapshot.weekSummary);
            countRow(thisPage(), "Taken", snapshot.weekSummary.getTaken(), SAGE);
            countRow(thisPage(), "Did not take", snapshot.weekSummary.getMarkedNotTaken(), 0xfffbf1dc);
            countRow(thisPage(), "Not recorded", snapshot.weekSummary.getUnconfirmed(), LILAC);
            addText(thisPage(), "Based on what you record, not verified ingestion. Not recorded does not mean not taken.", 14, MUTED, false, 0, 2);
        });
        addLowStockNotices(page);
        boolean nextIsToday = nextDose != null && nextDose.scheduledLocalDateEpochDay == today.toEpochDay();
        int remainingToday = snapshot.todayOccurrences.size() - (nextIsToday ? 1 : 0);
        if (remainingToday > 0) {
            sectionHeading(page, "TODAY'S SCHEDULE", remainingToday + " more");
            LinearLayout list = whiteCard(page);
            for (DoseOccurrenceEntity occurrence : snapshot.todayOccurrences) {
                if (nextIsToday && occurrence.occurrenceId.equals(nextDose.occurrenceId)) continue;
                addDoseSummary(list, occurrence);
            }
        }
        if (!simpleView) {
            infoCard(page, "Your records, at your pace", "Every outcome helps build a clearer picture of your routine. You can record a dose later.");
        }
    }

    private void scheduleNextDueRefresh(@Nullable DoseOccurrenceEntity nextDose) {
        dueRefreshHandler.removeCallbacksAndMessages(null);
        if (nextDose == null || !"UNCONFIRMED".equals(nextDose.status)) return;
        long now = System.currentTimeMillis();
        long delayMs = nextDose.scheduledAtEpochMs - now;
        if (delayMs > 0L && delayMs <= 24L * 60L * 60L * 1000L) {
            dueRefreshHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && "home".equals(screen)) render();
            }, delayMs + 250L);
        }
    }

    private DoseOccurrenceEntity nextDoseForHome() {
        long now = System.currentTimeMillis();
        DoseOccurrenceEntity latestDueToday = null;
        for (DoseOccurrenceEntity occurrence : snapshot.todayOccurrences) {
            if ("UNCONFIRMED".equals(occurrence.status) && occurrence.scheduledAtEpochMs <= now) {
                latestDueToday = occurrence;
            }
        }
        if (latestDueToday != null) return latestDueToday;
        for (DoseOccurrenceEntity occurrence : snapshot.todayOccurrences) {
            if ("UNCONFIRMED".equals(occurrence.status)) return occurrence;
        }
        DoseOccurrenceEntity next = snapshot.nextScheduledOccurrence;
        return next != null && "UNCONFIRMED".equals(next.status) ? next : null;
    }

    private void addReminderPermissionNotice(LinearLayout page) {
        LocalDate today = LocalDate.now();
        boolean hasEnabledReminderSchedule = false;
        for (MedicationEntity medication : snapshot.medications) {
            if (!medication.remindersEnabled || medication.archived || medication.paused
                    || (medication.endDateEpochDay != null && medication.endDateEpochDay < today.toEpochDay())) continue;
            List<MedicationScheduleEntity> schedules = snapshot.schedules.get(medication.medicationId);
            if (schedules == null) continue;
            for (MedicationScheduleEntity schedule : schedules) {
                if (schedule.active && (schedule.effectiveThroughEpochDay == null
                        || schedule.effectiveThroughEpochDay >= today.toEpochDay())) {
                    hasEnabledReminderSchedule = true;
                    break;
                }
            }
            if (hasEnabledReminderSchedule) break;
        }
        if (!hasEnabledReminderSchedule) return;

        AlarmManager alarmManager = (AlarmManager) getSystemService(ALARM_SERVICE);
        boolean exact = Build.VERSION.SDK_INT < 31 || (alarmManager != null && alarmManager.canScheduleExactAlarms());
        android.app.NotificationManager notificationManager =
                (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean notifications = notificationManager != null && notificationManager.areNotificationsEnabled();
        if (exact && notifications) return;

        infoCard(page, "Reminders need attention", ReminderStatusMessage.forPermissions(exact, notifications));
        if (!notifications) actionButton(page, "Turn on notifications", false, this::promptOrOpenNotifications);
        if (!exact) actionButton(page, "Allow accurate reminder timing", false, this::requestExactAlarmAccess);
    }

    private void promptOrOpenNotifications() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && shouldShowRequestPermissionRationale(android.Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST_NOTIFICATIONS);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !getPreferences(MODE_PRIVATE).getBoolean("asked_post_notifications", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_post_notifications", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST_NOTIFICATIONS);
            return;
        }
        openNotificationSettings();
    }

    private void openNotificationSettings() {
        Intent appSettings = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
        try {
            startActivity(appSettings);
        } catch (RuntimeException unavailable) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException alsoUnavailable) {
                Toast.makeText(this, "Open MEDORA in Android Settings to allow notifications.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private LinearLayout activePage;
    private LinearLayout thisPage() { return activePage; }

    private void card(LinearLayout parent, Runnable body) {
        activePage = whiteCard(parent);
        body.run();
        activePage = null;
    }

    private void showMedicines() {
        LinearLayout page = beginScreen("YOUR ROUTINE", "Medicines", "Manage the medicines in your prescribed schedule.");
        LinearLayout searchRow = horizontal();
        EditText search = field("Search medicines", InputType.TYPE_CLASS_TEXT, null);
        searchRow.addView(search, new LinearLayout.LayoutParams(0, dp(52), 1));
        Button addNew = baseButton("+ Add new", true);
        addNew.setOnClickListener(v -> openForm(null));
        LinearLayout.LayoutParams addNewParams = new LinearLayout.LayoutParams(-2, dp(52));
        addNewParams.leftMargin = dp(8);
        searchRow.addView(addNew, addNewParams);
        add(page, searchRow, 0, dp(12));
        if (!simpleView) {
            LinearLayout filters = horizontal();
            chip(filters, "ALL · " + snapshot.medications.size(), DEEP);
            chip(filters, "ACTIVE · " + snapshot.activeCount, TEAL);
            chip(filters, "PAUSED · " + snapshot.pausedCount, MUTED);
            add(page, filters, 0, dp(12));
        }
        LinearLayout resultList = vertical();
        add(page, resultList, 0, 0);
        Runnable populate = () -> {
            resultList.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.getDefault());
            int shown = 0;
            for (MedicationEntity med : snapshot.medications) {
                if (med.archived || (!query.isEmpty() && !med.name.toLowerCase(Locale.getDefault()).contains(query))) continue;
                shown++; medicationCard(resultList, med);
            }
            if (shown == 0) infoCard(resultList, query.isEmpty() ? "No medicines yet" : "No matching medicines",
                    query.isEmpty() ? "Add the details from your prescription to build your routine." : "Try another medicine name.");
        };
        populate.run();
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { populate.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        if (!simpleView) actionButton(page, "+ Add a medication", true, () -> openForm(null));
        actionButton(page, "Archived medicines", false, () -> { screen = "archived"; render(); });
        actionButton(page, "Review stock", false, () -> { screen = "stock"; render(); });
    }

    private void showStockReview() {
        LinearLayout page = beginScreen("YOUR ROUTINE", "Stock review", "Optional estimates use only the units you enter and doses you report as Taken.");
        actionButton(page, "‹  Back to profile", false, () -> { screen = "profile"; render(); });
        boolean any = false;
        for (MedicationEntity med : snapshot.medications) {
            if (med.archived) continue;
            any = true;
            LinearLayout card = whiteCard(page);
            add(card, text(med.name, 19, DEEP, true), 0, dp(7));
            Integer remaining = currentStock(med);
            if (remaining == null) {
                add(card, text("No stock estimate entered", 16, MUTED, false), 0, dp(7));
            } else {
                add(card, text(snapshot.stockRemaining.containsKey(med.medicationId)
                                ? "Estimated remainder: " + remaining + " " + stockUnit(med)
                                : "Your entered stock count: " + remaining + " " + stockUnit(med),
                        16, isLowStock(med) ? ALERT : INK, isLowStock(med)), 0, dp(7));
                if (snapshot.stockRemaining.containsKey(med.medicationId) && remaining < 0)
                    add(card, text("Reported Taken doses exceed the entered starting count. Check the amount you have on hand.", 15, ALERT, true), 0, dp(5));
                if (med.lowStockThreshold != null) add(card, text("Low-stock notice level: " + med.lowStockThreshold + " " + stockUnit(med), 14, MUTED, false), 0, dp(5));
                if (isLowStock(med)) add(card, text("At or below your notice level", 14, ALERT, true), 0, dp(5));
            }
            actionButton(card, "Update stock estimate", false, () -> promptStockUpdate(med));
        }
        if (!any) infoCard(page, "No medicines yet", "Add a medicine before recording a stock estimate.");
        infoCard(page, "About stock estimates", "When units per scheduled dose are entered, MEDORA subtracts only doses you reported as Taken since you last checked stock. Not recorded and Did not take never reduce the estimate. This is not a verified count; check your supply directly. MEDORA does not place orders or advise when to change treatment.");
    }

    private void promptStockUpdate(MedicationEntity medication) {
        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(8), dp(18), 0);
        add(content, text("Units currently on hand · " + stockUnit(medication), 16, INK, true), 0, dp(8));
        EditText quantity = field("Enter a whole number", InputType.TYPE_CLASS_NUMBER,
                currentStock(medication) == null ? "" : String.valueOf(Math.max(0, currentStock(medication))));
        quantity.setContentDescription("Units currently on hand, " + stockUnit(medication));
        content.addView(quantity, matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Update stock estimate")
                .setView(content).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String raw = quantity.getText().toString().trim();
            Integer parsed = parseOptional(raw);
            if (raw.isEmpty() || parsed == null) {
                quantity.setError("Enter a whole number, including 0 if none remain");
                return;
            }
            medication.stockCount = parsed;
            long now = System.currentTimeMillis();
            medication.stockBaselineAtEpochMs = now;
            medication.updatedAtEpochMs = now;
            dialog.dismiss();
            io.execute(() -> {
                dao.updateMedication(medication);
                runOnUiThread(() -> refreshData());
            });
        }));
        dialog.show();
    }

    private void medicationCard(LinearLayout page, MedicationEntity med) {
        LinearLayout card = whiteCard(page);
        LinearLayout top = horizontal();
        TextView rx = text("Rx", 16, TEAL, true); rx.setGravity(Gravity.CENTER); rx.setBackground(round(SAGE, 16));
        rx.setMinWidth(dp(48)); rx.setMinHeight(dp(48));
        top.addView(rx);
        LinearLayout title = vertical();
        title.addView(text(med.name, 18, INK, true));
        title.addView(text(value(med.dosage) + " · " + value(med.dosageForm), 14, MUTED, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1); tp.leftMargin = dp(10); top.addView(title, tp);
        chip(top, med.paused ? "PAUSED" : "ACTIVE", med.paused ? MUTED : SUCCESS);
        add(card, top, 0, dp(10));
        List<MedicationScheduleEntity> schedules = snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList());
        String times = schedules.isEmpty() ? "Schedule not set" : "Daily · " + joinTimes(schedules);
        add(card, text(times, 14, MUTED, false), 0, dp(9));
        if (currentStock(med) != null) {
            String stockLabel = (snapshot.stockRemaining.containsKey(med.medicationId) ? "Estimated remainder     " : "Stock count     ")
                    + currentStock(med) + " " + stockUnit(med);
            add(card, text(stockLabel, 14, isLowStock(med) ? ALERT : MUTED, isLowStock(med)), 0, dp(7));
        }
        LinearLayout actions = horizontal();
        textAction(actions, "View history", () -> { selectedMedicationId = med.medicationId; screen = "history"; render(); });
        textAction(actions, "View details  ›", () -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "medicines"; screen = "details"; render(); });
        textAction(actions, "Edit schedule", () -> openForm(med.medicationId));
        add(card, actions, 0, dp(5));
        card.setOnClickListener(v -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "medicines"; screen = "details"; render(); });
        card.setContentDescription(med.name + ", " + value(med.dosage) + ", " + (med.paused ? "paused" : "active"));
        card.setFocusable(true);
    }

    private void showInsights() {
        LinearLayout page = beginScreen("YOUR PROGRESS", "Small steps, steady care", "A clear view of your self-reported dose outcomes.");
        chip(page, "LAST 7 DAYS", TEAL);
        LinearLayout metrics = whiteCard(page);
        add(metrics, text("YOUR DOSE RECORDS", 14, DEEP, true), 0, dp(12));
        add(metrics, text("Last 7 days", 14, MUTED, false), 0, dp(12));
        metricPair(metrics, snapshot.weekSummary);
        countRow(metrics, "Taken", snapshot.weekSummary.getTaken(), SAGE);
        countRow(metrics, "Did not take", snapshot.weekSummary.getMarkedNotTaken(), 0xfffbf1dc);
        countRow(metrics, "Not recorded", snapshot.weekSummary.getUnconfirmed(), LILAC);
        add(metrics, text("Based on what you record, not verified ingestion. Not recorded does not mean not taken.", 14, MUTED, false), 0, dp(4));
        if (!simpleView) {
            sectionHeading(page, "WEEKLY BREAKDOWN", null);
            weeklyTable(page);
            infoCard(page, "Understanding your records", "Reported-taking rate uses recorded outcomes only. Recording coverage shows how many scheduled doses have a recorded outcome. Unconfirmed doses remain unknown.");
            addComparablePeriodSummary(page, "previous 7-day period", snapshot.weekSummary, snapshot.previousWeekSummary, 7);
        }
        LocalDate monthStart = LocalDate.now().minusDays(29);
        AdherenceSummary month = snapshot.monthSummary;
        if (!simpleView) {
            sectionHeading(page, "LAST 30 DAYS", null);
            LinearLayout monthCard = whiteCard(page);
            add(monthCard, text(monthStart.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) + " – " + LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())), 14, MUTED, false), 0, dp(10));
            metricPair(monthCard, month);
            countRow(monthCard, "Taken", month.getTaken(), SAGE);
            countRow(monthCard, "Did not take", month.getMarkedNotTaken(), 0xfffbf1dc);
            countRow(monthCard, "Not recorded", month.getUnconfirmed(), LILAC);
            add(monthCard, text("No performance comparison is shown when periods are not comparable.", 14, MUTED, false), 0, dp(2));
            addComparablePeriodSummary(page, "previous 30-day period", month, snapshot.previousMonthSummary, 30);
        }
    }

    private void addComparablePeriodSummary(LinearLayout page, String periodName,
            AdherenceSummary current, AdherenceSummary previous, int days) {
        if (!SummaryComparison.areComparable(current, days, previous, days)) return;
        double currentRate = current.reportedTakingRatePercent().getAsDouble();
        double previousRate = previous.reportedTakingRatePercent().getAsDouble();
        double currentCoverage = current.recordingCoveragePercent().getAsDouble();
        double previousCoverage = previous.recordingCoveragePercent().getAsDouble();
        String message = "Reported-taking rate among recorded outcomes: "
                + String.format(Locale.getDefault(), "%.1f%%", currentRate) + " this period and "
                + String.format(Locale.getDefault(), "%.1f%%", previousRate) + " in the " + periodName
                + " (" + String.format(Locale.getDefault(), "%+.1f", currentRate - previousRate) + " percentage points). "
                + "Recording coverage: " + String.format(Locale.getDefault(), "%.1f%%", currentCoverage)
                + " this period and " + String.format(Locale.getDefault(), "%.1f%%", previousCoverage)
                + " previously (" + String.format(Locale.getDefault(), "%+.1f", currentCoverage - previousCoverage)
                + " percentage points).";
        infoCard(page, "Comparable period summary", message);
    }

    private boolean isLowStock(MedicationEntity med) {
        Integer current = currentStock(med);
        return current != null && med.lowStockThreshold != null && current <= med.lowStockThreshold;
    }

    private Integer currentStock(MedicationEntity med) {
        return snapshot.stockRemaining.containsKey(med.medicationId)
                ? snapshot.stockRemaining.get(med.medicationId) : med.stockCount;
    }

    private String stockUnit(MedicationEntity med) {
        return med.stockUnitLabel == null || med.stockUnitLabel.trim().isEmpty()
                ? stockUnit(med.dosageForm) : med.stockUnitLabel;
    }

    private void addLowStockNotices(LinearLayout page) {
        int count = 0;
        for (MedicationEntity med : snapshot.medications) if (!med.archived && isLowStock(med)) count++;
        if (count == 0) return;
        LinearLayout notice = whiteCard(page);
        add(notice, text(count == 1 ? "Stock notice" : "Stock notices", 18, ALERT, true), 0, dp(6));
        add(notice, text("Your entered stock estimate is at or below its notice level. Update the count when you check your supply.", 14, MUTED, false), 0, dp(8));
        for (MedicationEntity med : snapshot.medications) {
            if (!med.archived && isLowStock(med)) {
                actionButton(notice, med.name + " · " + currentStock(med) + " " + stockUnit(med), false, () -> {
                    selectedMedicationId = med.medicationId;
                    detailsReturnScreen = "home";
                    screen = "details";
                    render();
                });
            }
        }
    }

    private void weeklyTable(LinearLayout page) {
        LinearLayout table = whiteCard(page);
        LinearLayout header = horizontal();
        header.addView(text("Day", 14, INK, true), new LinearLayout.LayoutParams(0, -2, 1.2f));
        header.addView(text("Taken", 14, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(text("Did not take", 14, INK, true), new LinearLayout.LayoutParams(0, -2, 1.2f));
        header.addView(text("Not recorded", 14, INK, true), new LinearLayout.LayoutParams(0, -2, 1.25f));
        add(table, header, 0, dp(9));
        for (DaySummary day : snapshot.days) {
            LinearLayout row = horizontal();
            row.setPadding(dp(5), dp(9), dp(5), dp(9));
            if (day.day.getDayOfWeek().getValue() % 2 == 1) row.setBackground(round(0xffeef5ef, 10));
            row.addView(text(day.day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())), 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1.2f));
            row.addView(text(String.valueOf(day.summary.getTaken()), 14, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(text(String.valueOf(day.summary.getMarkedNotTaken()), 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1.2f));
            row.addView(text(String.valueOf(day.summary.getUnconfirmed()), 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1.25f));
            add(table, row, 0, dp(3));
        }
        add(table, text("Daily rows include only eligible scheduled doses whose scheduled time has passed.", 13, MUTED, false), 0, dp(10));
    }

    private void showProfile() {
        LinearLayout page = beginScreen("YOUR ACCOUNT", "Profile", "Manage your MEDORA account and on-device preferences.");
        actionButton(page, "Help and support", false, () -> { screen = "help"; render(); });
        FirebaseUser accountUser = authRepository().currentUser();
        if (accountUser == null) {
            redirectToAuth(null);
            return;
        }
        actionButton(page, "Firebase account · " + (accountUser.isEmailVerified() ? "verified" : "verify email"), false,
                () -> { screen = "account"; accountNotice = null; render(); });
        actionButton(page, "Sign out", false,
                () -> performSignOut("You have signed out. Sign in again to access your MEDORA routine."));
        sectionHeading(page, "Text size", null);
        actionButton(page, (textScale < 1.15f ? "✓  " : "") + "Standard text", textScale < 1.15f,
                () -> setTextScale(1.0f));
        actionButton(page, (textScale >= 1.15f ? "✓  " : "") + "Larger text", textScale >= 1.15f,
                () -> setTextScale(1.25f));
        LinearLayout simpleCard = whiteCard(page);
        add(simpleCard, text("Simple View", 19, DEEP, true), 0, dp(7));
        add(simpleCard, text("Show fewer sections on Home, Medicines, and Insights.", 14, MUTED, false), 0, dp(7));
        LinearLayout simpleRow = horizontal();
        simpleRow.addView(text("Use Simple View", 16, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        Switch simpleSwitch = new Switch(this);
        simpleSwitch.setChecked(simpleView);
        simpleSwitch.setText(simpleView ? "On" : "Off");
        simpleSwitch.setContentDescription("Simple View");
        simpleSwitch.setMinHeight(dp(48));
        simpleRow.addView(simpleSwitch, new LinearLayout.LayoutParams(-2, dp(52)));
        simpleCard.addView(simpleRow, matchWrap());
        simpleSwitch.setOnCheckedChangeListener((button, checked) -> {
            simpleView = checked;
            button.setText(checked ? "On" : "Off");
            getPreferences(MODE_PRIVATE).edit().putBoolean("simple_view", checked).apply();
            render();
        });
        actionButton(page, "Review stock", false, () -> { screen = "stock"; render(); });
        infoCard(page, "Caregiver sharing", "Sharing is not enabled. MEDORA will require verified accounts and secure server permissions before any information can be shared. The planned shared view is a weekly summary only.");
        actionButton(page, "Preview weekly summary", false, () -> { screen = "caregiver-preview"; render(); });
        AlarmManager alarmManager = (AlarmManager) getSystemService(ALARM_SERVICE);
        boolean exact = Build.VERSION.SDK_INT < 31 || (alarmManager != null && alarmManager.canScheduleExactAlarms());
        android.app.NotificationManager notificationManager = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean notifications = notificationManager == null || notificationManager.areNotificationsEnabled();
        infoCard(page, "Reminders", ReminderStatusMessage.forPermissions(exact, notifications));
        infoCard(page, "Your privacy", "Your dose records stay on this device unless you link a verified Firebase account. Caregiver sharing is separate and is not enabled.");
        actionButton(page, "Archived medicines", false, () -> { screen = "archived"; render(); });
    }

    private FirebaseAuthRepository authRepository() {
        if (firebaseAuthRepository == null) firebaseAuthRepository = new FirebaseAuthRepository(getApplicationContext());
        return firebaseAuthRepository;
    }

    private FirestoreSyncRepository firestoreSyncRepository() {
        if (firestoreSyncRepository == null) firestoreSyncRepository = new FirestoreSyncRepository(getApplicationContext());
        return firestoreSyncRepository;
    }

    private void showAccount() {
        LinearLayout page = beginScreen("YOUR ACCOUNT", "Firebase account", "Manage email verification and private cloud backup.");
        actionButton(page, "‹  Back to profile", false, () -> { screen = "profile"; render(); });
        FirebaseAuthRepository auth = authRepository();
        if (!auth.isConfigured()) {
            infoCard(page, "Firebase is not connected", "MEDORA could not load Firebase configuration for this Android app. Check that google-services.json matches com.medora.app and is in the app module.");
            return;
        }
        FirebaseUser user = auth.currentUser();
        if (user == null) {
            redirectToAuth(null);
            return;
        }
        if (accountNotice != null) infoCard(page, "Account update", accountNotice);
        add(page, text("Signed in as " + value(user.getEmail()), 18, INK, true), 0, dp(8));
        if (user.isEmailVerified()) {
            FirestoreSyncRepository sync = firestoreSyncRepository();
            if (!sync.isConfigured()) {
                infoCard(page, "Firestore unavailable", "Firebase Authentication is configured, but Firestore could not initialize. Check google-services.json and Firestore setup for the MEDORA Firebase project.");
            } else if (sync.linkedUid() == null) {
                infoCard(page, "Cloud backup is optional", "Your medicines, schedules and dose reports are still stored locally. You can choose to link this device to this verified account and back them up privately.");
                actionButton(page, "Link device and back up data", true, this::confirmFirstCloudLink);
            } else if (sync.linkedUid().equals(user.getUid())) {
                infoCard(page, "Private cloud sync is on", "This device is linked to your verified account. Your local copy remains available. No caregiver can access it through this sync.");
                actionButton(page, cloudSyncInProgress ? "Syncing your MEDORA data…" : "Sync now", true,
                        () -> startCloudSync(user, false));
            } else {
                infoCard(page, "Different account on this device", "To protect privacy, this device’s existing MEDORA data is linked to another account. Sign in to that account to sync it.");
            }
        } else {
            infoCard(page, "Verify your email", "Open the verification link sent to " + value(user.getEmail()) + ". Email verification is required before cloud features can be enabled.");
            actionButton(page, "Resend verification email", true, () -> auth.resendVerification((ok, message) -> {
                runOnUiThread(() -> { accountNotice = message; render(); });
            }));
            actionButton(page, "I verified my email · Check status", false, () -> auth.refreshVerification((ok, message) -> {
                runOnUiThread(() -> { accountNotice = message; render(); });
            }));
        }
        actionButton(page, "Sign out", false,
                () -> performSignOut("You have signed out. Sign in again to access your MEDORA routine."));
    }

    private void confirmFirstCloudLink() {
        new AlertDialog.Builder(this).setTitle("Back up this device’s MEDORA data?")
                .setMessage("This will link the medicines, schedules and dose reports already on this device to your verified Firebase account. Your local copy stays here. The data is private to this account; caregiver sharing is not enabled.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Link and sync", (dialog, which) -> startCloudSync(authRepository().currentUser(), true))
                .show();
    }

    private void startCloudSync(@Nullable FirebaseUser user, boolean allowFirstLink) {
        if (cloudSyncInProgress) return;
        cloudSyncInProgress = true;
        accountNotice = "Syncing your MEDORA data. Your on-device copy remains available.";
        if ("account".equals(screen)) render();
        FirestoreSyncRepository repository = firestoreSyncRepository();
        io.execute(() -> {
            FirestoreSyncRepository.Result result = repository.sync(user, dao, allowFirstLink);
            runOnUiThread(() -> {
                cloudSyncInProgress = false;
                accountNotice = result.message;
                refreshData(false);
            });
        });
    }

    private void syncCloudIfLinked() {
        if (cloudSyncInProgress) return;
        FirebaseUser user = authRepository().currentUser();
        if (user == null || !user.isEmailVerified()) return;
        FirestoreSyncRepository repository = firestoreSyncRepository();
        if (!repository.isConfigured() || !user.getUid().equals(repository.linkedUid())) return;
        cloudSyncInProgress = true;
        io.execute(() -> {
            FirestoreSyncRepository.Result result = repository.sync(user, dao, false);
            runOnUiThread(() -> {
                cloudSyncInProgress = false;
                accountNotice = result.message;
                if (result.state == FirestoreSyncRepository.State.SYNCED) refreshData(false);
                else if ("account".equals(screen)) render();
            });
        });
    }

    private void showHelp() {
        LinearLayout page = beginScreen("HELP AND SUPPORT", "Help", "Simple guidance for using MEDORA.");
        actionButton(page, "Back to Profile", false, () -> { screen = "profile"; render(); });

        LinearLayout recording = whiteCard(page);
        add(recording, text("Record a dose", 20, DEEP, true), 0, dp(8));
        add(recording, text("On Home, choose a scheduled dose and tap Record outcome. Select I took it or I did not take it only to record what happened. Keep not recorded leaves the outcome unknown.",
                18, INK, false), 0, dp(4));

        LinearLayout schedule = whiteCard(page);
        add(schedule, text("Manage your medicine schedule", 20, DEEP, true), 0, dp(8));
        add(schedule, text("Open Medicines to review or edit the details you entered from your prescription. MEDORA does not recommend or change a dose.",
                18, INK, false), 0, dp(4));

        LinearLayout family = whiteCard(page);
        add(family, text("Ask a family member", 20, DEEP, true), 0, dp(8));
        add(family, text("You can ask someone you trust to sit with you while you learn the app. This message contains no medicine names, schedule, or dose history.",
                18, INK, false), 0, dp(8));
        actionButton(family, "Ask a family member to help", true, this::shareHelpRequest);

        LinearLayout medical = whiteCard(page);
        add(medical, text("Questions about your medicine", 20, DEEP, true), 0, dp(8));
        add(medical, text("For questions about taking, changing, or missing a medicine, contact your clinician or pharmacist and follow the instructions they gave you.",
                18, INK, false), 0, dp(4));
    }

    private void shareHelpRequest() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "Help using MEDORA");
        send.putExtra(Intent.EXTRA_TEXT,
                "Could you sit with me while I learn to use MEDORA? This request does not include my medicine names, schedule, or dose history.");
        try {
            startActivity(Intent.createChooser(send, "Ask a family member"));
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "A sharing app is not available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    private void showCaregiverPreview() {
        LinearLayout page = beginScreen("SHARING PREVIEW", "Weekly summary", "Review what a caregiver could see after you choose to share.");
        actionButton(page, "‹  Back to profile", false, () -> { screen = "profile"; render(); });
        LinearLayout summary = whiteCard(page);
        LocalDate from = LocalDate.now().minusDays(6);
        add(summary, text(from.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) + " – "
                + LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())), 14, MUTED, false), 0, dp(8));
        metricPair(summary, snapshot.weekSummary);
        countRow(summary, "Taken", snapshot.weekSummary.getTaken(), SAGE);
        countRow(summary, "Did not take", snapshot.weekSummary.getMarkedNotTaken(), 0xfffbf1dc);
        countRow(summary, "Not recorded", snapshot.weekSummary.getUnconfirmed(), LILAC);
        infoCard(page, "What this means", "These are dose outcomes you reported. They do not verify that medicine was taken. Not recorded remains unknown.");
        infoCard(page, "Privacy", "This preview stays on this device until you choose to share it. It contains weekly totals only, without medicine names or scheduled times.");
        actionButton(page, "Share weekly summary", true, this::shareWeeklySummary);
    }

    private void shareWeeklySummary() {
        AdherenceSummary summary = snapshot.weekSummary;
        if (summary == null || !summary.hasScheduledDoses()) {
            new AlertDialog.Builder(this).setTitle("No scheduled doses due")
                    .setMessage("There is no weekly summary to share yet.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String rate = summary.reportedTakingRatePercent().isPresent()
                ? String.format(Locale.getDefault(), "%.1f%%", summary.reportedTakingRatePercent().getAsDouble())
                : "No outcomes recorded yet";
        String coverage = summary.recordingCoveragePercent().isPresent()
                ? String.format(Locale.getDefault(), "%.1f%%", summary.recordingCoveragePercent().getAsDouble())
                : "Not available";
        String report = "MEDORA weekly dose-record summary (" + LocalDate.now().minusDays(6) + " to " + LocalDate.now() + ")\n\n"
                + "Reported-taking rate among recorded outcomes: " + rate + "\n"
                + "Recording coverage: " + coverage + "\n"
                + "Taken: " + summary.getTaken() + "\n"
                + "Did not take: " + summary.getMarkedNotTaken() + "\n"
                + "Not recorded: " + summary.getUnconfirmed() + "\n\n"
                + "Based on user-reported outcomes; not verified medication ingestion. Not recorded does not mean not taken.";
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "MEDORA weekly dose-record summary");
        send.putExtra(Intent.EXTRA_TEXT, report);
        startActivity(Intent.createChooser(send, "Share weekly summary"));
    }

    private void showDetails() {
        MedicationEntity med = findMedication(selectedMedicationId);
        if (med == null) { screen = detailsReturnScreen; render(); return; }
        LinearLayout page = beginScreen(null, "Medicine Details", null);
        String backLabel = "home".equals(detailsReturnScreen) ? "‹  Back to home"
                : "record".equals(detailsReturnScreen) ? "‹  Back to dose"
                : "‹  Back to medicines";
        actionButton(page, backLabel, false, () -> { screen = detailsReturnScreen; render(); });
        LinearLayout overview = whiteCard(page);
        add(overview, text(med.paused ? "PAUSED IN MEDORA" : "ACTIVE MEDICATION", 13, TEAL, true), 0, dp(9));
        add(overview, text(med.name, 24, DEEP, true), 0, dp(8));
        add(overview, text(value(med.dosage) + " · " + value(med.dosageForm), 18, INK, true), 0, dp(8));
        if (currentStock(med) != null) {
            add(overview, text((snapshot.stockRemaining.containsKey(med.medicationId) ? "Estimated remainder: " : "Stock count: ")
                    + currentStock(med) + " " + stockUnit(med), 18, INK, true), 0, dp(8));
            add(overview, text(snapshot.stockRemaining.containsKey(med.medicationId)
                    ? "Estimate subtracts only doses you reported as Taken since you checked the stock. Not recorded remains unknown."
                    : "This is the count you entered. Enter units used per scheduled dose to estimate a remainder.", 14, MUTED, false), 0, dp(6));
            if (isLowStock(med)) add(overview, text("Stock is at or below your low-stock notice level.", 15, ALERT, true), 0, dp(6));
        }
        add(overview, text("Dosage description entered by you. Follow your prescription, not guidance from MEDORA.", 14, MUTED, false), 0, dp(5));
        LinearLayout scheduleCard = whiteCard(page);
        add(scheduleCard, text("Schedule and reminders", 20, DEEP, true), 0, dp(10));
        labelValue(scheduleCard, "Frequency", "Daily");
        List<MedicationScheduleEntity> schedules = snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList());
        labelValue(scheduleCard, "Scheduled times", schedules.isEmpty() ? "No active times" : joinTimes(schedules));
        labelValue(scheduleCard, "Start date", schedules.isEmpty() ? "—" : LocalDate.ofEpochDay(schedules.get(0).effectiveFromEpochDay).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())));
        labelValue(scheduleCard, "End date", med.endDateEpochDay == null ? "No end date" : LocalDate.ofEpochDay(med.endDateEpochDay).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())));
        labelValue(scheduleCard, "Reminders", med.remindersEnabled ? "On at each scheduled time" : "Off");
        if (med.refillReminderAtEpochMs != null) {
            String reminderAt = Instant.ofEpochMilli(med.refillReminderAtEpochMs).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault()));
            labelValue(scheduleCard, "Refill reminder", reminderAt);
        }
        if (med.stockCount != null) {
            actionButton(scheduleCard, med.refillReminderAtEpochMs == null ? "Set refill reminder" : "Change refill reminder", false,
                    () -> chooseRefillReminder(med));
            if (med.refillReminderAtEpochMs != null) actionButton(scheduleCard, "Remove refill reminder", false, () -> clearRefillReminder(med));
        }
        LinearLayout prescription = whiteCard(page);
        add(prescription, text("Prescription photo", 20, DEEP, true), 0, dp(8));
        add(prescription, text(med.prescriptionImageUri == null ? "No image is linked. The selected image stays with its file provider on this device." : "An image is linked for this medicine. It is not sent to a caregiver.", 14, MUTED, false), 0, dp(8));
        if (med.prescriptionImageUri != null) actionButton(prescription, "View prescription image", false, () -> openPrescriptionImage(med));
        actionButton(prescription, med.prescriptionImageUri == null ? "Attach prescription image" : "Replace prescription image", false, this::choosePrescriptionImage);
        if (med.prescriptionImageUri != null) actionButton(prescription, "Remove linked image", false, () -> removePrescriptionImage(med));
        LinearLayout recent = whiteCard(page);
        add(recent, text("Recent dose records", 20, DEEP, true), 0, dp(10));
        add(recent, text("What you recorded, not verified ingestion.", 14, MUTED, false), 0, dp(8));
        List<DoseOccurrenceEntity> medHistory = snapshot.history.getOrDefault(med.medicationId, Collections.emptyList());
        int shown = 0;
        for (DoseOccurrenceEntity row : medHistory) {
            if (shown++ >= 5) break;
            addDoseHistoryCard(recent, row);
        }
        if (medHistory.isEmpty()) add(recent, text("No dose records yet.", 14, MUTED, false), 0, dp(8));
        actionButton(page, "Edit medication", true, () -> {
            if (med.paused) new AlertDialog.Builder(this).setMessage("Resume this medicine before editing its schedule.").setPositiveButton("OK", null).show();
            else openForm(med.medicationId);
        });
        actionButton(page, med.paused ? "Resume medication" : "Pause medication", false, () -> togglePaused(med));
        actionButton(page, "Archive medication", false, () -> confirmArchive(med));
    }

    private void choosePrescriptionImage() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(intent, REQUEST_PRESCRIPTION_IMAGE); }
        catch (RuntimeException unavailable) { Toast.makeText(this, "An image picker is not available on this device.", Toast.LENGTH_LONG).show(); }
    }

    private void openPrescriptionImage(MedicationEntity med) {
        if (med.prescriptionImageUri == null) return;
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(med.prescriptionImageUri), "image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(view); }
        catch (RuntimeException unavailable) {
            new AlertDialog.Builder(this).setTitle("Image unavailable")
                    .setMessage("The selected file provider no longer makes this image available. You can attach another image.")
                    .setPositiveButton("OK", null).show();
        }
    }

    private void removePrescriptionImage(MedicationEntity med) {
        new AlertDialog.Builder(this).setTitle("Remove linked image?")
                .setMessage("This removes MEDORA’s link to the image. It does not delete the original file.")
                .setNegativeButton("Keep image", null).setPositiveButton("Remove link", (dialog, which) -> io.execute(() -> {
                    Uri uri = Uri.parse(med.prescriptionImageUri);
                    med.prescriptionImageUri = null;
                    med.updatedAtEpochMs = System.currentTimeMillis();
                    dao.updateMedication(med);
                    try { getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (SecurityException ignored) { }
                    runOnUiThread(this::refreshData);
                })).show();
    }

    private void chooseRefillReminder(MedicationEntity med) {
        LocalDate initial = LocalDate.now().plusDays(1);
        new DatePickerDialog(this, (picker, year, month, day) -> {
            LocalDate picked = LocalDate.of(year, month + 1, day);
            long at = picked.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (at <= System.currentTimeMillis()) {
                new AlertDialog.Builder(this).setMessage("Choose a future date. The reminder is set for 9:00 AM local time.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            io.execute(() -> {
                MedicationEntity current = dao.medication(med.medicationId);
                if (current == null) return;
                current.refillReminderAtEpochMs = at;
                current.updatedAtEpochMs = System.currentTimeMillis();
                dao.updateMedication(current);
                com.medora.app.reminder.RefillReminderScheduler.schedule(this, current.medicationId, at);
                runOnUiThread(() -> {
                    refreshData();
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        new AlertDialog.Builder(this).setTitle("Allow refill reminders?")
                                .setMessage("The reminder is scheduled, but Android needs notification access to show it.")
                                .setPositiveButton("Allow notifications", (d, w) -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_REFILL_NOTIFICATIONS))
                                .setNegativeButton("Keep scheduled", null).show();
                    } else Toast.makeText(this, "Refill reminder scheduled for 9:00 AM.", Toast.LENGTH_LONG).show();
                });
            });
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    private void clearRefillReminder(MedicationEntity med) {
        new AlertDialog.Builder(this).setTitle("Remove refill reminder?").setMessage("The stock estimate will stay unchanged.")
                .setNegativeButton("Keep reminder", null).setPositiveButton("Remove", (dialog, which) -> io.execute(() -> {
                    MedicationEntity current = dao.medication(med.medicationId);
                    if (current == null) return;
                    current.refillReminderAtEpochMs = null;
                    current.updatedAtEpochMs = System.currentTimeMillis();
                    dao.updateMedication(current);
                    com.medora.app.reminder.RefillReminderScheduler.cancel(this, current.medicationId);
                    runOnUiThread(this::refreshData);
                })).show();
    }

    private void showRecordDose() {
        DoseOccurrenceEntity row = findOccurrence(selectedOccurrenceId);
        if (row == null) { screen = "home"; render(); return; }
        MedicationEntity med = findMedication(row.medicationId);
        if (med == null) { screen = "home"; render(); return; }
        LinearLayout page = beginScreen(null, "Record this dose", null);
        actionButton(page, "‹  Back", false, () -> { screen = "home"; render(); });
        LinearLayout dose = whiteCard(page);
        add(dose, text("SCHEDULED OCCURRENCE", 13, TEAL, true), 0, dp(10));
        add(dose, text(med.name, 24, DEEP, true), 0, dp(8));
        add(dose, text(value(med.dosage) + " · 1 " + value(med.dosageForm).toLowerCase(Locale.getDefault()), 18, INK, true), 0, dp(8));
        add(dose, text("Dosage description entered by you", 14, MUTED, false), 0, dp(8));
        LocalDateTimeParts when = localParts(row.scheduledAtEpochMs);
        add(dose, text(when.date.format(DATE) + "\n" + when.time.format(TIME), 16, INK, true), 0, dp(8));
        add(dose, text(statusLabel(row.status), 16, TEAL, true), 0, dp(8));
        sectionHeading(page, "What happened with this dose?", null);
        add(page, text("Choose what happened at the scheduled time. This records your report; it does not verify that medicine was taken.", 15, MUTED, false), 0, dp(12));
        if (DoseStatus.UNCONFIRMED.name().equals(row.status) && row.scheduledAtEpochMs <= System.currentTimeMillis()) {
            actionButton(page, "I took it", true, () -> recordOutcome(row, DoseStatus.TAKEN));
            actionButton(page, "I did not take it", false, () -> recordOutcome(row, DoseStatus.MARKED_NOT_TAKEN));
            actionButton(page, "Keep not recorded", false, () -> { screen = "home"; render(); });
        } else if (DoseStatus.UNCONFIRMED.name().equals(row.status)) {
            infoCard(page, "Scheduled for later", "You can record what happened after the scheduled time. No outcome has been recorded yet.");
            actionButton(page, "View medicine details", false, () -> {
                selectedMedicationId = med.medicationId;
                detailsReturnScreen = "record";
                screen = "details";
                render();
            });
            actionButton(page, "Back to home", true, () -> { screen = "home"; render(); });
        } else {
            infoCard(page, "Outcome recorded", "This is your report, not verified ingestion. You can change the recorded outcome if you made a mistake.");
            actionButton(page, "Change outcome", false, this::showChangeOutcome);
            actionButton(page, "View medicine details", false, () -> {
                selectedMedicationId = med.medicationId;
                detailsReturnScreen = "record";
                screen = "details";
                render();
            });
            actionButton(page, "Done", true, () -> { screen = "home"; render(); });
        }
        infoCard(page, "Not ready to record?", "Not recorded means no outcome has been entered. It does not mean you did not take the dose. You can return to this dose later.");
    }

    private void showHistory() {
        MedicationEntity med = findMedication(selectedMedicationId);
        if (med == null) { screen = "medicines"; render(); return; }
        LinearLayout page = beginScreen(null, "Dose history", med.name);
        actionButton(page, "‹  Back to medicine", false, () -> { screen = "details"; render(); });
        infoCard(page, "Your records", "These are outcomes you reported. Not recorded does not mean the dose was not taken.");
        actionButton(page, "Save history as PDF", false, () -> chooseHistoryPdf(med));
        List<DoseOccurrenceEntity> history = snapshot.history.getOrDefault(med.medicationId, Collections.emptyList());
        if (history.isEmpty()) infoCard(page, "No dose records yet", "Scheduled doses and recorded outcomes will appear here.");
        for (DoseOccurrenceEntity row : history) addDoseHistoryCard(page, row);
    }

    private void chooseHistoryPdf(MedicationEntity med) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        String safeName = med.name.replaceAll("[^A-Za-z0-9._-]", "_");
        intent.putExtra(Intent.EXTRA_TITLE, "MEDORA_" + safeName + "_dose_history.pdf");
        try {
            startActivityForResult(intent, REQUEST_EXPORT_PDF);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "A document picker is not available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    private void showArchived() {
        LinearLayout page = beginScreen(null, "Archived medicines", "Past dose records stay available.");
        actionButton(page, "‹  Back", false, () -> { screen = "medicines"; render(); });
        boolean any = false;
        for (MedicationEntity med : snapshot.medications) if (med.archived) {
            any = true;
            LinearLayout card = whiteCard(page);
            add(card, text(med.name, 19, DEEP, true), 0, dp(8));
            add(card, text("Removed from your active MEDORA schedule. Future reminders are off. Previous dose records are kept.", 14, MUTED, false), 0, dp(12));
            actionButton(card, "Restore medication", true, () -> restore(med));
        }
        if (!any) infoCard(page, "No archived medicines", "Medicines you archive will appear here.");
    }

    private void showForm() {
        boolean editing = editingMedicationId != null;
        LinearLayout page = beginScreen(null, editing ? "Edit Medication" : "Add Medication", "Enter the details from your prescription. Fields marked Required must be completed.");
        actionButton(page, "‹  Back to medicines", false, () -> { screen = editing ? "details" : "medicines"; render(); });
        MedicationEntity existing = editing ? findMedication(editingMedicationId) : null;
        if (existing != null && nameInput == null) loadForm(existing);
        sectionHeading(page, "1. Medication information", null);
        nameInput = formField(page, "Medication name · Required", "Enter medication name", InputType.TYPE_CLASS_TEXT, existing == null ? "" : existing.name);
        dosageInput = formField(page, "Dosage description · Required", "Enter prescribed dosage", InputType.TYPE_CLASS_TEXT, existing == null ? "" : value(existing.dosage));
        add(page, text("Use your words, exactly as prescribed. MEDORA does not suggest or calculate a dose.", 14, MUTED, false), 0, dp(8));
        addLabeledChoice(page, "Dosage form · Required", formDosageForm, "Tablet", "Capsule", "Liquid", "Other");
        sectionHeading(page, "2. Schedule", null);
        addLabeledChoice(page, "Frequency · Required", "Daily", "Daily");
        LinearLayout times = whiteCard(page);
        add(times, text("Scheduled times · Required", 16, INK, true), 0, dp(8));
        formTimesValue = text(formTimes.isEmpty() ? "Tap to select each reminder time" : joinFormTimes(), 15, INK, false);
        formTimesValue.setContentDescription("Scheduled times: " + (formTimes.isEmpty() ? "none selected" : joinFormTimes()));
        formTimesValue.setPadding(dp(12), dp(12), dp(12), dp(12));
        formTimesValue.setBackground(round(WHITE, 12));
        formTimesValue.setOnClickListener(v -> manageTimes());
        formTimesValue.setFocusable(true); formTimesValue.setClickable(true); formTimesValue.setMinimumHeight(dp(48));
        times.addView(formTimesValue, matchWrap());
        add(times, text("Device time now: " + LocalTime.now().format(TIME), 13, MUTED, false), 0, dp(6));
        actionButton(times, "+ Add a scheduled time", false, this::chooseTime);
        formStartValue = dateRow(page, "Start date · Required", formStart, false);
        formEndValue = dateRow(page, "End date · Optional", formEnd, true);
        sectionHeading(page, "3. Reminders and stock", null);
        LinearLayout reminderBox = whiteCard(page);
        LinearLayout reminderRow = horizontal();
        reminderRow.addView(text("Reminders", 17, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        remindersSwitch = new Switch(this); remindersSwitch.setText("On"); remindersSwitch.setTextSize(14 * textScale); remindersSwitch.setMinHeight(dp(48));
        remindersSwitch.setChecked(existing == null || existing.remindersEnabled);
        remindersSwitch.setContentDescription("Medication reminders");
        reminderRow.addView(remindersSwitch, new LinearLayout.LayoutParams(-2, dp(52)));
        reminderBox.addView(reminderRow, matchWrap());
        add(reminderBox, text("A reminder at each scheduled time. You can turn reminders off at any time.", 14, MUTED, false), 0, dp(5));
        stockInput = formField(page, "Stock on hand · Optional", "Number currently available", InputType.TYPE_CLASS_NUMBER, existing == null || existing.stockCount == null ? "" : String.valueOf(existing.stockCount));
        stockUnitInput = formField(page, "Stock unit · Optional", "For example, tablets or mL", InputType.TYPE_CLASS_TEXT,
                existing == null || existing.stockUnitLabel == null ? stockUnit(formDosageForm) : existing.stockUnitLabel);
        stockUnitsInput = formField(page, "Units used per scheduled dose · Optional", "Same unit as stock count", InputType.TYPE_CLASS_NUMBER,
                existing == null || existing.stockUnitsPerDose == null ? "" : String.valueOf(existing.stockUnitsPerDose));
        add(page, text("If each scheduled dose uses the same amount, enter it to estimate stock. MEDORA counts only doses you reported as Taken after the stock count was checked. Leave blank for a manual stock count.", 14, MUTED, false), 0, dp(8));
        thresholdInput = formField(page, "Low-stock notice level · Optional", "Show a notice at this number", InputType.TYPE_CLASS_NUMBER, existing == null || existing.lowStockThreshold == null ? "" : String.valueOf(existing.lowStockThreshold));
        add(page, text("This estimate is not a verified count. Check your supply directly.", 14, MUTED, false), 0, dp(8));
        actionButton(page, editing ? "Save changes" : "Save Medication", true, this::saveMedication);
        actionButton(page, "Cancel", false, () -> { clearForm(); screen = editing ? "details" : "medicines"; render(); });
    }

    private void loadForm(MedicationEntity med) {
        formTimes.clear();
        for (MedicationScheduleEntity row : snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList())) {
            try { formTimes.add(LocalTime.parse(row.localTime)); } catch (RuntimeException ignored) { }
        }
        if (formTimes.isEmpty()) formTimes.add(LocalTime.of(8, 0));
        formDosageForm = value(med.dosageForm);
        formStart = snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList()).isEmpty()
                ? LocalDate.now() : LocalDate.ofEpochDay(snapshot.schedules.get(med.medicationId).get(0).effectiveFromEpochDay);
        formEnd = med.endDateEpochDay == null ? null : LocalDate.ofEpochDay(med.endDateEpochDay);
    }

    private void clearForm() {
        nameInput = null; dosageInput = null; stockInput = null; thresholdInput = null; stockUnitsInput = null; stockUnitInput = null;
        formTimesValue = null; formStartValue = null; formEndValue = null; remindersSwitch = null;
        formTimes.clear(); formStart = LocalDate.now(); formEnd = null; formDosageForm = "Tablet"; editingMedicationId = null;
    }

    private void openForm(String medicationId) {
        formReturnScreen = medicationId == null ? "medicines" : "details";
        clearForm(); editingMedicationId = medicationId;
        if (medicationId != null) loadForm(findMedication(medicationId));
        screen = "form"; render();
    }

    private void chooseTime() {
        LocalTime initial = formTimes.isEmpty() ? LocalTime.now().plusMinutes(1) : formTimes.get(formTimes.size() - 1);
        new TimePickerDialog(this, (picker, hour, minute) -> {
            LocalTime time = LocalTime.of(hour, minute);
            if (!formTimes.contains(time)) formTimes.add(time);
            formTimes.sort(Comparator.naturalOrder());
            updateFormTimes();
        }, initial.getHour(), initial.getMinute(), false).show();
    }

    private void manageTimes() {
        List<String> labels = new ArrayList<>();
        for (LocalTime time : formTimes) labels.add(time.format(TIME) + "  ·  Remove");
        labels.add("+ Add a time");
        String[] options = labels.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Scheduled times").setItems(options, (dialog, which) -> {
            if (which == options.length - 1) chooseTime();
            else { formTimes.remove(which); updateFormTimes(); }
        }).setNegativeButton("Done", null).show();
    }

    private String joinFormTimes() {
        List<String> out = new ArrayList<>();
        for (LocalTime time : formTimes) out.add(time.format(TIME));
        return String.join(", ", out);
    }

    private void updateFormTimes() {
        if (formTimesValue != null) {
            String shown = formTimes.isEmpty() ? "Tap to select each reminder time" : joinFormTimes();
            formTimesValue.setText(shown); formTimesValue.setContentDescription("Scheduled times: " + shown);
        }
    }

    private TextView dateRow(LinearLayout page, String label, LocalDate value, boolean optional) {
        LinearLayout box = whiteCard(page);
        add(box, text(label, 16, INK, true), 0, dp(8));
        TextView valueView = text(value == null ? "No end date" : value.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())), 15, INK, false);
        valueView.setContentDescription(label + ", " + (value == null ? "No end date" : value.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))));
        valueView.setPadding(dp(12), dp(12), dp(12), dp(12)); valueView.setBackground(round(WHITE, 12)); valueView.setMinimumHeight(dp(48));
        valueView.setFocusable(true); valueView.setClickable(true);
        valueView.setOnClickListener(v -> {
            if (optional && formEnd != null) {
                new AlertDialog.Builder(this).setTitle("End date").setItems(new String[]{"Choose a date", "No end date"}, (d, which) -> {
                    if (which == 0) showDatePicker(true); else { formEnd = null; updateDateRows(); }
                }).show();
            } else showDatePicker(optional);
        });
        box.addView(valueView, matchWrap());
        return valueView;
    }

    private void updateDateRows() {
        if (formStartValue != null) {
            String shown = formStart.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()));
            formStartValue.setText(shown); formStartValue.setContentDescription("Start date, " + shown);
        }
        if (formEndValue != null) {
            String shown = formEnd == null ? "No end date" : formEnd.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()));
            formEndValue.setText(shown); formEndValue.setContentDescription("End date, " + shown);
        }
    }

    private void showDatePicker(boolean optional) {
        LocalDate d = optional && formEnd != null ? formEnd : formStart;
        new DatePickerDialog(this, (picker, year, month, day) -> {
            LocalDate picked = LocalDate.of(year, month + 1, day);
            if (optional) formEnd = picked; else formStart = picked;
            updateDateRows();
        }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
    }

    private void addLabeledChoice(LinearLayout page, String label, String defaultValue, String... options) {
        LinearLayout box = whiteCard(page);
        add(box, text(label, 16, INK, true), 0, dp(8));
        Button choice = baseButton(defaultValue + "  ▾", false);
        choice.setContentDescription(label + ", " + defaultValue);
        choice.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(label).setItems(options, (d, which) -> {
            choice.setText(options[which] + "  ▾");
            choice.setContentDescription(label + ", " + options[which]);
            if (label.startsWith("Dosage form")) formDosageForm = options[which];
        }).show());
        box.addView(choice, matchWrap());
    }

    private EditText formField(LinearLayout page, String label, String hint, int type, String value) {
        LinearLayout box = whiteCard(page);
        TextView fieldLabel = text(label, 16, INK, true);
        add(box, fieldLabel, 0, dp(8));
        EditText input = field(hint, type, value);
        input.setId(View.generateViewId());
        fieldLabel.setLabelFor(input.getId());
        input.setContentDescription(label + ". " + hint);
        box.addView(input, matchWrap());

        return input;
    }

    private void saveMedication() {
        String name = nameInput == null ? "" : nameInput.getText().toString().trim();
        String dosage = dosageInput == null ? "" : dosageInput.getText().toString().trim();
        if (name.isEmpty()) { nameInput.setError("Enter the medication name."); nameInput.requestFocus(); return; }
        if (dosage.isEmpty()) { dosageInput.setError("Enter the dosage from your prescription."); dosageInput.requestFocus(); return; }
        String stockRaw = stockInput == null ? "" : stockInput.getText().toString().trim();
        String thresholdRaw = thresholdInput == null ? "" : thresholdInput.getText().toString().trim();
        String unitsRaw = stockUnitsInput == null ? "" : stockUnitsInput.getText().toString().trim();
        String unit = stockUnitInput == null ? "" : stockUnitInput.getText().toString().trim();
        Integer stockValue = parseOptional(stockRaw), thresholdValue = parseOptional(thresholdRaw), unitsValue = parseOptional(unitsRaw);
        if ((!stockRaw.isEmpty() && stockValue == null) || (!thresholdRaw.isEmpty() && thresholdValue == null)
                || (!unitsRaw.isEmpty() && (unitsValue == null || unitsValue < 1))) {
            EditText invalid = !stockRaw.isEmpty() && stockValue == null ? stockInput
                    : !thresholdRaw.isEmpty() && thresholdValue == null ? thresholdInput : stockUnitsInput;
            invalid.setError("Enter a whole number of 0 or more. Units per dose must be at least 1."); invalid.requestFocus(); return;
        }
        if (!unitsRaw.isEmpty() && stockRaw.isEmpty()) {
            stockInput.setError("Enter the current stock count before estimating use."); stockInput.requestFocus(); return;
        }
        if (unit.isEmpty() && stockValue != null) {
            stockUnitInput.setError("Enter the unit used for this stock count."); stockUnitInput.requestFocus(); return;
        }
        if (unit.length() > 24) { stockUnitInput.setError("Use a short unit label (24 characters or fewer)."); stockUnitInput.requestFocus(); return; }
        if (formTimes.isEmpty()) { updateFormTimes(); new AlertDialog.Builder(this).setMessage("Add at least one scheduled time.").setPositiveButton("OK", null).show(); return; }
        if (formEnd != null && formEnd.isBefore(formStart)) { new AlertDialog.Builder(this).setMessage("End date must be on or after the start date.").setPositiveButton("OK", null).show(); return; }
        String form = formDosageForm;
        String id = editingMedicationId == null ? UUID.randomUUID().toString() : editingMedicationId;
        long now = System.currentTimeMillis();
        boolean reminders = remindersSwitch != null && remindersSwitch.isChecked();
        List<LocalTime> times = new ArrayList<>(formTimes);
        LocalDate start = formStart, end = formEnd;
        io.execute(() -> {
            MedicationEntity old = dao.medication(id);
            boolean needsNotificationPermission = Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
            AlarmManager alarmMgr = (AlarmManager) getSystemService(ALARM_SERVICE);
            boolean needsExactAlarmPermission = Build.VERSION.SDK_INT >= 31
                    && alarmMgr != null && !alarmMgr.canScheduleExactAlarms();
            boolean requestReminderPermission = reminders
                    && (old == null || !old.remindersEnabled || needsNotificationPermission || needsExactAlarmPermission);
            String normalizedUnit = stockValue == null ? null : unit;
            boolean stockBasisChanged = old == null || !java.util.Objects.equals(old.stockCount, stockValue)
                    || !java.util.Objects.equals(old.stockUnitsPerDose, unitsValue)
                    || !java.util.Objects.equals(old.stockUnitLabel, normalizedUnit);
            Long stockBaseline = stockValue == null ? null : stockBasisChanged ? now
                    : old.stockBaselineAtEpochMs == null ? now : old.stockBaselineAtEpochMs;
            MedicationEntity med = new MedicationEntity(id, name, dosage, form, false, null,
                    old != null && old.paused, old == null ? null : old.pausedAtEpochMs,
                    reminders, stockValue, thresholdValue, unitsValue, stockBaseline, normalizedUnit,
                    end == null ? null : end.toEpochDay(),
                    old == null ? null : old.prescriptionImageUri,
                    old == null ? null : old.refillReminderAtEpochMs,
                    old == null ? now : old.createdAtEpochMs, now);
            LocalDate today = LocalDate.now();
            LocalTime nowTime = LocalTime.now();
            if (old != null) {
                for (DoseOccurrenceEntity existingOcc : dao.occurrencesForMedication(id)) {
                    if ("UNCONFIRMED".equals(existingOcc.status) && existingOcc.scheduledAtEpochMs >= now) {
                        ReminderScheduler.cancel(getApplicationContext(), existingOcc.occurrenceId);
                    }
                }
            }
            List<MedicationScheduleEntity> replacements = new ArrayList<>();
            for (LocalTime time : times) {
                LocalDate scheduleStart;
                if (old == null || start.isAfter(today)) {
                    scheduleStart = start;
                } else {
                    scheduleStart = time.isAfter(nowTime) ? today : today.plusDays(1);
                }
                String scheduleId = UUID.randomUUID().toString();
                replacements.add(new MedicationScheduleEntity(scheduleId, id, time.toString(), true,
                        scheduleStart.toEpochDay(), end == null ? null : end.toEpochDay()));
            }
            dao.saveMedicationAndSchedules(med, replacements, old == null, today.toEpochDay(), now);
            runOnUiThread(() -> {
                clearForm(); selectedMedicationId = id; detailsReturnScreen = "medicines"; screen = "details";
                refreshData();
                if (requestReminderPermission) requestReminderAccess();
            });
        });
    }

    private void requestReminderAccess() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(this).setTitle("Show reminder notifications?")
                    .setMessage("MEDORA uses notifications to show your scheduled reminders. You can decline; the app will keep your schedule and use delayed alarms when Android allows them.")
                    .setPositiveButton("Continue", (d, w) -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_POST_NOTIFICATIONS))
                    .setNegativeButton("Not now", (d, w) -> requestExactAlarmAccess()).show();
            return;
        }
        requestExactAlarmAccess();
    }

    private void requestExactAlarmAccess() {
        if (Build.VERSION.SDK_INT < 31) return;
        AlarmManager alarms = (AlarmManager) getSystemService(ALARM_SERVICE);
        if (alarms == null || alarms.canScheduleExactAlarms()) return;
        new AlertDialog.Builder(this).setTitle("Allow accurate reminder timing?")
                .setMessage("Android may delay reminders without Alarms & reminders access. MEDORA can still use delayed alarms if you choose not to allow it. This access is requested only because you enabled reminders.")
                .setPositiveButton("Open Alarms & reminders", (d, w) -> {
                    try { startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + getPackageName()))); }
                    catch (RuntimeException unavailable) {
                        new AlertDialog.Builder(this).setMessage("Exact alarm access is unavailable. MEDORA will use delayed reminders.").setPositiveButton("OK", null).show();
                    }
                }).setNegativeButton("Use delayed reminders", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("MEDORA will use alarms that Android may deliver later than scheduled.")
                        .setPositiveButton("OK", null).show()).show();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_REFILL_NOTIFICATIONS) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
                Toast.makeText(this, "Notifications are allowed. Your refill reminder is scheduled.", Toast.LENGTH_LONG).show();
            else new AlertDialog.Builder(this).setTitle("Reminder scheduled, notifications off")
                    .setMessage("Android will not display the refill reminder until MEDORA notifications are enabled in Settings.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        if (requestCode != REQUEST_POST_NOTIFICATIONS) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) requestExactAlarmAccess();
        else new AlertDialog.Builder(this).setTitle("Notifications are off")
                .setMessage("MEDORA keeps your schedule, but Android will not show reminder notifications. You can turn them on in app settings.")
                .setPositiveButton("Continue", (d, w) -> requestExactAlarmAccess())
                .setNegativeButton("Later", null).show();
    }

    private void togglePaused(MedicationEntity med) {
        showDesignDialog(med.paused ? "Resume " + med.name + "?" : "Pause " + med.name + "?",
                med.paused ? "Future MEDORA reminders will resume. This does not change your prescription."
                        : "Future MEDORA reminders and scheduled doses will pause. Past records stay available. This does not change your prescription.",
                med.paused ? "Resume in MEDORA" : "Pause in MEDORA", "Cancel", () -> {
                    long now = System.currentTimeMillis();
                    io.execute(() -> {
                        LocalDate tomorrow = LocalDate.now().plusDays(1);
                        if (!med.paused) dao.pauseMedication(med.medicationId, now, LocalDate.now().toEpochDay());
                        else {
                            LocalDate pausedDay = med.pausedAtEpochMs == null ? LocalDate.now() : Instant.ofEpochMilli(med.pausedAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate();
                            List<MedicationScheduleEntity> rows = dao.schedulesEndingOn(med.medicationId, pausedDay.toEpochDay());
                            List<MedicationScheduleEntity> replacements = createRestoredSchedules(med, rows, tomorrow);
                            dao.resumeMedication(med.medicationId, replacements, now);
                        }
                        selectedMedicationId = med.medicationId; refreshData();
                    });
                }, null);
    }

    private void confirmArchive(MedicationEntity med) {
        showDesignDialog("Archive " + med.name + "?",
                "Remove this medicine from your active MEDORA schedule and turn off future reminders. Your past dose records will be kept. This is not advice to stop treatment.",
                "Archive in MEDORA", "Cancel", () -> io.execute(() -> {
                    long now = System.currentTimeMillis();
                    dao.archiveMedication(med.medicationId, now, LocalDate.now().toEpochDay());
                    runOnUiThread(() -> { screen = "medicines"; refreshData(); });
                }), null);
    }

    private void restore(MedicationEntity med) {
        io.execute(() -> {
            LocalDate archivedDay = med.archivedAtEpochMs == null ? LocalDate.now() : Instant.ofEpochMilli(med.archivedAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate();
            List<MedicationScheduleEntity> rows = dao.schedulesEndingOn(med.medicationId, archivedDay.toEpochDay());
            List<MedicationScheduleEntity> replacements = createRestoredSchedules(med, rows, LocalDate.now().plusDays(1));
            dao.restoreMedication(med.medicationId, replacements, System.currentTimeMillis());
            if (med.refillReminderAtEpochMs != null)
                com.medora.app.reminder.RefillReminderScheduler.schedule(this, med.medicationId,
                        Math.max(System.currentTimeMillis() + 1000L, med.refillReminderAtEpochMs));
            runOnUiThread(() -> { screen = "medicines"; refreshData(); });
        });
    }

    private List<MedicationScheduleEntity> createRestoredSchedules(MedicationEntity med,
            List<MedicationScheduleEntity> ended, LocalDate firstDay) {
        Map<String,MedicationScheduleEntity> latestByTime = new HashMap<>();
        for (MedicationScheduleEntity row : ended) latestByTime.putIfAbsent(row.localTime, row);
        List<MedicationScheduleEntity> result = new ArrayList<>();
        for (String time : latestByTime.keySet()) {
            result.add(new MedicationScheduleEntity(UUID.randomUUID().toString(), med.medicationId, time, true,
                    firstDay.toEpochDay(), med.endDateEpochDay));
        }
        result.sort(Comparator.comparing(s -> s.localTime));
        return result;
    }

    private void recordOutcome(DoseOccurrenceEntity row, DoseStatus status) {
        io.execute(() -> {
            int count = dao.recordOutcomeOnce(row.occurrenceId, status.name(), System.currentTimeMillis());
            if (count == 1) ReminderScheduler.cancel(getApplicationContext(), row.occurrenceId);
            runOnUiThread(() -> {
                if (count == 1) confirmation(status);
                else new AlertDialog.Builder(this).setMessage("This dose already has a recorded outcome.").setPositiveButton("OK", null).show();
                refreshData();
            });
        });
    }

    private void snooze(DoseOccurrenceEntity row) {
        Instant until = Instant.now().plusSeconds(10 * 60L);
        io.execute(() -> {
            dao.setSnooze(row.occurrenceId, until.toEpochMilli());
            MedicationEntity med = dao.medication(row.medicationId);
            DoseOccurrenceEntity updated = dao.occurrence(row.occurrenceId);
            if (med != null && updated != null) ReminderScheduler.schedule(getApplicationContext(), updated, med);
            runOnUiThread(() -> {
                new AlertDialog.Builder(this).setTitle("Reminder snoozed")
                        .setMessage("MEDORA will remind you again in 10 minutes. This does not record a dose outcome.")
                        .setPositiveButton("OK", null).show();
                syncCloudIfLinked();
            });
        });
    }

    private void confirmation(DoseStatus status) {
        String title = status == DoseStatus.TAKEN ? "Recorded: Taken" : "Recorded: Did not take";
        showDesignDialog(title, "This is your report, not verified ingestion. You can return to your schedule now.",
                "Done", "Change outcome", () -> { screen = "home"; render(); }, this::showChangeOutcome);
    }

    private void showChangeOutcome() {
        DoseOccurrenceEntity row = findOccurrence(selectedOccurrenceId);
        if (row == null) { render(); return; }
        showDesignDialog("Change recorded outcome", "Choose the outcome you want MEDORA to record for this scheduled dose.",
                "I took it", "I did not take it", () -> changeOutcome(row, DoseStatus.TAKEN),
                () -> changeOutcome(row, DoseStatus.MARKED_NOT_TAKEN));
    }

    private void changeOutcome(DoseOccurrenceEntity row, DoseStatus updated) {
        io.execute(() -> {
            dao.changeRecordedOutcome(row.occurrenceId, updated.name(), System.currentTimeMillis());
            ReminderScheduler.cancel(getApplicationContext(), row.occurrenceId);
            runOnUiThread(() -> { screen = "home"; refreshData(); });
        });
    }

    private void doseCard(LinearLayout page, DoseOccurrenceEntity row, boolean actions) {
        MedicationEntity med = findMedication(row.medicationId);
        if (med == null) return;
        LinearLayout card = whiteCard(page);
        LinearLayout top = horizontal();
        chip(top, timeAt(row.scheduledAtEpochMs).format(TIME), (row.status.equals("UNCONFIRMED") ? AMBER : SAGE));
        TextView state = text(statusLabel(row.status), 13, row.status.equals("UNCONFIRMED") ? MUTED : SUCCESS, true);
        top.addView(state, new LinearLayout.LayoutParams(0, dp(38), 1)); state.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        add(card, top, 0, dp(10));
        LinearLayout medRow = horizontal();
        TextView rx = text("Rx", 15, TEAL, true); rx.setGravity(Gravity.CENTER); rx.setBackground(round(SAGE, 13)); rx.setMinimumWidth(dp(46)); rx.setMinimumHeight(dp(46));
        medRow.addView(rx);
        LinearLayout description = vertical(); description.addView(text(med.name, 17, INK, true)); description.addView(text(value(med.dosage) + " · " + value(med.dosageForm), 14, MUTED, false));
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(0, -2, 1); descParams.leftMargin = dp(9); medRow.addView(description, descParams);
        medRow.setFocusable(true);
        medRow.setClickable(true);
        medRow.setContentDescription("View medicine details for " + med.name);
        medRow.setOnClickListener(v -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "home"; screen = "details"; render(); });
        add(card, medRow, 0, dp(9));
        if (actions && row.status.equals("UNCONFIRMED")) {
            boolean due = row.scheduledAtEpochMs <= System.currentTimeMillis();
            if (due) {
                String formWord = med.dosageForm == null || med.dosageForm.trim().isEmpty()
                        ? "medicine"
                        : med.dosageForm.trim().toLowerCase(Locale.getDefault());
                LinearLayout dueBanner = vertical();
                dueBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
                dueBanner.setBackground(round(0xfffbf1dc, 12));
                add(dueBanner, text("DUE NOW · Use this " + formWord + " now", 15, DEEP, true), 0, dp(2));
                add(dueBanner, text(med.name + " (" + value(med.dosage) + ") has reached its scheduled time.", 13, INK, false), 0, 0);
                add(card, dueBanner, 0, dp(10));
            }
            actionButton(card, due ? "Record outcome" : "View dose details", true, () -> { selectedOccurrenceId = row.occurrenceId; screen = "record"; render(); });
            if (due && med.remindersEnabled) actionButton(card, "Remind me in 10 minutes", false, () -> snooze(row));
            actionButton(card, "View medicine details", false, () -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "home"; screen = "details"; render(); });
        } else card.setOnClickListener(v -> { selectedOccurrenceId = row.occurrenceId; screen = "record"; render(); });
    }

    private void addDoseSummary(LinearLayout parent, DoseOccurrenceEntity row) {
        MedicationEntity med = findMedication(row.medicationId);
        if (med == null) return;
        LinearLayout item = horizontal();
        item.addView(text(timeAt(row.scheduledAtEpochMs).format(TIME), 14, MUTED, false),
                new LinearLayout.LayoutParams(-2, dp(48)));
        TextView medText = text("  " + med.name + " · " + value(med.dosage), 14, INK, false);
        item.addView(medText, new LinearLayout.LayoutParams(0, dp(48), 1));
        chip(item, statusLabel(row.status), row.status.equals("TAKEN") ? SAGE : row.status.equals("MARKED_NOT_TAKEN") ? 0xfffbf1dc : LILAC);
        item.setFocusable(true); item.setClickable(true); item.setContentDescription(med.name + " at " + timeAt(row.scheduledAtEpochMs).format(TIME) + ", " + statusLabel(row.status));
        item.setOnClickListener(v -> { selectedOccurrenceId = row.occurrenceId; screen = "record"; render(); });
        add(parent, item, 0, dp(5));
    }

    private void addDoseHistoryCard(LinearLayout parent, DoseOccurrenceEntity row) {
        LinearLayout card = vertical(); card.setPadding(dp(13), dp(12), dp(13), dp(12));
        card.setBackground(round(row.status.equals("UNCONFIRMED") ? LILAC : SAGE, 14));
        add(card, text(localParts(row.scheduledAtEpochMs).date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())) + " · " + timeAt(row.scheduledAtEpochMs).format(TIME), 14, MUTED, false), 0, dp(5));
        add(card, text(statusLabel(row.status), 16, DEEP, true), 0, 0);
        if (row.recordedAtEpochMs != null) add(card, text("Recorded " + timeAt(row.recordedAtEpochMs).format(TIME), 13, MUTED, false), 0, dp(3));
        add(parent, card, 0, dp(8));
    }

    private void metricPair(LinearLayout parent, AdherenceSummary summary) {
        LinearLayout metrics = horizontal();
        metrics.setGravity(Gravity.TOP);
        LinearLayout rate = vertical();
        String rateValue = summary.hasRecordedOutcomes() ? String.format(Locale.getDefault(), "%.1f%%", summary.reportedTakingRatePercent().orElse(0)) : "—";
        rate.addView(text(rateValue, 30, DEEP, true));
        rate.addView(text("Reported-taking rate among recorded outcomes", 15, DEEP, true));
        rate.addView(text(summary.hasRecordedOutcomes() ? summary.getTaken() + " of " + summary.getRecordedOutcomes() + " recorded outcomes" : "No outcomes recorded yet", 14, MUTED, false));
        LinearLayout coverage = vertical();
        String coverageValue = summary.hasScheduledDoses() ? String.format(Locale.getDefault(), "%.1f%%", summary.recordingCoveragePercent().orElse(0)) : "—";
        coverage.addView(text(coverageValue, 30, DEEP, true));
        coverage.addView(text("Recording coverage", 15, DEEP, true));
        coverage.addView(text(summary.getRecordedOutcomes() + " of " + summary.getEligibleDue() + " due doses", 14, MUTED, false));
        metrics.addView(rate, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1); cp.leftMargin = dp(8); metrics.addView(coverage, cp);
        add(parent, metrics, 0, dp(11));
    }

    private void countRow(LinearLayout parent, String label, int count, int color) {
        LinearLayout row = horizontal(); row.setPadding(dp(10), dp(8), dp(10), dp(8)); row.setBackground(round(color, 10));
        row.addView(text(label, 15, INK, false), new LinearLayout.LayoutParams(0, dp(32), 1));
        TextView n = text(String.valueOf(count), 16, DEEP, true); n.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL); row.addView(n);
        add(parent, row, 0, dp(5));
    }

    private void infoCard(LinearLayout parent, String title, String message) {
        LinearLayout card = vertical(); card.setPadding(dp(16), dp(15), dp(16), dp(15)); card.setBackground(round(0xffeff6f0, 18));
        add(card, text(title, 17, DEEP, true), 0, dp(6)); add(card, text(message, 14, INK, false), 0, 0);
        add(parent, card, 0, dp(12));
    }

    // Creates and attaches the card; callers add content to it and must not attach it again.
    private LinearLayout whiteCard(LinearLayout parent) {
        LinearLayout card = vertical(); card.setPadding(dp(16), dp(14), dp(16), dp(14)); card.setBackground(round(WHITE, 18)); card.setElevation(dp(1));
        add(parent, card, 0, dp(12)); return card;
    }

    private void sectionHeading(LinearLayout parent, String title, @Nullable String trailing) {
        LinearLayout row = horizontal(); TextView left = text(title, 16, DEEP, true); row.addView(left, new LinearLayout.LayoutParams(0, dp(44), 1));
        if (trailing != null) { TextView right = text(trailing, 13, MUTED, false); right.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL); row.addView(right); }
        add(parent, row, 0, dp(4));
    }

    private void labelValue(LinearLayout parent, String label, String value) {
        add(parent, text(label, 14, MUTED, false), 0, dp(7));
        add(parent, text(value, 16, INK, true), 0, dp(1));
    }

    private void addText(LinearLayout parent, String value, int size, int color, boolean bold, int left, int bottom) {
        add(parent, text(value, size, color, bold), left, dp(bottom));
    }

    private void chip(LinearLayout parent, String value, int color) {
        TextView chip = text(value, 12, color == DEEP || color == TEAL || color == SUCCESS ? WHITE : INK, true);
        chip.setGravity(Gravity.CENTER); chip.setPadding(dp(10), dp(5), dp(10), dp(5)); chip.setMinHeight(dp(32)); chip.setBackground(round(color, 18));
        parent.addView(chip, new LinearLayout.LayoutParams(-2, dp(34)));
    }

    private void actionButton(LinearLayout parent, String label, boolean primary, Runnable action) {
        Button button = baseButton(label, primary); button.setOnClickListener(v -> action.run());
        add(parent, button, 0, dp(8));
    }

    private Button baseButton(String label, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false); button.setText(label); button.setTextSize(15 * textScale); button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? WHITE : DEEP); button.setMinHeight(dp(52)); button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setBackground(round(primary ? DEEP : SAGE, 13));
        button.setStateListAnimator(null); button.setFocusable(true); button.setContentDescription(label);
        return button;
    }

    private void textAction(LinearLayout parent, String label, Runnable action) {
        TextView button = text(label, 13, TEAL, true); button.setGravity(Gravity.CENTER); button.setMinimumHeight(dp(48)); button.setPadding(dp(5), 0, dp(8), 0); button.setFocusable(true); button.setClickable(true); button.setContentDescription(label);
        button.setOnClickListener(v -> action.run()); parent.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void showDesignDialog(String title, String message, String primaryLabel, String secondaryLabel,
                                  Runnable primaryAction, @Nullable Runnable secondaryAction) {
        Dialog dialog = new Dialog(this);
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(DEEP);
        LinearLayout card = vertical();
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(round(WHITE, 18));
        add(card, text(title, 22, DEEP, true), 0, dp(10));
        add(card, text(message, 15, INK, false), 0, dp(14));
        actionButton(card, primaryLabel, true, () -> { dialog.dismiss(); if (primaryAction != null) primaryAction.run(); });
        actionButton(card, secondaryLabel, false, () -> { dialog.dismiss(); if (secondaryAction != null) secondaryAction.run(); });
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        cp.setMargins(dp(18), dp(18), dp(18), dp(18));
        backdrop.addView(card, cp);
        dialog.setContentView(backdrop);
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams attributes = window.getAttributes();
            attributes.dimAmount = 0.42f;
            window.setAttributes(attributes);
            window.setLayout(-1, -1);
        }
    }

    private EditText field(String hint, int inputType, @Nullable String value) {
        EditText input = new EditText(this); input.setTextSize(16 * textScale); input.setTextColor(INK); input.setHintTextColor(MUTED); input.setHint(hint); input.setSingleLine(true); input.setInputType(inputType); input.setPadding(dp(12), dp(9), dp(12), dp(9)); input.setMinHeight(dp(52)); input.setBackground(round(WHITE, 12));
        if (value != null) input.setText(value);
        input.setContentDescription(hint);
        return input;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size * textScale); view.setTextColor(color); view.setTypeface(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL); view.setGravity(Gravity.CENTER_VERTICAL); view.setIncludeFontPadding(true); view.setLineSpacing(dp(2), 1f); view.setFocusable(false); return view;
    }

    private LinearLayout horizontal() { LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.HORIZONTAL); row.setGravity(Gravity.CENTER_VERTICAL); return row; }
    private LinearLayout vertical() { LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL); return col; }
    private void add(LinearLayout parent, View child, int left, int bottom) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.leftMargin = dp(left); p.bottomMargin = dp(bottom); parent.addView(child, p); }
    private LinearLayout.LayoutParams matchWrap() { return new LinearLayout.LayoutParams(-1, -2); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private GradientDrawable round(int color, int radius) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); if (color == WHITE) d.setStroke(dp(1), LINE); return d; }
    private GradientDrawable circle(int color) { GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setShape(GradientDrawable.OVAL); return d; }
    private String value(String value) { return value == null || value.trim().isEmpty() ? "Not specified" : value; }
    private String stockUnit(String form) { return "Liquid".equalsIgnoreCase(form) ? "bottles" : "Capsule".equalsIgnoreCase(form) ? "capsules" : "tablets"; }
    private String statusLabel(String raw) { if ("TAKEN".equals(raw)) return "Taken"; if ("MARKED_NOT_TAKEN".equals(raw)) return "Did not take"; return "Not recorded"; }
    private LocalTime timeAt(long millis) { return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalTime(); }
    private LocalDateTimeParts localParts(long millis) { java.time.ZonedDateTime d = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()); return new LocalDateTimeParts(d.toLocalDate(), d.toLocalTime()); }
    private Integer parseOptional(String value) {
        OptionalInt parsed = NonNegativeQuantityParser.parse(value);
        return parsed.isPresent() ? parsed.getAsInt() : null;
    }
    private String joinTimes(List<MedicationScheduleEntity> rows) { List<String> values = new ArrayList<>(); for (MedicationScheduleEntity row : rows) { try { values.add(LocalTime.parse(row.localTime).format(TIME)); } catch (RuntimeException ignored) { } } return String.join(", ", values); }
    private MedicationEntity findMedication(String id) { if (id == null) return null; for (MedicationEntity m : snapshot.medications) if (m.medicationId.equals(id)) return m; return null; }
    private DoseOccurrenceEntity findOccurrence(String id) {
        if (id == null) return null;
        if (snapshot.nextScheduledOccurrence != null && snapshot.nextScheduledOccurrence.occurrenceId.equals(id)) {
            return snapshot.nextScheduledOccurrence;
        }
        for (DoseOccurrenceEntity d : snapshot.todayOccurrences) if (d.occurrenceId.equals(id)) return d;
        for (DoseOccurrenceEntity d : snapshot.upcomingOccurrences) if (d.occurrenceId.equals(id)) return d;
        for (List<DoseOccurrenceEntity> list : snapshot.history.values()) for (DoseOccurrenceEntity d : list) if (d.occurrenceId.equals(id)) return d;
        return null;
    }

    private static final class LocalDateTimeParts { final LocalDate date; final LocalTime time; LocalDateTimeParts(LocalDate d, LocalTime t) { date=d; time=t; } }
    private static final class DaySummary { final LocalDate day; final AdherenceSummary summary; DaySummary(LocalDate d, AdherenceSummary s) { day=d; summary=s; } }
    private static final class Snapshot {
        List<MedicationEntity> medications = new ArrayList<>();
        List<DoseOccurrenceEntity> todayOccurrences = new ArrayList<>();
        List<DoseOccurrenceEntity> upcomingOccurrences = new ArrayList<>();
        DoseOccurrenceEntity nextScheduledOccurrence;
        List<DaySummary> days = new ArrayList<>();
        Map<String,List<MedicationScheduleEntity>> schedules = new HashMap<>();
        Map<String,List<DoseOccurrenceEntity>> history = new HashMap<>();
        Map<String,Integer> stockRemaining = new HashMap<>();
        AdherenceSummary weekSummary = emptySummary();
        AdherenceSummary previousWeekSummary = emptySummary();
        AdherenceSummary monthSummary = emptySummary();
        AdherenceSummary previousMonthSummary = emptySummary();
        int activeCount, pausedCount;
        static AdherenceSummary emptySummary() { return new AdherenceSummary(0,0,0,0); }
    }
}
