package com.medora.app;

import android.annotation.SuppressLint;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.medora.app.auth.AuthActivity;
import com.medora.app.auth.FirebaseAuthRepository;
import com.medora.app.data.MedoraAppInitializer;
import com.medora.app.data.cloud.CaregiverConnectRepository;
import com.medora.app.data.cloud.FirestoreSyncRepository;
import com.medora.app.domain.AccountStorageKey;
import com.medora.app.domain.AuthLaunchRouter;
import com.medora.app.domain.CaregiverInviteValidator;
import com.medora.app.ui.MedoraLoadingActivity;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.export.DoseHistoryPdfExporter;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedicationScheduleEntity;
import com.medora.app.data.room.MedoraDatabase;
import com.medora.app.data.room.MedoraDatabaseProvider;
import com.medora.app.data.room.RoomCalendarRepository;
import com.medora.app.data.room.RoomDoseOutcomeRepository;
import com.medora.app.data.room.RoomScheduleRepository;
import com.medora.app.data.room.RoomStockRepository;
import com.medora.app.data.room.StockEventEntity;
import com.medora.app.domain.AdherenceCalculator;
import com.medora.app.domain.AdherenceReportBuilder;
import com.medora.app.domain.AdherenceReportInsight;
import com.medora.app.domain.AdherenceSummary;
import com.medora.app.domain.CalendarTimelineItem;
import com.medora.app.domain.DoseStatus;
import com.medora.app.domain.MedicationAdherenceBreakdown;
import com.medora.app.domain.MedicationCalendarBuilder;
import com.medora.app.domain.NonNegativeQuantityParser;
import com.medora.app.domain.RefillPrediction;
import com.medora.app.domain.RefillPredictionCalculator;
import com.medora.app.domain.ReminderStatusMessage;
import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.SummaryComparison;
import com.medora.app.reminder.RefillReminderReceiver;
import com.medora.app.reminder.RefillReminderScheduler;
import com.medora.app.reminder.ReminderReceiver;
import com.medora.app.reminder.ReminderScheduler;
import com.medora.app.reminder.StockAlertEvaluator;
import com.medora.app.ui.MedoraThemeTokens;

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
import java.util.concurrent.RejectedExecutionException;

/** Native, accessible MEDORA shell. Data and calculations stay in Room/core repositories. */
public final class MainActivity extends Activity {
    private static final int REQUEST_POST_NOTIFICATIONS = 504;
    private static final int REQUEST_EXPORT_PDF = 505;
    private static final int REQUEST_PRESCRIPTION_IMAGE = 506;
    private static final int REQUEST_REFILL_NOTIFICATIONS = 507;
    private static final int REQUEST_EXPORT_ADHERENCE_PDF = 508;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault());
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault());

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<LocalTime> formTimes = new ArrayList<>();
    private MedoraThemeTokens ui;
    private String activeUid;
    private MedoraDatabase database;
    private MedicationDao dao;
    private FrameLayout host;
    private LinearLayout navigation;
    private View navDivider;
    private String screen = "home";
    private String formReturnScreen = "medicines";
    private String detailsReturnScreen = "medicines";
    private String stockReturnScreen = "profile";
    private String calendarReturnScreen = "home";
    private String recordReturnScreen = "home";
    private String medicineFilter = "all";
    private int insightsPeriodDays = 7;
    private LocalDate selectedCalendarDate = LocalDate.now();
    private RoomCalendarRepository.DayTimeline calendarDayTimeline;
    private Map<LocalDate, MedicationCalendarBuilder.DaySummary> calendarWeekSummaries = new HashMap<>();
    private boolean calendarLoading;
    private String selectedMedicationId;
    private String selectedOccurrenceId;
    private String editingMedicationId;
    private boolean exactAlarmReceiverRegistered;
    @Nullable private Object backInvokedCallback;
    private boolean simpleView;
    private boolean skipNextResumeRefresh;
    private FirebaseAuthRepository firebaseAuthRepository;
    private FirestoreSyncRepository firestoreSyncRepository;
    private CaregiverConnectRepository caregiverConnectRepository;
    private CaregiverConnectRepository.Overview caregiverOverview;
    private boolean caregiverLoading;
    private String caregiverNotice;
    private String caregiverEmailDraft = "";
    private boolean caregiverConsentChecked;
    private CaregiverConnectRepository.Connection selectedCaregiverConnection;
    private CaregiverConnectRepository.DashboardResult caregiverDashboardResult;
    private boolean caregiverDashboardLoading;
    private boolean cloudSyncInProgress;
    private boolean authRedirecting;
    private boolean liveRefreshReceiverRegistered;
    private final android.os.Handler dueRefreshHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final BroadcastReceiver liveRefreshReceiver = new BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, Intent intent) {
            if (dao != null && "home".equals(screen) && isUiActive()) {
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
            if (dao != null && isUiActive()
                    && AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(intent.getAction())) {
                refreshData();
            }
        }
    };
    private String formDosageForm = "Tablet";
    private int formRefillLeadDays = RefillPredictionCalculator.DEFAULT_REFILL_LEAD_DAYS;
    private EditText nameInput, dosageInput, stockInput, thresholdInput, stockUnitsInput, stockUnitInput;
    private TextView formTimesValue, formStartValue, formEndValue;
    private Switch remindersSwitch;
    private LocalDate formStart = LocalDate.now();
    private LocalDate formEnd;
    private Snapshot snapshot = new Snapshot();

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        if (!ensureAuthenticatedEntry()) return;

        ui = new MedoraThemeTokens(this);
        getWindow().setStatusBarColor(ui.cream);
        getWindow().setNavigationBarColor(ui.surface);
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
        navDivider = findViewById(R.id.nav_divider);
        FirebaseUser currentUser = authRepository().currentUser();
        if (currentUser == null) {
            redirectToAuth(null);
            return;
        }
        activeUid = currentUser.getUid();
        database = MedoraDatabaseProvider.get(this, activeUid);
        dao = database.medicationDao();
        simpleView = uiPrefs().getBoolean("simple_view", false);
        textScale = uiPrefs().getFloat("text_scale", 1.0f);
        ReminderReceiver.ensureChannel(this);
        if (Build.VERSION.SDK_INT >= 31) {
            IntentFilter exactFilter = new IntentFilter(AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(exactAlarmStateReceiver, exactFilter, RECEIVER_NOT_EXPORTED);
            else registerReceiver(exactAlarmStateReceiver, exactFilter);
            exactAlarmReceiverRegistered = true;
        }
        applyLaunchIntent(getIntent());
        buildNavigation();
        if (Build.VERSION.SDK_INT >= 33) {
            backInvokedCallback = BackApi33.register(this, this::handleSystemBack);
        }
        skipNextResumeRefresh = true;
        refreshData();
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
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
            recordReturnScreen = "home";
            screen = "record";
        }
        String launchedForRefillMed = intent.getStringExtra(RefillReminderReceiver.EXTRA_MEDICATION_ID);
        if (launchedForRefillMed != null) {
            selectedMedicationId = launchedForRefillMed;
            detailsReturnScreen = "home";
            screen = "details";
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
        if (authRedirecting || isFinishing() || isDestroyed()) return;
        authRedirecting = true;
        Intent next = new Intent(this, MedoraLoadingActivity.class);
        String occurrenceId = getIntent().getStringExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID);
        if (occurrenceId != null) next.putExtra(ReminderReceiver.EXTRA_OCCURRENCE_ID, occurrenceId);
        String refillMedId = getIntent().getStringExtra(RefillReminderReceiver.EXTRA_MEDICATION_ID);
        if (refillMedId != null) next.putExtra(RefillReminderReceiver.EXTRA_MEDICATION_ID, refillMedId);
        String notice = getIntent().getStringExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE);
        if (notice != null) next.putExtra(AuthActivity.EXTRA_ACCOUNT_NOTICE, notice);
        next.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(next);
        finish();
    }

    private void redirectToAuth(@Nullable String notice) {
        if (authRedirecting || isFinishing() || isDestroyed()) return;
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
        final String outgoingUid = activeUid;
        final MedicationDao outgoingDao = dao;
        authRepository().removeAuthStateListener(authStateListener);
        authRepository().signOut();
        MedoraAppInitializer.reset();
        android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);
        if (nm != null) nm.cancelAll();
        final android.content.Context appCtx = getApplicationContext();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                if (outgoingUid != null && outgoingDao != null) {
                    ReminderScheduler.cancelAllForUser(appCtx, outgoingUid, outgoingDao);
                    RefillReminderScheduler.cancelAllForUser(appCtx, outgoingUid, outgoingDao);
                }
            } catch (RuntimeException ignored) {
            } finally {
                MedoraDatabaseProvider.closeIfMatching(outgoingUid);
            }
        });
        snapshot = new Snapshot();
        calendarDayTimeline = null;
        calendarWeekSummaries = new HashMap<>();
        selectedMedicationId = null;
        selectedOccurrenceId = null;
        editingMedicationId = null;
        accountNotice = null;
        firestoreSyncRepository = null;
        caregiverOverview = null;
        selectedCaregiverConnection = null;
        caregiverDashboardResult = null;
        caregiverNotice = null;
        caregiverEmailDraft = "";
        caregiverConsentChecked = false;
        redirectToAuth(notice);
    }

    private android.content.SharedPreferences uiPrefs() {
        return getSharedPreferences(AccountStorageKey.uiPrefsName(activeUid), MODE_PRIVATE);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (exactAlarmReceiverRegistered) {
            unregisterReceiver(exactAlarmStateReceiver);
            exactAlarmReceiverRegistered = false;
        }
        if (Build.VERSION.SDK_INT >= 33 && backInvokedCallback != null) {
            BackApi33.unregister(this, backInvokedCallback);
            backInvokedCallback = null;
        }
        io.shutdown();
    }

    private boolean isUiActive() {
        return !isFinishing() && !isDestroyed() && !authRedirecting && !io.isShutdown();
    }

    private void runIo(Runnable task) {
        if (!isUiActive()) return;
        try {
            io.execute(task);
        } catch (RejectedExecutionException ignored) {
            // Activity is tearing down; drop late background work safely.
        }
    }

    private void postUi(Runnable action) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed() && !authRedirecting) {
                action.run();
            }
        });
    }

    @SuppressLint("GestureBackNavigation")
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
                screen = recordReturnScreen;
                selectedOccurrenceId = null;
                break;
            case "calendar":
                screen = calendarReturnScreen;
                break;
            case "archived":
            case "caregiver-preview":
            case "caregiver-connect":
                screen = "profile";
                break;
            case "caregiver-dashboard":
                screen = "caregiver-connect";
                break;
            case "stock":
                screen = stockReturnScreen;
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
        if (skipNextResumeRefresh) {
            skipNextResumeRefresh = false;
            return;
        }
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
            runIo(() -> {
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
                postUi(() -> { refreshData(); Toast.makeText(this, "Prescription image linked on this device.", Toast.LENGTH_LONG).show(); });
            });
            return;
        }
        if (requestCode == REQUEST_EXPORT_ADHERENCE_PDF) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            Uri destination = data.getData();
            boolean is30 = insightsPeriodDays == 30;
            String periodLabel = is30 ? "Last 30 days" : "Last 7 days";
            LocalDate end = LocalDate.now();
            LocalDate start = end.minusDays(is30 ? 29 : 6);
            String dateRange = start.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))
                    + " – " + end.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()));
            AdherenceSummary summary = is30 ? snapshot.monthSummary : snapshot.weekSummary;
            AdherenceSummary prevSummary = is30 ? snapshot.previousMonthSummary : snapshot.previousWeekSummary;
            List<MedicationAdherenceBreakdown> breakdowns = new ArrayList<>(is30 ? snapshot.monthBreakdowns : snapshot.weekBreakdowns);
            List<AdherenceReportInsight> insights = AdherenceReportBuilder.generateInsights(
                    summary, prevSummary, insightsPeriodDays, breakdowns);
            runIo(() -> {
                try {
                    DoseHistoryPdfExporter.exportAdherenceReport(
                            getApplicationContext(), destination, periodLabel, dateRange, summary, breakdowns, insights);
                    postUi(() -> Toast.makeText(this, "Adherence report PDF saved.", Toast.LENGTH_LONG).show());
                } catch (Exception failure) {
                    postUi(() -> Toast.makeText(this, "Could not save the PDF. Choose another location and try again.", Toast.LENGTH_LONG).show());
                }
            });
            return;
        }
        if (requestCode != REQUEST_EXPORT_PDF || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        MedicationEntity medication = findMedication(selectedMedicationId);
        if (medication == null) return;
        Uri destination = data.getData();
        List<DoseOccurrenceEntity> records = new ArrayList<>(snapshot.history.getOrDefault(medication.medicationId, Collections.emptyList()));
        runIo(() -> {
            try {
                DoseHistoryPdfExporter.export(getApplicationContext(), destination, medication, records);
                postUi(() -> Toast.makeText(this, "Dose history PDF saved.", Toast.LENGTH_LONG).show());
            } catch (Exception failure) {
                postUi(() -> Toast.makeText(this, "Could not save the PDF. Choose another location and try again.", Toast.LENGTH_LONG).show());
            }
        });
    }

    private void buildNavigation() {
        navigation.removeAllViews();
        addNavItem(R.drawable.ic_nav_home, "Home", "home");
        addNavItem(R.drawable.ic_nav_medicines, "Medicines", "medicines");
        addNavItem(R.drawable.ic_nav_insights, "Insights", "insights");
        addNavItem(R.drawable.ic_nav_profile, "Profile", "profile");
    }

    private void addNavItem(int iconRes, String label, String destination) {
        boolean active = destination.equals(screen);
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(dp(56));
        item.setFocusable(true);
        item.setClickable(true);
        item.setSelected(active);
        item.setContentDescription(label + " tab" + (active ? ", selected" : ""));

        FrameLayout iconBadge = new FrameLayout(this);
        if (active) iconBadge.setBackgroundResource(R.drawable.bg_nav_pill);
        android.widget.ImageView iconView = new android.widget.ImageView(this);
        iconView.setImageResource(iconRes);
        iconView.setColorFilter(active ? ui.deepForest : ui.textSecondary);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER);
        iconBadge.addView(iconView, iconLp);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(48), dp(28));
        badgeLp.bottomMargin = dp(3);
        item.addView(iconBadge, badgeLp);

        TextView title = text(label, 12, active ? ui.deepForest : ui.textSecondary, active);
        title.setGravity(Gravity.CENTER);
        item.addView(title);
        item.setOnClickListener(v -> { screen = destination; selectedMedicationId = null; selectedOccurrenceId = null; render(); });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(64), 1);
        navigation.addView(item, params);
    }

    private void refreshData() { refreshData(true); }

    private void refreshData(boolean allowAutomaticCloudSync) {
        if (!isUiActive() || dao == null) return;
        if (authRepository().currentUser() == null) {
            redirectToAuth(null);
            return;
        }
        runIo(() -> {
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
            RoomStockRepository stockRepository = new RoomStockRepository(dao);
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
                RoomStockRepository.StockSummary stockSummary = stockRepository.computeForMedication(med, schedules, now, zone);
                loaded.stockSummaries.put(med.medicationId, stockSummary);
                if (stockSummary.estimatedFromDoses && stockSummary.currentRemaining != null) {
                    loaded.stockRemaining.put(med.medicationId, stockSummary.currentRemaining);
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
                if (med != null && med.remindersEnabled) ReminderScheduler.schedule(getApplicationContext(), activeUid, occurrence, med);
                if (loaded.nextScheduledOccurrence == null && occurrence.scheduledAtEpochMs >= now
                        && DoseStatus.UNCONFIRMED.name().equals(occurrence.status)) {
                    loaded.nextScheduledOccurrence = occurrence;
                }
            }
            RoomDoseOutcomeRepository doseOutcomes = new RoomDoseOutcomeRepository(dao);
            Instant nowInstant = Instant.ofEpochMilli(now);
            Instant tomorrowInstant = today.plusDays(1).atStartOfDay(zone).toInstant();
            LocalDate weekStart = today.minusDays(6);
            Instant weekStartInstant = weekStart.atStartOfDay(zone).toInstant();
            LocalDate monthStart = today.minusDays(29);
            Instant monthStartInstant = monthStart.atStartOfDay(zone).toInstant();

            List<DoseOccurrence> monthOccurrences = doseOutcomes.loadEligibleDue(
                    monthStartInstant.toEpochMilli(), tomorrowInstant.toEpochMilli(), now);
            Map<String, AdherenceReportBuilder.MedicationDescriptor> medDescriptors = new HashMap<>();
            for (MedicationEntity med : loaded.medications) {
                medDescriptors.put(med.medicationId, new AdherenceReportBuilder.MedicationDescriptor(
                        med.medicationId, med.name, med.dosage, med.dosageForm));
            }

            loaded.weekSummary = AdherenceCalculator.summarize(monthOccurrences, weekStartInstant, tomorrowInstant, nowInstant);
            LocalDate previousWeekStart = weekStart.minusDays(7);
            loaded.previousWeekSummary = doseOutcomes.summarize(previousWeekStart.atStartOfDay(zone).toInstant(),
                    weekStartInstant, nowInstant);

            loaded.monthSummary = AdherenceCalculator.summarize(monthOccurrences, monthStartInstant, tomorrowInstant, nowInstant);
            LocalDate previousMonthStart = monthStart.minusDays(30);
            loaded.previousMonthSummary = doseOutcomes.summarize(previousMonthStart.atStartOfDay(zone).toInstant(),
                    monthStartInstant, nowInstant);

            loaded.weekBreakdowns = AdherenceReportBuilder.buildMedicationBreakdowns(
                    monthOccurrences, medDescriptors, weekStartInstant, tomorrowInstant, nowInstant);
            loaded.monthBreakdowns = AdherenceReportBuilder.buildMedicationBreakdowns(
                    monthOccurrences, medDescriptors, monthStartInstant, tomorrowInstant, nowInstant);

            for (int offset = 29; offset >= 0; offset--) {
                LocalDate date = today.minusDays(offset);
                DaySummary ds = new DaySummary(date, AdherenceCalculator.summarize(
                        monthOccurrences,
                        date.atStartOfDay(zone).toInstant(),
                        date.plusDays(1).atStartOfDay(zone).toInstant(),
                        nowInstant));
                loaded.monthDays.add(ds);
                if (offset < 7) loaded.days.add(ds);
            }
            RoomCalendarRepository calendarRepo = new RoomCalendarRepository(dao);
            LocalDate calDate = selectedCalendarDate == null ? today : selectedCalendarDate;
            LocalDate calWeekStart = calDate.with(java.time.DayOfWeek.MONDAY);
            RoomCalendarRepository.DayTimeline calTimeline = calendarRepo.loadDay(calDate, zone, now);
            Map<LocalDate, MedicationCalendarBuilder.DaySummary> calWeek = calendarRepo.loadWeekSummaries(calWeekStart, zone, now);
            postUi(() -> {
                if (authRepository().currentUser() == null) {
                    redirectToAuth(null);
                    return;
                }
                snapshot = loaded;
                calendarDayTimeline = calTimeline;
                calendarWeekSummaries = calWeek;
                calendarLoading = false;
                render();
                if (allowAutomaticCloudSync) syncCloudIfLinked();
            });
        });
    }

    private void render() {
        if (host == null) return;
        host.removeAllViews();
        boolean showNav = isPrimary(screen);
        navigation.setVisibility(showNav ? View.VISIBLE : View.GONE);
        if (navDivider != null) navDivider.setVisibility(showNav ? View.VISIBLE : View.GONE);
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
            case "caregiver-connect": showCaregiverConnect(); break;
            case "caregiver-dashboard": showCaregiverDashboard(); break;
            case "stock": showStockReview(); break;
            case "calendar": showCalendar(); break;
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
        page.setPadding(dp(20), dp(16), dp(20), dp(28));
        page.setBackgroundColor(ui.cream);
        scroll.addView(page);
        host.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        if (eyebrow != null) addBrandHeader(page, eyebrow);
        if (title != null) add(page, text(title, 26, ui.deepForest, true), 0, dp(4));
        if (subtitle != null) add(page, text(subtitle, 15, ui.textSecondary, false), 0, dp(16));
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
            uiPrefs().edit().putBoolean("setup_complete", true).apply();
            screen = "home";
            render();
        });
    }

    private void setTextScale(float scale) {
        textScale = scale;
        uiPrefs().edit().putFloat("text_scale", scale).apply();
        render();
    }

    private void addBrandHeader(LinearLayout page, String context) {
        LinearLayout row = horizontal();
        android.widget.ImageView mark = new android.widget.ImageView(this);
        mark.setImageResource(R.drawable.ic_medora_mark);
        LinearLayout.LayoutParams markLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        markLp.rightMargin = dp(10);
        row.addView(mark, markLp);

        LinearLayout brand = vertical();
        TextView name = text("MEDORA", 14, ui.deepForest, true);
        name.setLetterSpacing(0.12f);
        TextView ctx = text(context, 11, ui.forestGreen, true);
        ctx.setLetterSpacing(0.06f);
        brand.addView(name);
        brand.addView(ctx);
        row.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));

        FirebaseUser user = authRepository().currentUser();
        String initial = "P";
        if (user != null) {
            String src = user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()
                    ? user.getDisplayName().trim() : user.getEmail();
            if (src != null && !src.trim().isEmpty()) {
                initial = src.trim().substring(0, 1).toUpperCase(Locale.getDefault());
            }
        }
        TextView profile = text(initial, 15, ui.deepForest, true);
        profile.setGravity(Gravity.CENTER);
        profile.setBackground(circle(ui.mint));
        profile.setContentDescription("Profile");
        profile.setFocusable(true);
        profile.setClickable(true);
        profile.setOnClickListener(v -> { screen = "profile"; selectedMedicationId = null; selectedOccurrenceId = null; render(); });
        profile.setMinimumWidth(dp(42)); profile.setMinimumHeight(dp(42));
        row.addView(profile, new LinearLayout.LayoutParams(dp(42), dp(42)));
        add(page, row, 0, dp(18));
    }

    private void showHome() {
        LinearLayout page = beginScreen("DAILY COMPANION", null, null);
        LocalDate today = LocalDate.now();
        boolean largeText = getResources().getConfiguration().fontScale * textScale >= 1.4f;
        FirebaseUser currentUser = authRepository().currentUser();
        int hour = java.time.LocalTime.now().getHour();
        String greetingBase = hour < 12 ? "Good morning." : hour < 18 ? "Good afternoon." : "Good evening.";
        String displayName = currentUser == null || currentUser.getDisplayName() == null ? "" : currentUser.getDisplayName().trim();
        String greeting = displayName.isEmpty() ? greetingBase : greetingBase.replace(".", "") + ", " + displayName + ".";
        String subtitle = hour < 18 ? "Let's make today a little easier." : "Your health routine, one step at a time.";

        TextView dateLabel = text(today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())).toUpperCase(Locale.getDefault()), 12, ui.forestGreen, true);
        dateLabel.setLetterSpacing(0.06f);
        add(page, dateLabel, 0, dp(largeText ? 2 : 6));
        add(page, text(greeting, 28, ui.deepForest, true), 0, dp(largeText ? 2 : 4));
        if (!largeText) add(page, text(subtitle, 15, ui.textSecondary, false), 0, dp(18));

        if (accountNotice != null && !accountNotice.trim().isEmpty()) {
            LinearLayout noticeCard = vertical();
            noticeCard.setPadding(dp(16), dp(14), dp(16), dp(10));
            noticeCard.setBackground(ui.rounded(ui.softSage, 18));
            add(noticeCard, text("Account update", 15, ui.deepForest, true), 0, dp(4));
            add(noticeCard, text(accountNotice, 13, ui.textSecondary, false), 0, dp(8));
            LinearLayout row = horizontal();
            textAction(row, "Open account", () -> { screen = "account"; render(); });
            textAction(row, "Dismiss", () -> { accountNotice = null; render(); });
            noticeCard.addView(row, matchWrap());
            add(page, noticeCard, 0, dp(14));
        }

        DoseOccurrenceEntity nextDose = nextDoseForHome();
        scheduleNextDueRefresh(nextDose);
        boolean nextDueNow = nextDose != null
                && "UNCONFIRMED".equals(nextDose.status)
                && nextDose.scheduledAtEpochMs <= System.currentTimeMillis();
        String nextDate = nextDose == null ? null : LocalDate.ofEpochDay(nextDose.scheduledLocalDateEpochDay)
                .format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()));
        sectionHeading(page, nextDose == null ? "TODAY'S PLAN"
                : (nextDueNow ? "DUE NOW" : "UP NEXT"), nextDate);
        if (nextDose != null) {
            doseCard(page, nextDose, true);
        } else if (snapshot.todayOccurrences.isEmpty()) {
            infoCard(page, "Nothing scheduled today", "Add a medicine from the Medicines tab to see your daily plan here.");
        } else {
            infoCard(page, "Today's doses are recorded", "All scheduled doses for today have a recorded outcome.");
        }

        addReminderPermissionNotice(page);

        card(page, () -> {
            LinearLayout headerRow = horizontal();
            headerRow.addView(text("DAILY ADHERENCE", 13, ui.forestGreen, true), new LinearLayout.LayoutParams(0, -2, 1));
            headerRow.addView(text("Last 7 days", 13, ui.textMuted, false));
            add(thisPage(), headerRow, 0, dp(12));
            adherenceProgressBar(thisPage(), snapshot.weekSummary);
            metricPair(thisPage(), snapshot.weekSummary);
            compactSummaryPills(thisPage(), snapshot.weekSummary);
            addText(thisPage(), "Based on what you record, not verified ingestion. Not recorded does not mean not taken.", 12, ui.textMuted, false, 0, 2);
        });

        addLowStockNotices(page);
        addTodayScheduleGrouped(page, today, nextDose);
        actionButton(page, "Open medication calendar  ›", false, () -> openCalendar(today, "home"));

        if (!simpleView) {
            infoCard(page, "Your records, at your pace", "Every outcome helps build a clearer picture of your routine. You can record or update a dose anytime.");
        }
    }

    private void addTodayScheduleGrouped(LinearLayout page, LocalDate today, @Nullable DoseOccurrenceEntity nextDose) {
        if (snapshot.todayOccurrences.isEmpty()) return;
        boolean nextIsToday = nextDose != null && nextDose.scheduledLocalDateEpochDay == today.toEpochDay();
        if (snapshot.todayOccurrences.size() == 1 && nextIsToday) return;

        List<DoseOccurrenceEntity> morning = new ArrayList<>();
        List<DoseOccurrenceEntity> afternoon = new ArrayList<>();
        List<DoseOccurrenceEntity> evening = new ArrayList<>();
        for (DoseOccurrenceEntity occ : snapshot.todayOccurrences) {
            int hour = timeAt(occ.scheduledAtEpochMs).getHour();
            if (hour < 12) morning.add(occ);
            else if (hour < 17) afternoon.add(occ);
            else evening.add(occ);
        }

        sectionHeading(page, "TODAY'S SCHEDULE", snapshot.todayOccurrences.size() + " scheduled");
        LinearLayout scheduleSurface = whiteCard(page);
        boolean needSectionGap = false;
        if (!morning.isEmpty()) {
            addScheduleGroup(scheduleSurface, "Morning", morning, false);
            needSectionGap = true;
        }
        if (!afternoon.isEmpty()) {
            addScheduleGroup(scheduleSurface, "Afternoon", afternoon, needSectionGap);
            needSectionGap = true;
        }
        if (!evening.isEmpty()) {
            addScheduleGroup(scheduleSurface, "Evening", evening, needSectionGap);
        }
    }

    private void addScheduleGroup(LinearLayout container, String groupTitle, List<DoseOccurrenceEntity> rows, boolean topSpace) {
        if (topSpace) addHairline(container);
        TextView heading = text(groupTitle, 13, ui.forestGreen, true);
        heading.setLetterSpacing(0.05f);
        if (topSpace) heading.setPadding(0, dp(10), 0, 0);
        add(container, heading, 0, dp(4));
        for (int i = 0; i < rows.size(); i++) {
            addDoseSummary(container, rows.get(i));
            if (i < rows.size() - 1) addHairline(container);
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
                && !uiPrefs().getBoolean("asked_post_notifications", false)) {
            uiPrefs().edit().putBoolean("asked_post_notifications", true).apply();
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
        LinearLayout page = beginScreen("MEDICATION CABINET", "Medicines", "Your personal medication schedule and cabinet.");
        LinearLayout searchRow = horizontal();
        LinearLayout searchBox = horizontal();
        searchBox.setBackgroundResource(R.drawable.bg_medora_card);
        searchBox.setPadding(dp(14), 0, dp(10), 0);
        android.widget.ImageView searchIcon = new android.widget.ImageView(this);
        searchIcon.setImageResource(R.drawable.ic_search);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        iconLp.rightMargin = dp(8);
        searchBox.addView(searchIcon, iconLp);

        EditText search = new EditText(this);
        search.setHint("Search medicines");
        search.setHintTextColor(ui.textMuted);
        search.setTextColor(ui.textPrimary);
        search.setTextSize(15 * textScale);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        search.setMinHeight(dp(50));
        search.setContentDescription("Search medicines");
        searchBox.addView(search, new LinearLayout.LayoutParams(0, dp(50), 1));
        searchRow.addView(searchBox, new LinearLayout.LayoutParams(0, dp(50), 1));

        Button addNew = baseButton("+ Add", true);
        addNew.setOnClickListener(v -> openForm(null));
        LinearLayout.LayoutParams addNewParams = new LinearLayout.LayoutParams(-2, dp(50));
        addNewParams.leftMargin = dp(8);
        searchRow.addView(addNew, addNewParams);
        add(page, searchRow, 0, dp(12));

        LinearLayout filtersRow = horizontal();
        add(page, filtersRow, 0, dp(14));
        LinearLayout resultList = vertical();
        add(page, resultList, 0, dp(6));

        final Runnable[] refreshHolder = new Runnable[1];
        refreshHolder[0] = () -> {
            filtersRow.removeAllViews();
            int totalNonArchived = 0;
            for (MedicationEntity med : snapshot.medications) if (!med.archived) totalNonArchived++;
            addFilterPill(filtersRow, "All · " + totalNonArchived, "all".equals(medicineFilter),
                    () -> { medicineFilter = "all"; refreshHolder[0].run(); });
            addFilterPill(filtersRow, "Taking · " + snapshot.activeCount, "active".equals(medicineFilter),
                    () -> { medicineFilter = "active"; refreshHolder[0].run(); });
            addFilterPill(filtersRow, "Paused · " + snapshot.pausedCount, "paused".equals(medicineFilter),
                    () -> { medicineFilter = "paused"; refreshHolder[0].run(); });

            resultList.removeAllViews();
            String query = search.getText().toString().trim().toLowerCase(Locale.getDefault());
            List<MedicationEntity> activeMeds = new ArrayList<>();
            List<MedicationEntity> pausedMeds = new ArrayList<>();
            for (MedicationEntity med : snapshot.medications) {
                if (med.archived) continue;
                if (!query.isEmpty() && !med.name.toLowerCase(Locale.getDefault()).contains(query)) continue;
                if (med.paused) pausedMeds.add(med);
                else activeMeds.add(med);
            }

            if ("all".equals(medicineFilter)) {
                if (!activeMeds.isEmpty()) {
                    add(resultList, text("CURRENTLY TAKING", 12, ui.forestGreen, true), 0, dp(8));
                    for (MedicationEntity med : activeMeds) medicationCard(resultList, med);
                }
                if (!pausedMeds.isEmpty()) {
                    add(resultList, text("PAUSED", 12, ui.textSecondary, true), 0, dp(8));
                    for (MedicationEntity med : pausedMeds) medicationCard(resultList, med);
                }
                if (activeMeds.isEmpty() && pausedMeds.isEmpty()) {
                    infoCard(resultList, query.isEmpty() ? "No medicines yet" : "No matching medicines",
                            query.isEmpty() ? "Tap + Add to enter the details from your prescription." : "Try another medicine name.");
                }
            } else if ("active".equals(medicineFilter)) {
                if (activeMeds.isEmpty()) {
                    infoCard(resultList, "No active medicines", query.isEmpty() ? "Tap + Add to start a routine." : "Try another medicine name.");
                } else {
                    for (MedicationEntity med : activeMeds) medicationCard(resultList, med);
                }
            } else {
                if (pausedMeds.isEmpty()) {
                    infoCard(resultList, "No paused medicines", "Medications you pause appear here while keeping past dose records.");
                } else {
                    for (MedicationEntity med : pausedMeds) medicationCard(resultList, med);
                }
            }
        };
        refreshHolder[0].run();

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshHolder[0].run(); }
            @Override public void afterTextChanged(Editable s) { }
        });

        actionButton(page, "Medication calendar", false, () -> openCalendar(LocalDate.now(), "medicines"));
        LinearLayout secondaryRow = horizontal();
        Button stockBtn = baseButton("Review stock", false);
        stockBtn.setOnClickListener(v -> { stockReturnScreen = "medicines"; screen = "stock"; render(); });
        Button archiveBtn = baseButton("Archived", false);
        archiveBtn.setOnClickListener(v -> { screen = "archived"; render(); });
        secondaryRow.addView(stockBtn, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, dp(48), 1);
        alp.leftMargin = dp(8);
        secondaryRow.addView(archiveBtn, alp);
        add(page, secondaryRow, 0, dp(8));
    }

    private void addFilterPill(LinearLayout parent, String label, boolean selected, Runnable onClick) {
        TextView pill = text(label, 13, selected ? ui.surface : ui.deepForest, true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), dp(6), dp(12), dp(6));
        pill.setMinHeight(dp(38));
        pill.setBackground(round(selected ? ui.forestGreen : ui.softSage, 18));
        pill.setFocusable(true);
        pill.setClickable(true);
        pill.setContentDescription(label + (selected ? ", selected" : ""));
        pill.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(38));
        lp.rightMargin = dp(8);
        parent.addView(pill, lp);
    }

    private void showStockReview() {
        LinearLayout page = beginScreen("YOUR ROUTINE", "Stock & refill review", "Estimates use only the counts you enter and doses you report as Taken.");
        String backLabel = "medicines".equals(stockReturnScreen) ? "‹  Back to medicines" : "‹  Back to profile";
        actionButton(page, backLabel, false, () -> { screen = stockReturnScreen; render(); });

        List<MedicationEntity> activeMeds = new ArrayList<>();
        int attentionCount = 0;
        for (MedicationEntity med : snapshot.medications) {
            if (med.archived) continue;
            activeMeds.add(med);
            if (isLowStock(med)) attentionCount++;
        }
        activeMeds.sort((a, b) -> Integer.compare(stockUrgencyRank(a), stockUrgencyRank(b)));

        if (!activeMeds.isEmpty()) {
            infoCard(page,
                    attentionCount == 0 ? "All tracked supplies look steady"
                            : attentionCount + (attentionCount == 1 ? " medicine needs stock attention" : " medicines need stock attention"),
                    attentionCount == 0
                            ? "Medications with running-low or depleted estimates appear at the top."
                            : "Medications running low or out of stock are listed first so you can log a refill or check your supply.");
        }

        for (MedicationEntity med : activeMeds) {
            LinearLayout card = whiteCard(page);
            RoomStockRepository.StockSummary summary = stockSummary(med);
            RefillPrediction prediction = summary == null ? null : summary.prediction;

            LinearLayout header = horizontal();
            header.addView(text(med.name, 19, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
            if (prediction != null && summary.currentRemaining != null) {
                statusPill(header, stockLevelLabel(prediction.getLevel()),
                        stockLevelBg(prediction.getLevel()), stockLevelFg(prediction.getLevel()));
            }
            add(card, header, 0, dp(8));

            Integer remaining = currentStock(med);
            if (remaining == null) {
                add(card, text("No stock estimate entered", 15, ui.textSecondary, false), 0, dp(8));
            } else {
                stockProgressBar(card, med, summary);
                add(card, text(stockPrimaryLine(med, summary), 16,
                        isLowStock(med) ? ui.error : ui.textPrimary, isLowStock(med)), 0, dp(4));
                String predictionLine = stockPredictionLine(med, prediction);
                if (predictionLine != null) {
                    add(card, text(predictionLine, 14, ui.textSecondary, false), 0, dp(4));
                }
                if (snapshot.stockRemaining.containsKey(med.medicationId) && remaining < 0) {
                    add(card, text("Reported Taken doses exceed the entered starting count. Check what you have on hand.", 14, ui.error, true), 0, dp(4));
                }
                if (med.lowStockThreshold != null) {
                    add(card, text("Low-stock notice level: " + med.lowStockThreshold + " " + stockUnit(med), 13, ui.textMuted, false), 0, dp(6));
                }
            }

            if (remaining != null) {
                actionButton(card, "Add refill", true, () -> promptAddRefill(med));
            }
            actionButton(card, remaining == null ? "Add stock count" : "Update count", remaining == null, () -> promptStockUpdate(med));
        }
        if (activeMeds.isEmpty()) infoCard(page, "No medicines yet", "Add a medicine before recording a stock estimate.");
        infoCard(page, "About stock estimates", "When units per scheduled dose are entered, MEDORA subtracts only doses you reported as Taken since you last checked stock. Not recorded and Did not take never reduce the estimate. This is not a verified count; check your supply directly. MEDORA does not place orders or advise when to change treatment.");
    }

    private void promptStockUpdate(MedicationEntity medication) {
        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(8), dp(18), 0);
        add(content, text("Units currently on hand · " + stockUnit(medication), 15, ui.textPrimary, true), 0, dp(8));
        EditText quantity = field("Enter a whole number", InputType.TYPE_CLASS_NUMBER,
                currentStock(medication) == null ? "" : String.valueOf(Math.max(0, currentStock(medication))));
        quantity.setContentDescription("Units currently on hand, " + stockUnit(medication));
        content.addView(quantity, matchWrap());
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Update stock count")
                .setView(content).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String raw = quantity.getText().toString().trim();
            Integer parsed = parseOptional(raw);
            if (raw.isEmpty() || parsed == null) {
                quantity.setError("Enter a whole number, including 0 if none remain");
                return;
            }
            dialog.dismiss();
            runIo(() -> {
                new RoomStockRepository(dao).updateManualCount(
                        medication.medicationId, parsed, "Updated count on hand",
                        System.currentTimeMillis(), ZoneId.systemDefault());
                postUi(this::refreshData);
            });
        }));
        dialog.show();
    }

    private void promptAddRefill(MedicationEntity medication) {
        RoomStockRepository.StockSummary summary = stockSummary(medication);
        int current = summary != null && summary.currentRemaining != null ? Math.max(0, summary.currentRemaining) : 0;
        String unit = stockUnit(medication);
        int dailyUnits = summary == null ? 0 : summary.prediction.getScheduledDailyUnits();
        int quickSuggestion = medication.lastRefillQuantity != null && medication.lastRefillQuantity > 0
                ? medication.lastRefillQuantity
                : (dailyUnits > 0 ? dailyUnits * 30 : 30);

        LinearLayout content = vertical();
        content.setPadding(dp(18), dp(8), dp(18), 0);
        add(content, text("Current estimate: " + current + " " + unit, 14, ui.textSecondary, false), 0, dp(8));
        add(content, text("Quantity added · " + unit, 15, ui.textPrimary, true), 0, dp(6));

        EditText quantity = field("For example, " + quickSuggestion, InputType.TYPE_CLASS_NUMBER,
                medication.lastRefillQuantity != null && medication.lastRefillQuantity > 0
                        ? String.valueOf(medication.lastRefillQuantity) : "");
        quantity.setContentDescription("Refill quantity added in " + unit);
        content.addView(quantity, matchWrap());

        LinearLayout quickRow = horizontal();
        List<Integer> presets = new ArrayList<>();
        if (medication.lastRefillQuantity != null && medication.lastRefillQuantity > 0) presets.add(medication.lastRefillQuantity);
        if (dailyUnits > 0 && !presets.contains(dailyUnits * 14)) presets.add(dailyUnits * 14);
        if (dailyUnits > 0 && !presets.contains(dailyUnits * 30)) presets.add(dailyUnits * 30);
        if (presets.isEmpty()) { presets.add(15); presets.add(30); }
        for (int i = 0; i < Math.min(3, presets.size()); i++) {
            int preset = presets.get(i);
            TextView chip = text("+" + preset, 13, ui.deepForest, true);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setMinHeight(dp(44));
            chip.setBackground(round(ui.softSage, 14));
            chip.setFocusable(true);
            chip.setClickable(true);
            chip.setContentDescription("Add " + preset + " " + unit);
            chip.setOnClickListener(v -> {
                quantity.setText(String.valueOf(preset));
                quantity.setSelection(quantity.getText().length());
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) lp.leftMargin = dp(6);
            quickRow.addView(chip, lp);
        }
        add(content, quickRow, 0, dp(10));

        Switch autoRemind = new Switch(this);
        autoRemind.setText("Schedule 9:00 AM refill reminder for next cycle");
        autoRemind.setTextSize(14 * textScale);
        autoRemind.setMinHeight(dp(48));
        autoRemind.setChecked(dailyUnits > 0 && medication.endDateEpochDay == null);
        if (dailyUnits > 0 && medication.endDateEpochDay == null) {
            content.addView(autoRemind, matchWrap());
        }

        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Add refill · " + medication.name)
                .setView(content).setNegativeButton("Cancel", null).setPositiveButton("Save refill", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String raw = quantity.getText().toString().trim();
            Integer added = parseOptional(raw);
            if (raw.isEmpty() || added == null || added < 1) {
                quantity.setError("Enter 1 or more " + unit);
                return;
            }
            dialog.dismiss();
            boolean scheduleReminder = dailyUnits > 0 && medication.endDateEpochDay == null && autoRemind.isChecked();
            runIo(() -> {
                long now = System.currentTimeMillis();
                ZoneId zone = ZoneId.systemDefault();
                RoomStockRepository stockRepo = new RoomStockRepository(dao);
                MedicationEntity updated = stockRepo.recordRefill(
                        medication.medicationId, added, null, "Refill +" + added + " " + unit, now, zone);
                if (updated != null) {
                    RefillReminderScheduler.cancel(getApplicationContext(), activeUid, updated.medicationId);
                    if (scheduleReminder) {
                        RoomStockRepository.StockSummary post = stockRepo.computeForMedication(
                                updated, dao.activeSchedules(updated.medicationId), now, zone);
                        LocalDate suggested = post.prediction.getSuggestedRefillDate();
                        if (suggested != null) {
                            long at = suggested.atTime(9, 0).atZone(zone).toInstant().toEpochMilli();
                            if (at > now) {
                                updated.refillReminderAtEpochMs = at;
                                updated.updatedAtEpochMs = now;
                                dao.updateMedication(updated);
                                RefillReminderScheduler.schedule(getApplicationContext(), activeUid, updated.medicationId, at);
                            }
                        }
                    }
                }
                postUi(() -> {
                    Toast.makeText(this, "Added " + added + " " + unit + " to stock.", Toast.LENGTH_SHORT).show();
                    refreshData();
                });
            });
        }));
        dialog.show();
    }

    private void medicationCard(LinearLayout page, MedicationEntity med) {
        LinearLayout card = whiteCard(page);
        LinearLayout top = horizontal();
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(round(med.paused ? ui.neutralSurface : ui.mint, 12));
        android.widget.ImageView pillIcon = new android.widget.ImageView(this);
        pillIcon.setImageResource(R.drawable.ic_nav_medicines);
        pillIcon.setColorFilter(med.paused ? ui.neutral : ui.forestGreen);
        iconBox.addView(pillIcon, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        top.addView(iconBox, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout title = vertical();
        title.addView(text(med.name, 17, ui.textPrimary, true));
        title.addView(text(value(med.dosage) + " · " + value(med.dosageForm), 13, ui.textSecondary, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1); tp.leftMargin = dp(12); top.addView(title, tp);
        statusPill(top, med.paused ? "Paused" : "Active", med.paused ? ui.neutralSurface : ui.mint, med.paused ? ui.neutral : ui.deepForest);
        add(card, top, 0, dp(10));

        List<MedicationScheduleEntity> schedules = snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList());
        String times = schedules.isEmpty() ? "Schedule not set" : "Daily · " + joinTimes(schedules);
        add(card, text(times, 13, ui.textSecondary, false), 0, dp(4));
        if (currentStock(med) != null) {
            RoomStockRepository.StockSummary summary = stockSummary(med);
            RefillPrediction prediction = summary == null ? null : summary.prediction;
            boolean attention = isLowStock(med);
            StringBuilder stockLabel = new StringBuilder();
            stockLabel.append(snapshot.stockRemaining.containsKey(med.medicationId) ? "Estimated remainder: " : "Stock count: ")
                    .append(currentStock(med)).append(" ").append(stockUnit(med));
            if (prediction != null && prediction.isCoveredThroughEndDate()) {
                stockLabel.append(" · Covered through end date");
            } else if (prediction != null && prediction.getEstimatedDaysRemaining() != null) {
                stockLabel.append(" · ~").append(prediction.getEstimatedDaysRemaining()).append("d left");
            }
            add(card, text(stockLabel.toString(), 13, attention ? ui.error : ui.textMuted, attention), 0, dp(6));
        }

        addHairline(card);
        LinearLayout actions = horizontal();
        textAction(actions, "History", () -> { selectedMedicationId = med.medicationId; screen = "history"; render(); });
        textAction(actions, "Edit", () -> openForm(med.medicationId));
        textAction(actions, "Details  ›", () -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "medicines"; screen = "details"; render(); });
        add(card, actions, 0, 0);

        card.setOnClickListener(v -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "medicines"; screen = "details"; render(); });
        card.setContentDescription(med.name + ", " + value(med.dosage) + ", " + (med.paused ? "paused" : "active"));
        card.setFocusable(true);
    }

    private void showInsights() {
        LinearLayout page = beginScreen("YOUR PROGRESS", "Insights", "A clear, calm view of your self-reported medication routine.");

        // A. Time period selector
        LinearLayout selectorRow = horizontal();
        boolean is30 = insightsPeriodDays == 30;
        addPeriodSelectorPill(selectorRow, "Last 7 days", !is30, () -> {
            if (insightsPeriodDays != 7) { insightsPeriodDays = 7; render(); }
        }, false);
        addPeriodSelectorPill(selectorRow, "Last 30 days", is30, () -> {
            if (insightsPeriodDays != 30) { insightsPeriodDays = 30; render(); }
        }, true);
        add(page, selectorRow, 0, dp(12));

        LocalDate today = LocalDate.now();
        LocalDate periodStart = today.minusDays(is30 ? 29 : 6);
        String rangeLabel = periodStart.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault()))
                + " – " + today.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()));
        AdherenceSummary summary = is30 ? snapshot.monthSummary : snapshot.weekSummary;
        AdherenceSummary previousSummary = is30 ? snapshot.previousMonthSummary : snapshot.previousWeekSummary;
        List<DaySummary> trendDays = is30 ? snapshot.monthDays : snapshot.days;
        List<MedicationAdherenceBreakdown> breakdowns = is30 ? snapshot.monthBreakdowns : snapshot.weekBreakdowns;

        // B. Summary metrics
        sectionHeading(page, is30 ? "LAST 30 DAYS" : "LAST 7 DAYS", rangeLabel);
        LinearLayout metrics = whiteCard(page);
        if (!summary.hasScheduledDoses()) {
            add(metrics, text("No eligible scheduled doses in this period", 16, ui.deepForest, true), 0, dp(6));
            add(metrics, text("Scheduled doses whose scheduled time has passed will appear here once active.", 14, ui.textSecondary, false), 0, dp(6));
            actionButton(metrics, "Open medication calendar  ›", false, () -> openCalendar(today, "insights"));
            addMetricTransparencyCard(page);
            return;
        }

        add(metrics, text(is30 ? "30-DAY SUMMARY" : "7-DAY SUMMARY", 13, ui.forestGreen, true), 0, dp(10));
        adherenceProgressBar(metrics, summary);
        metricPair(metrics, summary);

        LinearLayout countsRow = horizontal();
        countsRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        countsRow.setBackground(ui.rounded(ui.cream, 14));
        countsRow.addView(text("Total eligible doses", 14, ui.textPrimary, true), new LinearLayout.LayoutParams(0, -2, 1));
        countsRow.addView(text(String.valueOf(summary.getEligibleDue()), 16, ui.deepForest, true));
        add(metrics, countsRow, 0, dp(10));

        compactSummaryPills(metrics, summary);
        if (!summary.hasRecordedOutcomes()) {
            add(metrics, text("No outcomes recorded yet in this period. Recording coverage is 0%; unrecorded doses remain unknown.",
                    13, ui.textSecondary, false), 0, dp(4));
        } else {
            add(metrics, text("Based on what you record, not verified ingestion. Not recorded does not mean not taken.",
                    12, ui.textMuted, false), 0, dp(2));
        }

        // C. Daily trend
        sectionHeading(page, is30 ? "30-DAY DAILY TREND" : "7-DAY TREND", "Taken / eligible");
        addPeriodBarChart(page, trendDays, is30);

        if (!simpleView && !is30) {
            sectionHeading(page, "WEEKLY BREAKDOWN", null);
            weeklyTable(page);
        }

        // D. Medication-wise breakdown
        sectionHeading(page, "BY MEDICATION", breakdowns.size() + (breakdowns.size() == 1 ? " medicine" : " medicines"));
        addMedicationBreakdownSection(page, breakdowns);

        // E. Data-driven insights
        List<AdherenceReportInsight> reportInsights = AdherenceReportBuilder.generateInsights(
                summary, previousSummary, insightsPeriodDays, breakdowns);
        if (!reportInsights.isEmpty()) {
            sectionHeading(page, "INSIGHTS", null);
            addInsightsSection(page, reportInsights);
        }

        // G. Export & Calendar shortcuts
        actionButton(page, "Export " + (is30 ? "30-day" : "7-day") + " report PDF", true,
                () -> chooseAdherenceReportPdf(is30));
        actionButton(page, "Open medication calendar  ›", false, () -> openCalendar(today, "insights"));

        // F. Metric transparency
        addMetricTransparencyCard(page);
    }

    private void addPeriodSelectorPill(LinearLayout parent, String label, boolean selected, Runnable onClick, boolean leftMargin) {
        TextView pill = text(label, 14, selected ? ui.surface : ui.deepForest, true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), dp(10), dp(12), dp(10));
        pill.setMinHeight(dp(48));
        pill.setBackground(round(selected ? ui.forestGreen : ui.softSage, 16));
        pill.setFocusable(true);
        pill.setClickable(true);
        pill.setContentDescription(label + (selected ? ", selected" : ""));
        pill.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
        if (leftMargin) lp.leftMargin = dp(8);
        parent.addView(pill, lp);
    }

    private void addPeriodBarChart(LinearLayout page, List<DaySummary> dayList, boolean compact30Day) {
        LinearLayout chartCard = whiteCard(page);
        if (dayList == null || dayList.isEmpty()) {
            add(chartCard, text("No daily trend data available yet.", 14, ui.textSecondary, false), 0, dp(4));
            return;
        }
        LinearLayout barsRow = horizontal();
        barsRow.setGravity(Gravity.BOTTOM);
        int maxBarPx = dp(68);
        for (int i = 0; i < dayList.size(); i++) {
            DaySummary day = dayList.get(i);
            LinearLayout col = vertical();
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            int due = day.summary.getEligibleDue();
            int taken = day.summary.getTaken();
            int missed = day.summary.getMarkedNotTaken();

            FrameLayout track = new FrameLayout(this);
            track.setBackground(round(ui.softSage, 8));
            int fillPx = due > 0 ? Math.max(taken > 0 ? dp(8) : 0, Math.round(maxBarPx * (taken / (float) due))) : 0;
            if (fillPx > 0) {
                View fill = new View(this);
                fill.setBackground(round(ui.success, 8));
                track.addView(fill, new FrameLayout.LayoutParams(-1, fillPx, Gravity.BOTTOM));
            } else if (missed > 0) {
                View missMark = new View(this);
                missMark.setBackground(round(ui.error, 4));
                track.addView(missMark, new FrameLayout.LayoutParams(-1, dp(6), Gravity.BOTTOM));
            }
            col.addView(track, new LinearLayout.LayoutParams(dp(compact30Day ? 12 : 18), maxBarPx));

            if (!compact30Day) {
                TextView ratio = text(due == 0 ? "—" : taken + "/" + due, 11, due == 0 ? ui.textMuted : ui.textSecondary, false);
                ratio.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(6);
                col.addView(ratio, rlp);
                TextView dayLbl = text(day.day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())), 12, ui.textPrimary, true);
                dayLbl.setGravity(Gravity.CENTER);
                col.addView(dayLbl, matchWrap());
            } else {
                boolean showMarker = (i == 0 || i == dayList.size() - 1 || i % 5 == 0);
                String marker = showMarker ? String.valueOf(day.day.getDayOfMonth()) : "";
                TextView dayNum = text(marker, 10, i == dayList.size() - 1 ? ui.forestGreen : ui.textMuted, i == dayList.size() - 1);
                dayNum.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
                dlp.topMargin = dp(4);
                col.addView(dayNum, dlp);
            }

            col.setFocusable(true);
            col.setClickable(true);
            col.setContentDescription(day.day.format(DATE) + ", " + taken + " of " + due + " taken. Tap to open calendar.");
            col.setOnClickListener(v -> openCalendar(day.day, "insights"));
            if (compact30Day) {
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(24), -2);
                barsRow.addView(col, clp);
            } else {
                barsRow.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            }
        }
        if (compact30Day) {
            android.widget.HorizontalScrollView hScroll = new android.widget.HorizontalScrollView(this);
            hScroll.setHorizontalScrollBarEnabled(true);
            hScroll.addView(barsRow);
            add(chartCard, hScroll, 0, dp(8));
        } else {
            add(chartCard, barsRow, 0, dp(8));
        }
        add(chartCard, text("Green fill shows Taken ratio; coral mark shows Not taken only. Tap any day to open the calendar.", 12, ui.textMuted, false), 0, dp(2));
    }

    private void addMedicationBreakdownSection(LinearLayout page, List<MedicationAdherenceBreakdown> breakdowns) {
        if (breakdowns == null || breakdowns.isEmpty()) {
            infoCard(page, "No medication data", "No medications had eligible scheduled doses in this period.");
            return;
        }
        for (MedicationAdherenceBreakdown item : breakdowns) {
            AdherenceSummary s = item.getSummary();
            LinearLayout card = whiteCard(page);
            LinearLayout head = horizontal();
            LinearLayout titleCol = vertical();
            titleCol.addView(text(item.getMedicationName(), 17, ui.deepForest, true));
            titleCol.addView(text(value(item.getDosage()) + " · " + value(item.getDosageForm()), 13, ui.textSecondary, false));
            head.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1));

            String adhLabel = s.reportedTakingRatePercent().isPresent()
                    ? String.format(Locale.getDefault(), "%.0f%% adherence", s.reportedTakingRatePercent().getAsDouble())
                    : "No outcomes";
            int pillBg = !s.reportedTakingRatePercent().isPresent() ? ui.neutralSurface
                    : (s.reportedTakingRatePercent().getAsDouble() >= 80.0 ? ui.mint : ui.warningSurface);
            int pillFg = !s.reportedTakingRatePercent().isPresent() ? ui.textSecondary : ui.deepForest;
            statusPill(head, adhLabel, pillBg, pillFg);
            add(card, head, 0, dp(10));

            adherenceProgressBar(card, s);

            String covText = s.recordingCoveragePercent().isPresent()
                    ? String.format(Locale.getDefault(), "%.0f%% coverage", s.recordingCoveragePercent().getAsDouble())
                    : "0% coverage";
            add(card, text("Eligible: " + s.getEligibleDue()
                            + " · Taken: " + s.getTaken()
                            + " · Not taken: " + s.getMarkedNotTaken()
                            + " · Not recorded: " + s.getUnconfirmed(),
                    13, ui.textPrimary, false), 0, dp(4));
            add(card, text("Recording coverage: " + covText, 12, ui.textSecondary, false), 0, dp(2));

            card.setFocusable(true);
            card.setClickable(true);
            card.setContentDescription(item.getMedicationName() + ", " + adhLabel + ", " + covText);
            card.setOnClickListener(v -> {
                selectedMedicationId = item.getMedicationId();
                detailsReturnScreen = "insights";
                screen = "details";
                render();
            });
        }
    }

    private void addInsightsSection(LinearLayout page, List<AdherenceReportInsight> insights) {
        for (AdherenceReportInsight insight : insights) {
            LinearLayout card = whiteCard(page);
            int bg = insight.getTone() == AdherenceReportInsight.Tone.POSITIVE ? ui.softSage
                    : (insight.getTone() == AdherenceReportInsight.Tone.ATTENTION ? ui.warningSurface : ui.cream);
            card.setBackground(round(bg, 18));
            add(card, text(insight.getTitle(), 15, ui.deepForest, true), 0, dp(4));
            add(card, text(insight.getDetail(), 14, ui.textSecondary, false), 0, 0);
        }
    }

    private void addMetricTransparencyCard(LinearLayout page) {
        infoCard(page, "How these metrics work",
                "Recording Coverage = (Taken + Not Taken) / Eligible Doses × 100\n"
                        + "Recorded Adherence = Taken / (Taken + Not Taken) × 100\n\n"
                        + "Not recorded doses are never classified as missed or assumed to have been taken.");
    }

    private void chooseAdherenceReportPdf(boolean is30) {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        intent.putExtra(Intent.EXTRA_TITLE, is30 ? "MEDORA_adherence_report_30d.pdf" : "MEDORA_adherence_report_7d.pdf");
        try {
            startActivityForResult(intent, REQUEST_EXPORT_ADHERENCE_PDF);
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "A document picker is not available on this device.", Toast.LENGTH_LONG).show();
        }
    }

    private void openCalendar(LocalDate date, String returnTo) {
        calendarReturnScreen = returnTo;
        selectedCalendarDate = date == null ? LocalDate.now() : date;
        screen = "calendar";
        loadCalendarDate(selectedCalendarDate);
    }

    private void loadCalendarDate(LocalDate date) {
        selectedCalendarDate = date;
        calendarLoading = true;
        render();
        runIo(() -> {
            long now = System.currentTimeMillis();
            ZoneId zone = ZoneId.systemDefault();
            RoomCalendarRepository repo = new RoomCalendarRepository(dao);
            RoomCalendarRepository.DayTimeline timeline = repo.loadDay(date, zone, now);
            LocalDate weekStart = date.with(java.time.DayOfWeek.MONDAY);
            Map<LocalDate, MedicationCalendarBuilder.DaySummary> week = repo.loadWeekSummaries(weekStart, zone, now);
            postUi(() -> {
                if (!date.equals(selectedCalendarDate)) return;
                calendarDayTimeline = timeline;
                calendarWeekSummaries = week;
                calendarLoading = false;
                if ("calendar".equals(screen)) render();
            });
        });
    }

    private void pickCalendarDate() {
        LocalDate initial = selectedCalendarDate == null ? LocalDate.now() : selectedCalendarDate;
        new DatePickerDialog(this, (picker, year, month, day) -> {
            loadCalendarDate(LocalDate.of(year, month + 1, day));
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    private void showCalendar() {
        LocalDate selected = selectedCalendarDate == null ? LocalDate.now() : selectedCalendarDate;
        LocalDate today = LocalDate.now();
        String backLabel = "medicines".equals(calendarReturnScreen) ? "‹  Back to medicines"
                : "insights".equals(calendarReturnScreen) ? "‹  Back to insights"
                : "‹  Back to home";

        LinearLayout page = beginScreen("DAILY TIMELINE", "Medication calendar", selected.format(DATE));
        actionButton(page, backLabel, false, () -> { screen = calendarReturnScreen; render(); });

        LinearLayout navCard = whiteCard(page);
        LinearLayout topControls = horizontal();
        TextView prevWeekBtn = text("‹ Prev", 14, ui.forestGreen, true);
        prevWeekBtn.setGravity(Gravity.CENTER);
        prevWeekBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        prevWeekBtn.setMinHeight(dp(48));
        prevWeekBtn.setBackground(round(ui.softSage, 14));
        prevWeekBtn.setFocusable(true);
        prevWeekBtn.setClickable(true);
        prevWeekBtn.setContentDescription("Previous week");
        prevWeekBtn.setOnClickListener(v -> loadCalendarDate(selected.minusWeeks(1)));

        boolean isToday = selected.equals(today);
        TextView todayBtn = text(isToday ? "Today" : "Jump to today", 14, isToday ? ui.deepForest : ui.surface, true);
        todayBtn.setGravity(Gravity.CENTER);
        todayBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        todayBtn.setMinHeight(dp(48));
        todayBtn.setBackground(round(isToday ? ui.mint : ui.forestGreen, 14));
        todayBtn.setFocusable(true);
        todayBtn.setClickable(true);
        todayBtn.setContentDescription(isToday ? "Selected date is today" : "Jump to today");
        todayBtn.setOnClickListener(v -> {
            if (!isToday) loadCalendarDate(today);
        });

        TextView nextWeekBtn = text("Next ›", 14, ui.forestGreen, true);
        nextWeekBtn.setGravity(Gravity.CENTER);
        nextWeekBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        nextWeekBtn.setMinHeight(dp(48));
        nextWeekBtn.setBackground(round(ui.softSage, 14));
        nextWeekBtn.setFocusable(true);
        nextWeekBtn.setClickable(true);
        nextWeekBtn.setContentDescription("Next week");
        nextWeekBtn.setOnClickListener(v -> loadCalendarDate(selected.plusWeeks(1)));

        topControls.addView(prevWeekBtn, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, dp(48), 1.3f);
        tLp.leftMargin = dp(6);
        tLp.rightMargin = dp(6);
        topControls.addView(todayBtn, tLp);
        topControls.addView(nextWeekBtn, new LinearLayout.LayoutParams(0, dp(48), 1));
        add(navCard, topControls, 0, dp(12));

        LocalDate weekStart = selected.with(java.time.DayOfWeek.MONDAY);
        LinearLayout weekRow = horizontal();
        for (int i = 0; i < 7; i++) {
            LocalDate day = weekStart.plusDays(i);
            boolean isSelected = day.equals(selected);
            boolean dayIsToday = day.equals(today);
            MedicationCalendarBuilder.DaySummary daySum = calendarWeekSummaries.get(day);

            LinearLayout cell = vertical();
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(2), dp(8), dp(2), dp(8));
            cell.setMinimumHeight(dp(64));
            if (isSelected) {
                cell.setBackground(round(ui.forestGreen, 14));
            } else if (dayIsToday) {
                cell.setBackground(ui.roundedBorder(ui.softSage, ui.forestGreen, 1, 14));
            } else {
                cell.setBackground(round(ui.cream, 14));
            }

            TextView dow = text(day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())),
                    11, isSelected ? ui.surface : ui.textSecondary, isSelected || dayIsToday);
            dow.setGravity(Gravity.CENTER);
            TextView dom = text(String.valueOf(day.getDayOfMonth()),
                    15, isSelected ? ui.surface : ui.deepForest, true);
            dom.setGravity(Gravity.CENTER);
            cell.addView(dow);
            cell.addView(dom);

            View dot = new View(this);
            int dotColor = android.graphics.Color.TRANSPARENT;
            if (daySum != null && daySum.getTotal() > 0) {
                if (isSelected) dotColor = ui.mint;
                else if (daySum.getPastUnconfirmed() > 0 || daySum.getMarkedNotTaken() > 0) dotColor = ui.warning;
                else if (daySum.getTaken() > 0 && daySum.getUpcoming() == 0) dotColor = ui.success;
                else dotColor = ui.forestGreen;
            }
            dot.setBackground(circle(dotColor));
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(6), dp(6));
            dotLp.topMargin = dp(4);
            cell.addView(dot, dotLp);

            cell.setFocusable(true);
            cell.setClickable(true);
            String desc = day.format(DATE) + (dayIsToday ? ", today" : "") + (isSelected ? ", selected" : "")
                    + (daySum != null && daySum.getTotal() > 0 ? ", " + daySum.getTotal() + " scheduled" : ", no doses");
            cell.setContentDescription(desc);
            cell.setOnClickListener(v -> loadCalendarDate(day));

            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) cellLp.leftMargin = dp(4);
            weekRow.addView(cell, cellLp);
        }
        add(navCard, weekRow, 0, dp(12));

        LinearLayout dayStepRow = horizontal();
        Button prevDay = baseButton("‹ Previous day", false);
        prevDay.setOnClickListener(v -> loadCalendarDate(selected.minusDays(1)));
        Button nextDay = baseButton("Next day ›", false);
        nextDay.setOnClickListener(v -> loadCalendarDate(selected.plusDays(1)));
        dayStepRow.addView(prevDay, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams ndLp = new LinearLayout.LayoutParams(0, dp(48), 1);
        ndLp.leftMargin = dp(8);
        dayStepRow.addView(nextDay, ndLp);
        add(navCard, dayStepRow, 0, dp(8));
        actionButton(navCard, "Choose any date", false, this::pickCalendarDate);

        RoomCalendarRepository.DayTimeline timeline = calendarDayTimeline;
        if (calendarLoading && (timeline == null || !selected.equals(timeline.date))) {
            infoCard(page, "Loading schedule", "Reading scheduled doses and recorded outcomes for " + selected.format(DATE) + ".");
            return;
        }

        List<CalendarTimelineItem> items = timeline == null ? Collections.emptyList() : timeline.items;
        MedicationCalendarBuilder.DaySummary sum = timeline == null
                ? new MedicationCalendarBuilder.DaySummary(0, 0, 0, 0) : timeline.summary;

        LinearLayout summaryCard = whiteCard(page);
        LinearLayout sumHead = horizontal();
        String relLabel = selected.equals(today) ? "TODAY"
                : selected.isBefore(today) ? "PAST DATE" : "UPCOMING DATE";
        sumHead.addView(text(relLabel, 12, ui.forestGreen, true), new LinearLayout.LayoutParams(0, -2, 1));
        sumHead.addView(text(sum.getTotal() + (sum.getTotal() == 1 ? " dose" : " doses"), 13, ui.textSecondary, true));
        add(summaryCard, sumHead, 0, dp(8));

        if (sum.getTotal() == 0) {
            add(summaryCard, text("No medication doses scheduled for this date.", 15, ui.textPrimary, true), 0, dp(4));
            String emptyHint = snapshot.medications.isEmpty()
                    ? "Add a medicine from the Medicines tab to see its daily schedule here."
                    : (snapshot.activeCount == 0 && snapshot.pausedCount > 0
                        ? "All active medicines are currently paused, or no schedules applied on this date."
                        : "No active schedule fell on this date.");
            add(summaryCard, text(emptyHint, 13, ui.textSecondary, false), 0, dp(4));
            if (snapshot.medications.isEmpty()) {
                actionButton(summaryCard, "Add a medicine", true, () -> openForm(null));
            }
            return;
        }

        LinearLayout pills = horizontal();
        boolean hasPill = false;
        if (sum.getTaken() > 0) {
            statusPill(pills, "Taken " + sum.getTaken(), ui.takenSurface, ui.deepForest);
            hasPill = true;
        }
        if (sum.getMarkedNotTaken() > 0) {
            if (hasPill) pills.addView(new View(this), new LinearLayout.LayoutParams(dp(6), 1));
            statusPill(pills, "Did not take " + sum.getMarkedNotTaken(), ui.missedSurface, ui.textPrimary);
            hasPill = true;
        }
        if (sum.getPastUnconfirmed() > 0) {
            if (hasPill) pills.addView(new View(this), new LinearLayout.LayoutParams(dp(6), 1));
            statusPill(pills, "Not recorded " + sum.getPastUnconfirmed(), ui.neutralSurface, ui.textSecondary);
            hasPill = true;
        }
        if (sum.getUpcoming() > 0) {
            if (hasPill) pills.addView(new View(this), new LinearLayout.LayoutParams(dp(6), 1));
            statusPill(pills, "Upcoming " + sum.getUpcoming(), ui.softSage, ui.forestGreen);
        }
        add(summaryCard, pills, 0, dp(2));

        List<CalendarTimelineItem> pastOrDue = new ArrayList<>();
        List<CalendarTimelineItem> upcoming = new ArrayList<>();
        for (CalendarTimelineItem item : items) {
            if (item.isUpcoming() && item.getStatus() == DoseStatus.UNCONFIRMED) upcoming.add(item);
            else pastOrDue.add(item);
        }

        if (!pastOrDue.isEmpty()) {
            sectionHeading(page, selected.equals(today) ? "EARLIER / DUE TODAY" : "SCHEDULED DOSES",
                    pastOrDue.size() + " scheduled");
            for (CalendarTimelineItem item : pastOrDue) {
                addCalendarDoseCard(page, item, timeline);
            }
        }
        if (!upcoming.isEmpty()) {
            sectionHeading(page, "UPCOMING", upcoming.size() + " scheduled");
            for (CalendarTimelineItem item : upcoming) {
                addCalendarDoseCard(page, item, timeline);
            }
        }
    }

    private void addCalendarDoseCard(LinearLayout page, CalendarTimelineItem item,
                                     @Nullable RoomCalendarRepository.DayTimeline timeline) {
        MedicationEntity med = findMedication(item.getMedicationId());
        if (med == null) return;
        boolean upcoming = item.isUpcoming() && item.getStatus() == DoseStatus.UNCONFIRMED;
        boolean dueNowUnconfirmed = !upcoming && item.getStatus() == DoseStatus.UNCONFIRMED;

        LinearLayout card = whiteCard(page);
        if (upcoming) {
            card.setBackground(ui.roundedBorder(ui.surface, ui.divider, 1, 18));
        } else if (dueNowUnconfirmed) {
            card.setBackground(ui.roundedBorder(ui.surface, ui.warning, 1, 18));
        }

        LinearLayout top = horizontal();
        LinearLayout timeBadge = horizontal();
        timeBadge.setPadding(dp(10), dp(6), dp(12), dp(6));
        timeBadge.setBackground(ui.rounded(upcoming ? ui.softSage : (dueNowUnconfirmed ? ui.warningSurface : ui.mint), 14));
        android.widget.ImageView clockIcon = new android.widget.ImageView(this);
        clockIcon.setImageResource(R.drawable.ic_clock);
        clockIcon.setColorFilter(upcoming ? ui.forestGreen : ui.deepForest);
        timeBadge.addView(clockIcon, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView timeTxt = text(timeAt(item.getScheduledAt().toEpochMilli()).format(TIME), 13,
                upcoming ? ui.forestGreen : ui.deepForest, true);
        timeTxt.setPadding(dp(6), 0, 0, 0);
        timeBadge.addView(timeTxt);
        top.addView(timeBadge, new LinearLayout.LayoutParams(-2, -2));

        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (upcoming) {
            statusPill(top, "Upcoming", ui.softSage, ui.forestGreen);
        } else {
            String rawStatus = item.getStatus().name();
            statusPill(top, statusLabel(rawStatus), statusBgColor(rawStatus), statusFgColor(rawStatus));
        }
        add(card, top, 0, dp(10));

        add(card, text(med.name, 18, ui.textPrimary, true), 0, dp(2));
        add(card, text(value(med.dosage) + " · " + value(med.dosageForm), 14, ui.textSecondary, false), 0, dp(6));

        if (item.getRecordedAt() != null) {
            add(card, text("Recorded at " + timeAt(item.getRecordedAt().toEpochMilli()).format(TIME), 12, ui.textMuted, false), 0, dp(4));
        } else if (!item.isMaterialized()) {
            add(card, text("Scheduled ahead · outcome can be recorded on this date", 12, ui.textMuted, false), 0, dp(4));
        } else if (dueNowUnconfirmed) {
            add(card, text("Tap to record whether you took this dose", 12, ui.forestGreen, true), 0, dp(4));
        }

        boolean canOpenRecord = item.isMaterialized() && timeline != null
                && timeline.entitiesByOccurrenceId.containsKey(item.getOccurrenceId());
        card.setFocusable(true);
        card.setClickable(true);
        String statusText = upcoming ? "Upcoming" : statusLabel(item.getStatus().name());
        card.setContentDescription(med.name + " at " + timeAt(item.getScheduledAt().toEpochMilli()).format(TIME) + ", " + statusText);
        card.setOnClickListener(v -> {
            if (canOpenRecord) {
                selectedOccurrenceId = item.getOccurrenceId();
                recordReturnScreen = "calendar";
                screen = "record";
                render();
            } else {
                selectedMedicationId = med.medicationId;
                detailsReturnScreen = "calendar";
                screen = "details";
                render();
            }
        });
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

    @Nullable
    private RoomStockRepository.StockSummary stockSummary(MedicationEntity med) {
        return med == null ? null : snapshot.stockSummaries.get(med.medicationId);
    }

    private boolean isLowStock(MedicationEntity med) {
        RoomStockRepository.StockSummary summary = stockSummary(med);
        if (summary != null) return summary.prediction.needsAttention();
        Integer current = currentStock(med);
        return current != null && med.lowStockThreshold != null && current <= med.lowStockThreshold;
    }

    private Integer currentStock(MedicationEntity med) {
        RoomStockRepository.StockSummary summary = stockSummary(med);
        if (summary != null && summary.currentRemaining != null) return summary.currentRemaining;
        return snapshot.stockRemaining.containsKey(med.medicationId)
                ? snapshot.stockRemaining.get(med.medicationId) : med.stockCount;
    }

    private String stockUnit(MedicationEntity med) {
        return med.stockUnitLabel == null || med.stockUnitLabel.trim().isEmpty()
                ? stockUnit(med.dosageForm) : med.stockUnitLabel;
    }

    private int stockUrgencyRank(MedicationEntity med) {
        RoomStockRepository.StockSummary summary = stockSummary(med);
        if (summary == null || summary.currentRemaining == null) return 5;
        switch (summary.prediction.getLevel()) {
            case DEPLETED: return 0;
            case CRITICAL: return 1;
            case LOW: return 2;
            case SUFFICIENT: return 3;
            case COVERED_THROUGH_END_DATE: return 4;
            default: return 5;
        }
    }

    private String stockLevelLabel(RefillPrediction.StockLevel level) {
        switch (level) {
            case DEPLETED: return "Out of stock";
            case CRITICAL: return "Critical";
            case LOW: return "Running low";
            case COVERED_THROUGH_END_DATE: return "Covered";
            case SUFFICIENT: return "Sufficient";
            default: return "Count only";
        }
    }

    private int stockLevelBg(RefillPrediction.StockLevel level) {
        switch (level) {
            case DEPLETED:
            case CRITICAL: return ui.missedSurface;
            case LOW: return ui.warningSurface;
            case COVERED_THROUGH_END_DATE:
            case SUFFICIENT: return ui.mint;
            default: return ui.neutralSurface;
        }
    }

    private int stockLevelFg(RefillPrediction.StockLevel level) {
        switch (level) {
            case DEPLETED:
            case CRITICAL: return ui.error;
            case LOW: return ui.deepForest;
            case COVERED_THROUGH_END_DATE:
            case SUFFICIENT: return ui.deepForest;
            default: return ui.textSecondary;
        }
    }

    private String stockPrimaryLine(MedicationEntity med, @Nullable RoomStockRepository.StockSummary summary) {
        Integer remaining = currentStock(med);
        if (remaining == null) return "No stock estimate entered";
        boolean estimated = summary != null ? summary.estimatedFromDoses : snapshot.stockRemaining.containsKey(med.medicationId);
        return (estimated ? "Estimated remainder: " : "Stock count: ") + remaining + " " + stockUnit(med);
    }

    @Nullable
    private String stockPredictionLine(MedicationEntity med, @Nullable RefillPrediction prediction) {
        if (prediction == null) return null;
        if (prediction.isCoveredThroughEndDate() && prediction.getCourseEndDate() != null) {
            return "Supply covers through end date (" + prediction.getCourseEndDate()
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())) + ")";
        }
        if (med.paused) return "Schedule is paused · daily usage countdown is paused";
        if (prediction.getLevel() == RefillPrediction.StockLevel.NO_ESTIMATE) {
            return "Add units per scheduled dose to predict days left";
        }
        if (prediction.getEstimatedDaysRemaining() != null && prediction.getPredictedRunOutDate() != null) {
            String date = prediction.getPredictedRunOutDate()
                    .format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()));
            return "About " + prediction.getEstimatedDaysRemaining() + " days left · estimated until " + date;
        }
        return null;
    }

    private void stockProgressBar(LinearLayout parent, MedicationEntity med, @Nullable RoomStockRepository.StockSummary summary) {
        Integer remaining = currentStock(med);
        if (remaining == null) return;
        int baseline = med.stockCount == null ? Math.max(1, remaining) : Math.max(1, Math.max(med.stockCount, remaining));
        int pct = remaining <= 0 ? 0 : Math.max(4, Math.min(100, Math.round(100f * remaining / baseline)));
        RefillPrediction.StockLevel level = summary == null ? RefillPrediction.StockLevel.NO_ESTIMATE : summary.prediction.getLevel();
        int fillColor = (level == RefillPrediction.StockLevel.DEPLETED || level == RefillPrediction.StockLevel.CRITICAL)
                ? ui.error
                : (level == RefillPrediction.StockLevel.LOW ? ui.warning : ui.success);

        FrameLayout track = new FrameLayout(this);
        track.setBackground(ui.roundedBorder(ui.softSage, ui.divider, 1, 8));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(-1, dp(10));
        trackParams.bottomMargin = dp(10);
        if (pct > 0) {
            LinearLayout row = horizontal();
            View fill = new View(this);
            fill.setBackground(ui.rounded(fillColor, 8));
            row.addView(fill, new LinearLayout.LayoutParams(0, dp(10), pct));
            if (pct < 100) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(10), 100 - pct));
            }
            track.addView(row, new FrameLayout.LayoutParams(-1, -1));
        }
        parent.addView(track, trackParams);
    }

    private void addLowStockNotices(LinearLayout page) {
        List<MedicationEntity> lowMeds = new ArrayList<>();
        boolean anyCritical = false;
        for (MedicationEntity med : snapshot.medications) {
            if (!med.archived && isLowStock(med)) {
                lowMeds.add(med);
                RoomStockRepository.StockSummary s = stockSummary(med);
                if (s != null && (s.prediction.getLevel() == RefillPrediction.StockLevel.DEPLETED
                        || s.prediction.getLevel() == RefillPrediction.StockLevel.CRITICAL)) {
                    anyCritical = true;
                }
            }
        }
        if (lowMeds.isEmpty()) return;
        lowMeds.sort((a, b) -> Integer.compare(stockUrgencyRank(a), stockUrgencyRank(b)));

        LinearLayout notice = whiteCard(page);
        notice.setBackground(round(anyCritical ? ui.missedSurface : ui.warningSurface, 18));
        add(notice, text(lowMeds.size() == 1 ? "Stock & refill notice" : "Stock & refill notices", 16, ui.deepForest, true), 0, dp(4));
        if (!simpleView) {
            add(notice, text("Based on your entered stock and reported Taken doses. Check your supply directly before refilling.", 13, ui.textSecondary, false), 0, dp(10));
        }
        for (int i = 0; i < lowMeds.size(); i++) {
            MedicationEntity med = lowMeds.get(i);
            RoomStockRepository.StockSummary summary = stockSummary(med);
            RefillPrediction prediction = summary == null ? null : summary.prediction;
            if (i > 0) addHairline(notice);

            LinearLayout header = horizontal();
            header.addView(text(med.name, 16, ui.textPrimary, true), new LinearLayout.LayoutParams(0, -2, 1));
            if (prediction != null) {
                statusPill(header, stockLevelLabel(prediction.getLevel()),
                        stockLevelBg(prediction.getLevel()), stockLevelFg(prediction.getLevel()));
            }
            add(notice, header, 0, dp(4));

            StringBuilder desc = new StringBuilder();
            desc.append(Math.max(0, currentStock(med) == null ? 0 : currentStock(med))).append(" ").append(stockUnit(med)).append(" left");
            if (prediction != null && prediction.getEstimatedDaysRemaining() != null && prediction.getPredictedRunOutDate() != null) {
                desc.append(" · ~").append(prediction.getEstimatedDaysRemaining()).append(" days (until ")
                        .append(prediction.getPredictedRunOutDate().format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())))
                        .append(")");
            }
            add(notice, text(desc.toString(), 14, ui.textSecondary, false), 0, dp(8));

            LinearLayout btnRow = horizontal();
            Button refillBtn = baseButton("Log refill", true);
            refillBtn.setOnClickListener(v -> promptAddRefill(med));
            Button detailsBtn = baseButton("Details", false);
            detailsBtn.setOnClickListener(v -> {
                selectedMedicationId = med.medicationId;
                detailsReturnScreen = "home";
                screen = "details";
                render();
            });
            btnRow.addView(refillBtn, new LinearLayout.LayoutParams(0, dp(48), 1));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(48), 1);
            dlp.leftMargin = dp(8);
            btnRow.addView(detailsBtn, dlp);
            add(notice, btnRow, 0, dp(4));
        }
    }

    private void weeklyTable(LinearLayout page) {
        LinearLayout table = whiteCard(page);
        LinearLayout header = horizontal();
        header.addView(text("Day", 13, ui.textSecondary, true), new LinearLayout.LayoutParams(0, -2, 1.2f));
        header.addView(text("Taken", 13, ui.textSecondary, true), new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(text("Did not take", 13, ui.textSecondary, true), new LinearLayout.LayoutParams(0, -2, 1.2f));
        header.addView(text("Not recorded", 13, ui.textSecondary, true), new LinearLayout.LayoutParams(0, -2, 1.25f));
        add(table, header, 0, dp(8));
        for (DaySummary day : snapshot.days) {
            LinearLayout row = horizontal();
            row.setPadding(dp(8), dp(8), dp(8), dp(8));
            if (day.day.getDayOfWeek().getValue() % 2 == 1) row.setBackground(round(ui.cream, 10));
            row.addView(text(day.day.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())), 14, ui.textPrimary, false), new LinearLayout.LayoutParams(0, -2, 1.2f));
            row.addView(text(String.valueOf(day.summary.getTaken()), 14, ui.success, true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(text(String.valueOf(day.summary.getMarkedNotTaken()), 14, ui.error, false), new LinearLayout.LayoutParams(0, -2, 1.2f));
            row.addView(text(String.valueOf(day.summary.getUnconfirmed()), 14, ui.neutral, false), new LinearLayout.LayoutParams(0, -2, 1.25f));
            add(table, row, 0, dp(2));
        }
        add(table, text("Daily rows include only eligible scheduled doses whose scheduled time has passed.", 12, ui.textMuted, false), 0, dp(8));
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
        add(simpleCard, text("Simple View", 18, ui.deepForest, true), 0, dp(4));
        add(simpleCard, text("Show fewer sections on Home, Medicines, and Insights.", 14, ui.textSecondary, false), 0, dp(8));
        LinearLayout simpleRow = horizontal();
        simpleRow.addView(text("Use Simple View", 15, ui.textPrimary, true), new LinearLayout.LayoutParams(0, -2, 1));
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
            uiPrefs().edit().putBoolean("simple_view", checked).apply();
            render();
        });
        actionButton(page, "Review stock", false, () -> { stockReturnScreen = "profile"; screen = "stock"; render(); });
        int pendingInvites = caregiverOverview == null ? 0 : caregiverOverview.incomingInvitations.size();
        if (accountUser.isEmailVerified() && caregiverOverview == null && !caregiverLoading) {
            refreshCaregiverOverviewQuietly();
        }
        infoCard(page, "Caregiver Connect", pendingInvites > 0
                ? "You have " + pendingInvites + (pendingInvites == 1 ? " pending caregiver invitation" : " pending caregiver invitations")
                        + " waiting for your response inside MEDORA."
                : "Share a read-only weekly adherence summary with a trusted caregiver using verified accounts, or accept in-app invitations from patients.");
        actionButton(page, pendingInvites > 0
                ? "Caregiver Connect (" + pendingInvites + " pending)"
                : "Caregiver Connect", true, this::openCaregiverConnect);
        actionButton(page, "Preview weekly summary", false, () -> { screen = "caregiver-preview"; render(); });
        AlarmManager alarmManager = (AlarmManager) getSystemService(ALARM_SERVICE);
        boolean exact = Build.VERSION.SDK_INT < 31 || (alarmManager != null && alarmManager.canScheduleExactAlarms());
        android.app.NotificationManager notificationManager = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        boolean notifications = notificationManager == null || notificationManager.areNotificationsEnabled();
        infoCard(page, "Reminders", ReminderStatusMessage.forPermissions(exact, notifications));
        infoCard(page, "Your privacy", "Your dose records stay on this device unless you link a verified Firebase account. Caregiver access is strictly opt-in, UID-verified, and limited to your weekly adherence summary.");
        actionButton(page, "Archived medicines", false, () -> { screen = "archived"; render(); });
    }

    private FirebaseAuthRepository authRepository() {
        if (firebaseAuthRepository == null) firebaseAuthRepository = new FirebaseAuthRepository(getApplicationContext());
        return firebaseAuthRepository;
    }

    private FirestoreSyncRepository firestoreSyncRepository() {
        if (firestoreSyncRepository == null || !activeUid.equals(firestoreSyncRepository.accountUid())) {
            firestoreSyncRepository = new FirestoreSyncRepository(getApplicationContext(), activeUid);
        }
        return firestoreSyncRepository;
    }

    private CaregiverConnectRepository caregiverConnectRepository() {
        if (caregiverConnectRepository == null) caregiverConnectRepository = new CaregiverConnectRepository();
        return caregiverConnectRepository;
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
        add(page, text("Signed in as " + value(user.getEmail()), 17, ui.textPrimary, true), 0, dp(10));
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
            actionButton(page, "Resend verification email", true, () -> auth.resendVerification((ok, message) ->
                    postUi(() -> { accountNotice = message; render(); })));
            actionButton(page, "I verified my email · Check status", false, () -> auth.refreshVerification((ok, message) ->
                    postUi(() -> { accountNotice = message; render(); })));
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
        if (cloudSyncInProgress || !isUiActive()) return;
        cloudSyncInProgress = true;
        accountNotice = "Syncing your MEDORA data. Your on-device copy remains available.";
        if ("account".equals(screen)) render();
        FirestoreSyncRepository repository = firestoreSyncRepository();
        runIo(() -> {
            FirestoreSyncRepository.Result result = repository.sync(user, dao, allowFirstLink);
            if (result.state == FirestoreSyncRepository.State.SYNCED) {
                publishWeeklySummarySnapshot(user);
            }
            postUi(() -> {
                cloudSyncInProgress = false;
                accountNotice = result.message;
                refreshData(false);
            });
        });
    }

    private void syncCloudIfLinked() {
        if (cloudSyncInProgress || !isUiActive()) return;
        FirebaseUser user = authRepository().currentUser();
        if (user == null || !user.isEmailVerified()) return;
        FirestoreSyncRepository repository = firestoreSyncRepository();
        if (!repository.isConfigured() || !user.getUid().equals(repository.linkedUid())) return;
        cloudSyncInProgress = true;
        runIo(() -> {
            FirestoreSyncRepository.Result result = repository.sync(user, dao, false);
            if (result.state == FirestoreSyncRepository.State.SYNCED) {
                publishWeeklySummarySnapshot(user);
            }
            postUi(() -> {
                cloudSyncInProgress = false;
                accountNotice = result.message;
                if (result.state == FirestoreSyncRepository.State.SYNCED) refreshData(false);
                else if ("account".equals(screen)) render();
            });
        });
    }

    private void publishWeeklySummarySnapshot(@Nullable FirebaseUser user) {
        if (user == null || !user.isEmailVerified()) return;
        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.minusDays(6);
        ZoneId zone = ZoneId.systemDefault();
        Instant nowInstant = Instant.now();
        RoomDoseOutcomeRepository doseOutcomes = new RoomDoseOutcomeRepository(dao);
        AdherenceSummary summary = doseOutcomes.summarize(
                weekStart.atStartOfDay(zone).toInstant(),
                today.plusDays(1).atStartOfDay(zone).toInstant(),
                nowInstant);
        List<CaregiverConnectRepository.DayTrendPoint> trend = new ArrayList<>();
        DateTimeFormatter dayFmt = DateTimeFormatter.ofPattern("EEE", Locale.getDefault());
        for (int offset = 6; offset >= 0; offset--) {
            LocalDate d = today.minusDays(offset);
            AdherenceSummary ds = doseOutcomes.summarize(
                    d.atStartOfDay(zone).toInstant(),
                    d.plusDays(1).atStartOfDay(zone).toInstant(),
                    nowInstant);
            trend.add(new CaregiverConnectRepository.DayTrendPoint(d.format(dayFmt), ds.getTaken(), ds.getEligibleDue()));
        }
        caregiverConnectRepository().publishSummaryForActiveConnections(user, summary, trend, weekStart, today);
    }

    private void showHelp() {
        LinearLayout page = beginScreen("HELP AND SUPPORT", "Help", "Simple guidance for using MEDORA.");
        actionButton(page, "Back to Profile", false, () -> { screen = "profile"; render(); });

        LinearLayout recording = whiteCard(page);
        add(recording, text("Record a dose", 18, ui.deepForest, true), 0, dp(6));
        add(recording, text("On Home, choose a scheduled dose and tap Record outcome. Select I took it or I did not take it only to record what happened. Keep not recorded leaves the outcome unknown.",
                15, ui.textPrimary, false), 0, dp(4));

        LinearLayout schedule = whiteCard(page);
        add(schedule, text("Manage your medicine schedule", 18, ui.deepForest, true), 0, dp(6));
        add(schedule, text("Open Medicines to review or edit the details you entered from your prescription. MEDORA does not recommend or change a dose.",
                15, ui.textPrimary, false), 0, dp(4));

        LinearLayout family = whiteCard(page);
        add(family, text("Ask a family member", 18, ui.deepForest, true), 0, dp(6));
        add(family, text("You can ask someone you trust to sit with you while you learn the app. This message contains no medicine names, schedule, or dose history.",
                15, ui.textPrimary, false), 0, dp(10));
        actionButton(family, "Ask a family member to help", true, this::shareHelpRequest);

        LinearLayout medical = whiteCard(page);
        add(medical, text("Questions about your medicine", 18, ui.deepForest, true), 0, dp(6));
        add(medical, text("For questions about taking, changing, or missing a medicine, contact your clinician or pharmacist and follow the instructions they gave you.",
                15, ui.textPrimary, false), 0, dp(4));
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
                + LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())), 13, ui.textSecondary, false), 0, dp(10));
        adherenceProgressBar(summary, snapshot.weekSummary);
        metricPair(summary, snapshot.weekSummary);
        compactSummaryPills(summary, snapshot.weekSummary);
        infoCard(page, "What this means", "These are dose outcomes you reported. They do not verify that medicine was taken. Not recorded remains unknown.");
        infoCard(page, "Privacy", "This preview stays on this device until you choose to share it. It contains weekly totals only, without medicine names or scheduled times.");
        actionButton(page, "Share weekly summary", true, this::shareWeeklySummary);
    }

    private void openCaregiverConnect() {
        caregiverNotice = null;
        screen = "caregiver-connect";
        refreshCaregiverOverview(true);
    }

    private void refreshCaregiverOverviewQuietly() {
        FirebaseUser user = authRepository().currentUser();
        if (user == null || !user.isEmailVerified() || caregiverLoading) return;
        caregiverLoading = true;
        runIo(() -> {
            CaregiverConnectRepository.Overview loaded = caregiverConnectRepository().loadOverview(user);
            postUi(() -> {
                if (loaded.success) caregiverOverview = loaded;
                caregiverLoading = false;
                if ("profile".equals(screen) && loaded.success && !loaded.incomingInvitations.isEmpty()) {
                    render();
                }
            });
        });
    }

    private void refreshCaregiverOverview(boolean publishSummary) {
        FirebaseUser user = authRepository().currentUser();
        if (user == null || !user.isEmailVerified()) {
            caregiverLoading = false;
            render();
            return;
        }
        caregiverLoading = true;
        render();
        runIo(() -> {
            if (publishSummary) publishWeeklySummarySnapshot(user);
            CaregiverConnectRepository.Overview loaded = caregiverConnectRepository().loadOverview(user);
            postUi(() -> {
                caregiverOverview = loaded;
                caregiverLoading = false;
                if (!loaded.success && loaded.message != null && !loaded.message.isEmpty()) {
                    caregiverNotice = loaded.message;
                }
                if ("caregiver-connect".equals(screen)) render();
            });
        });
    }

    private void showCaregiverConnect() {
        LinearLayout page = beginScreen("CAREGIVER CONNECT", "Caregiver Connect",
                "Share a read-only weekly adherence summary with a trusted caregiver, or view patients connected with you.");
        actionButton(page, "‹  Back to profile", false, () -> { screen = "profile"; render(); });

        FirebaseUser user = authRepository().currentUser();
        if (user == null) {
            redirectToAuth(null);
            return;
        }
        if (!caregiverConnectRepository().isConfigured()) {
            infoCard(page, "Firestore unavailable", "Check your Firebase configuration before using Caregiver Connect.");
            return;
        }
        if (!user.isEmailVerified()) {
            infoCard(page, "Verify your email first",
                    "Caregiver Connect requires a verified email address for both patient and caregiver accounts.");
            actionButton(page, "Open Firebase account", true, () -> { screen = "account"; render(); });
            return;
        }

        actionButton(page, caregiverLoading ? "Refreshing connections…" : "Refresh connections", false,
                () -> {
                    caregiverNotice = null;
                    refreshCaregiverOverview(true);
                });

        if (caregiverNotice != null && !caregiverNotice.trim().isEmpty()) {
            infoCard(page, "Caregiver Connect update", caregiverNotice);
        }

        CaregiverConnectRepository.Overview overview = caregiverOverview;
        if (caregiverLoading && overview == null) {
            infoCard(page, "Loading Caregiver Connect", "Checking invitations and active caregiver connections…");
            return;
        }

        boolean hasIncoming = overview != null && !overview.incomingInvitations.isEmpty();
        if (hasIncoming) {
            sectionHeading(page, "PENDING INVITATIONS FOR YOU", null);
            renderIncomingInvitations(page, overview);
        }

        // Section 1: Patient -> Share weekly summary
        sectionHeading(page, "SHARE WITH A CAREGIVER", null);

        if (overview != null && !overview.patientConnections.isEmpty()) {
            for (CaregiverConnectRepository.Connection conn : overview.patientConnections) {
                LinearLayout card = whiteCard(page);
                LinearLayout head = horizontal();
                head.addView(text(conn.caregiverEmail, 16, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
                statusPill(head, "Connected", ui.mint, ui.deepForest);
                add(card, head, 0, dp(6));
                add(card, text("Read-only weekly adherence summary shared. No medication names, dosages, or prescription images are shared.",
                        13, ui.textSecondary, false), 0, dp(10));
                actionButton(card, "Update shared summary now", false, () -> {
                    caregiverLoading = true;
                    caregiverNotice = "Updating shared weekly summary…";
                    render();
                    runIo(() -> {
                        publishWeeklySummarySnapshot(user);
                        CaregiverConnectRepository.Overview next = caregiverConnectRepository().loadOverview(user);
                        postUi(() -> {
                            caregiverLoading = false;
                            caregiverOverview = next;
                            caregiverNotice = "Shared weekly summary updated.";
                            if ("caregiver-connect".equals(screen)) render();
                        });
                    });
                });
                actionButton(card, "Revoke caregiver access", false,
                        () -> confirmRevokePatientAccess(conn, null));
            }
        }

        if (overview != null && !overview.sentInvitations.isEmpty()) {
            LinearLayout sentCard = whiteCard(page);
            add(sentCard, text("Sent invitations", 16, ui.deepForest, true), 0, dp(8));
            for (int i = 0; i < overview.sentInvitations.size(); i++) {
                CaregiverConnectRepository.Invitation inv = overview.sentInvitations.get(i);
                if (i > 0) addHairline(sentCard);
                LinearLayout row = horizontal();
                row.addView(text(inv.caregiverEmail, 14, ui.textPrimary, true), new LinearLayout.LayoutParams(0, -2, 1));
                statusPill(row, inviteStatusLabel(inv.status), inviteStatusBg(inv.status), inviteStatusFg(inv.status));
                add(sentCard, row, 0, dp(4));
                String dateStr = Instant.ofEpochMilli(inv.updatedAtEpochMs > 0 ? inv.updatedAtEpochMs : inv.createdAtEpochMs)
                        .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()));
                add(sentCard, text("Updated " + dateStr, 12, ui.textMuted, false), 0, dp(6));
                if (CaregiverInviteValidator.STATUS_PENDING.equals(inv.status)
                        || CaregiverInviteValidator.STATUS_ACCEPTED.equals(inv.status)) {
                    String actionLbl = CaregiverInviteValidator.STATUS_PENDING.equals(inv.status)
                            ? "Cancel invitation" : "Revoke access";
                    actionButton(sentCard, actionLbl, false, () -> confirmRevokePatientAccess(null, inv));
                }
            }
        }

        LinearLayout inviteCard = whiteCard(page);
        add(inviteCard, text("Invite a caregiver", 17, ui.deepForest, true), 0, dp(6));
        add(inviteCard, text("Enter the verified email of a MEDORA account you trust. No email is sent — the invitation appears directly in their MEDORA app under Profile → Caregiver Connect.",
                13, ui.textSecondary, false), 0, dp(8));
        EditText emailInput = formField(inviteCard, "Caregiver's registered email", "caregiver@example.com",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, caregiverEmailDraft);
        emailInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { caregiverEmailDraft = s.toString(); }
            @Override public void afterTextChanged(Editable s) { }
        });

        LinearLayout consentBox = vertical();
        consentBox.setPadding(dp(12), dp(12), dp(12), dp(12));
        consentBox.setBackground(round(ui.softSage, 14));
        add(consentBox, text("What will be shared", 14, ui.deepForest, true), 0, dp(4));
        add(consentBox, text("Only your 7-day totals (eligible doses, Taken, Did not take, Not recorded, recording coverage, recorded adherence, 7-day bar counts) and your display name. Medication names, schedules, dosages, stock, and prescription photos are never shared.",
                13, ui.textSecondary, false), 0, dp(8));
        Switch consentSwitch = new Switch(this);
        consentSwitch.setText("I confirm sharing my weekly adherence summary");
        consentSwitch.setTextSize(14 * textScale);
        consentSwitch.setMinHeight(dp(48));
        consentSwitch.setChecked(caregiverConsentChecked);
        consentSwitch.setOnCheckedChangeListener((b, checked) -> caregiverConsentChecked = checked);
        consentBox.addView(consentSwitch, matchWrap());
        add(inviteCard, consentBox, 0, dp(10));

        actionButton(inviteCard, "Send invitation", true, () -> {
            String raw = emailInput.getText().toString().trim();
            sendCaregiverInvite(raw, consentSwitch.isChecked());
        });

        // Section 2: Caregiver -> Incoming invitations & connected patients
        sectionHeading(page, "AS A CAREGIVER", null);

        if (!hasIncoming) {
            infoCard(page, "No pending invitations",
                    "In-app caregiver invitations sent to " + value(user.getEmail()) + " will appear here to accept or decline.");
        }

        if (overview != null && !overview.caregiverConnections.isEmpty()) {
            for (CaregiverConnectRepository.Connection conn : overview.caregiverConnections) {
                LinearLayout card = whiteCard(page);
                LinearLayout head = horizontal();
                head.addView(text(conn.patientDisplayName, 17, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
                statusPill(head, "Read-only", ui.mint, ui.deepForest);
                add(card, head, 0, dp(6));
                add(card, text("Connected patient · Weekly adherence summary only.", 13, ui.textSecondary, false), 0, dp(10));
                actionButton(card, "Open caregiver dashboard", true, () -> openCaregiverDashboard(conn));
                actionButton(card, "Disconnect", false, () -> confirmDisconnectCaregiver(conn));
            }
        } else {
            infoCard(page, "No connected patients", "Accept an invitation above to open a patient's read-only weekly summary dashboard.");
        }
    }

    private void renderIncomingInvitations(LinearLayout page, CaregiverConnectRepository.Overview overview) {
        for (CaregiverConnectRepository.Invitation inv : overview.incomingInvitations) {
            LinearLayout card = whiteCard(page);
            LinearLayout head = horizontal();
            head.addView(text(inv.patientDisplayName, 17, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
            statusPill(head, "Pending", ui.warningSurface, ui.deepForest);
            add(card, head, 0, dp(6));
            String fromLine = inv.patientEmail != null && !inv.patientEmail.trim().isEmpty()
                    ? "From " + inv.patientEmail + " · Read-only weekly adherence summary."
                    : "Invited " + inv.caregiverEmail + " to view their read-only weekly adherence summary.";
            add(card, text(fromLine, 13, ui.textSecondary, false), 0, dp(10));
            LinearLayout btnRow = horizontal();
            Button acceptBtn = baseButton("Accept", true);
            acceptBtn.setOnClickListener(v -> respondToCaregiverInvite(inv, true));
            Button declineBtn = baseButton("Decline", false);
            declineBtn.setOnClickListener(v -> respondToCaregiverInvite(inv, false));
            btnRow.addView(acceptBtn, new LinearLayout.LayoutParams(0, dp(48), 1));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(48), 1);
            dlp.leftMargin = dp(8);
            btnRow.addView(declineBtn, dlp);
            add(card, btnRow, 0, 0);
        }
    }

    private void sendCaregiverInvite(String rawEmail, boolean consentConfirmed) {
        FirebaseUser user = authRepository().currentUser();
        if (user == null) { redirectToAuth(null); return; }
        caregiverLoading = true;
        caregiverNotice = null;
        render();
        runIo(() -> {
            CaregiverConnectRepository.OperationResult res = caregiverConnectRepository()
                    .sendInvitation(user, rawEmail, consentConfirmed);
            CaregiverConnectRepository.Overview next = res.success
                    ? caregiverConnectRepository().loadOverview(user) : caregiverOverview;
            postUi(() -> {
                caregiverLoading = false;
                if (res.success) {
                    caregiverEmailDraft = "";
                    caregiverConsentChecked = false;
                    caregiverOverview = next;
                }
                caregiverNotice = res.message;
                if ("caregiver-connect".equals(screen)) render();
            });
        });
    }

    private void respondToCaregiverInvite(CaregiverConnectRepository.Invitation invitation, boolean accept) {
        FirebaseUser user = authRepository().currentUser();
        if (user == null) { redirectToAuth(null); return; }
        caregiverLoading = true;
        caregiverNotice = null;
        render();
        runIo(() -> {
            CaregiverConnectRepository.OperationResult res = caregiverConnectRepository()
                    .respondToInvitation(user, invitation, accept);
            CaregiverConnectRepository.Overview next = caregiverConnectRepository().loadOverview(user);
            postUi(() -> {
                caregiverLoading = false;
                caregiverOverview = next;
                caregiverNotice = res.message;
                if ("caregiver-connect".equals(screen)) render();
            });
        });
    }

    private void confirmRevokePatientAccess(
            @Nullable CaregiverConnectRepository.Connection connection,
            @Nullable CaregiverConnectRepository.Invitation invitation) {
        String targetEmail = connection != null ? connection.caregiverEmail : invitation != null ? invitation.caregiverEmail : "";
        boolean isCancel = connection == null && invitation != null && CaregiverInviteValidator.STATUS_PENDING.equals(invitation.status);
        showDesignDialog(
                isCancel ? "Cancel invitation?" : "Revoke caregiver access?",
                isCancel
                        ? "Cancel the pending invitation to " + targetEmail + "?"
                        : targetEmail + " will immediately lose access to your weekly adherence summary.",
                isCancel ? "Cancel invitation" : "Revoke access",
                "Keep",
                () -> {
                    FirebaseUser user = authRepository().currentUser();
                    if (user == null) { redirectToAuth(null); return; }
                    caregiverLoading = true;
                    render();
                    runIo(() -> {
                        CaregiverConnectRepository.OperationResult res = caregiverConnectRepository()
                                .revokePatientAccess(user, connection, invitation);
                        CaregiverConnectRepository.Overview next = caregiverConnectRepository().loadOverview(user);
                        postUi(() -> {
                            caregiverLoading = false;
                            caregiverOverview = next;
                            caregiverNotice = res.message;
                            if ("caregiver-connect".equals(screen)) render();
                        });
                    });
                },
                null);
    }

    private void confirmDisconnectCaregiver(CaregiverConnectRepository.Connection connection) {
        showDesignDialog(
                "Disconnect from " + connection.patientDisplayName + "?",
                "You will stop seeing this patient's weekly summary unless they invite you again.",
                "Disconnect",
                "Cancel",
                () -> {
                    FirebaseUser user = authRepository().currentUser();
                    if (user == null) { redirectToAuth(null); return; }
                    caregiverLoading = true;
                    render();
                    runIo(() -> {
                        CaregiverConnectRepository.OperationResult res = caregiverConnectRepository()
                                .disconnectAsCaregiver(user, connection);
                        CaregiverConnectRepository.Overview next = caregiverConnectRepository().loadOverview(user);
                        postUi(() -> {
                            caregiverLoading = false;
                            caregiverOverview = next;
                            caregiverNotice = res.message;
                            if ("caregiver-connect".equals(screen)) render();
                        });
                    });
                },
                null);
    }

    private void openCaregiverDashboard(CaregiverConnectRepository.Connection connection) {
        selectedCaregiverConnection = connection;
        caregiverDashboardResult = null;
        caregiverDashboardLoading = true;
        screen = "caregiver-dashboard";
        loadCaregiverDashboardData();
    }

    private void loadCaregiverDashboardData() {
        FirebaseUser user = authRepository().currentUser();
        CaregiverConnectRepository.Connection conn = selectedCaregiverConnection;
        if (user == null || conn == null) {
            caregiverDashboardLoading = false;
            render();
            return;
        }
        caregiverDashboardLoading = true;
        render();
        runIo(() -> {
            CaregiverConnectRepository.DashboardResult res = caregiverConnectRepository().loadPatientSummary(user, conn);
            postUi(() -> {
                caregiverDashboardResult = res;
                caregiverDashboardLoading = false;
                if ("caregiver-dashboard".equals(screen)) render();
            });
        });
    }

    private void showCaregiverDashboard() {
        CaregiverConnectRepository.Connection conn = selectedCaregiverConnection;
        String patientTitle = conn != null ? conn.patientDisplayName : "Patient";
        LinearLayout page = beginScreen("CAREGIVER DASHBOARD", patientTitle,
                "Read-only weekly medication adherence summary.");
        actionButton(page, "‹  Back to Caregiver Connect", false, () -> { screen = "caregiver-connect"; render(); });
        actionButton(page, caregiverDashboardLoading ? "Refreshing summary…" : "Refresh summary", false,
                this::loadCaregiverDashboardData);

        if (caregiverDashboardLoading && caregiverDashboardResult == null) {
            infoCard(page, "Loading summary", "Fetching the latest shared weekly summary…");
            return;
        }

        CaregiverConnectRepository.DashboardResult res = caregiverDashboardResult;
        if (res == null) {
            infoCard(page, "Summary unavailable", "Tap Refresh summary to load the shared weekly summary.");
            return;
        }
        if (res.accessRevoked || !res.success) {
            infoCard(page, res.accessRevoked ? "Access revoked" : "Could not load summary", res.message);
            return;
        }
        CaregiverConnectRepository.SharedSummary s = res.summary;
        if (s == null) {
            infoCard(page, "Waiting for first summary", res.message);
            return;
        }

        LinearLayout summaryCard = whiteCard(page);
        LinearLayout head = horizontal();
        head.addView(text("WEEKLY ADHERENCE SUMMARY", 13, ui.forestGreen, true), new LinearLayout.LayoutParams(0, -2, 1));
        statusPill(head, "Read-only", ui.mint, ui.deepForest);
        add(summaryCard, head, 0, dp(6));

        String periodLabel = s.periodStartIso + " – " + s.periodEndIso;
        try {
            LocalDate start = LocalDate.parse(s.periodStartIso);
            LocalDate end = LocalDate.parse(s.periodEndIso);
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault());
            periodLabel = start.format(DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())) + " – " + end.format(fmt);
        } catch (RuntimeException ignored) { }
        add(summaryCard, text("Reporting period: " + periodLabel, 14, ui.textPrimary, true), 0, dp(10));

        AdherenceSummary adherenceSummary = new AdherenceSummary(s.taken, s.markedNotTaken, s.unconfirmed, s.eligibleDue);
        adherenceProgressBar(summaryCard, adherenceSummary);
        metricPair(summaryCard, adherenceSummary);

        LinearLayout eligibleRow = horizontal();
        eligibleRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        eligibleRow.setBackground(ui.rounded(ui.cream, 14));
        eligibleRow.addView(text("Scheduled / eligible doses", 14, ui.textPrimary, true), new LinearLayout.LayoutParams(0, -2, 1));
        eligibleRow.addView(text(String.valueOf(s.eligibleDue), 16, ui.deepForest, true));
        add(summaryCard, eligibleRow, 0, dp(10));

        compactSummaryPills(summaryCard, adherenceSummary);

        if (s.updatedAtEpochMs > 0) {
            String updatedAt = Instant.ofEpochMilli(s.updatedAtEpochMs).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault()));
            add(summaryCard, text("Last report update: " + updatedAt, 12, ui.textMuted, false), 0, dp(2));
        }

        if (!s.dailyTrend.isEmpty()) {
            sectionHeading(page, "WEEKLY TREND", "Taken / scheduled");
            LinearLayout chartCard = whiteCard(page);
            LinearLayout barsRow = horizontal();
            barsRow.setGravity(Gravity.BOTTOM);
            int maxBarPx = dp(64);
            for (CaregiverConnectRepository.DayTrendPoint pt : s.dailyTrend) {
                LinearLayout col = vertical();
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                FrameLayout track = new FrameLayout(this);
                track.setBackground(round(ui.softSage, 8));
                int fillPx = pt.eligibleDue > 0
                        ? Math.max(pt.taken > 0 ? dp(8) : 0, Math.round(maxBarPx * (pt.taken / (float) pt.eligibleDue)))
                        : 0;
                if (fillPx > 0) {
                    View fill = new View(this);
                    fill.setBackground(round(ui.success, 8));
                    track.addView(fill, new FrameLayout.LayoutParams(-1, fillPx, Gravity.BOTTOM));
                }
                col.addView(track, new LinearLayout.LayoutParams(dp(18), maxBarPx));
                TextView ratio = text(pt.eligibleDue == 0 ? "—" : pt.taken + "/" + pt.eligibleDue,
                        11, pt.eligibleDue == 0 ? ui.textMuted : ui.textSecondary, false);
                ratio.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(6);
                col.addView(ratio, rlp);
                TextView lbl = text(pt.dayLabel, 12, ui.textPrimary, true);
                lbl.setGravity(Gravity.CENTER);
                col.addView(lbl, matchWrap());
                barsRow.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            }
            add(chartCard, barsRow, 0, dp(4));
        }

        infoCard(page, "Understanding this summary",
                "Not recorded does not necessarily mean medication was not taken. "
                        + "This read-only summary reflects outcomes reported by the patient and does not verify ingestion.");
        infoCard(page, "Privacy",
                "Medication names, dosages, schedules, stock counts, and prescription images are kept private and are not visible to caregivers.");
    }

    private String inviteStatusLabel(String status) {
        if (CaregiverInviteValidator.STATUS_ACCEPTED.equals(status)) return "Accepted";
        if (CaregiverInviteValidator.STATUS_REJECTED.equals(status)) return "Declined";
        if (CaregiverInviteValidator.STATUS_REVOKED.equals(status)) return "Revoked";
        if (CaregiverInviteValidator.STATUS_EXPIRED.equals(status)) return "Expired";
        return "Pending";
    }

    private int inviteStatusBg(String status) {
        if (CaregiverInviteValidator.STATUS_ACCEPTED.equals(status)) return ui.mint;
        if (CaregiverInviteValidator.STATUS_PENDING.equals(status)) return ui.warningSurface;
        if (CaregiverInviteValidator.STATUS_REJECTED.equals(status)
                || CaregiverInviteValidator.STATUS_REVOKED.equals(status)) return ui.missedSurface;
        return ui.neutralSurface;
    }

    private int inviteStatusFg(String status) {
        if (CaregiverInviteValidator.STATUS_ACCEPTED.equals(status)) return ui.deepForest;
        if (CaregiverInviteValidator.STATUS_PENDING.equals(status)) return ui.deepForest;
        if (CaregiverInviteValidator.STATUS_REJECTED.equals(status)
                || CaregiverInviteValidator.STATUS_REVOKED.equals(status)) return ui.error;
        return ui.textSecondary;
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
                : "calendar".equals(detailsReturnScreen) ? "‹  Back to calendar"
                : "insights".equals(detailsReturnScreen) ? "‹  Back to insights"
                : "‹  Back to medicines";
        actionButton(page, backLabel, false, () -> { screen = detailsReturnScreen; render(); });
        LinearLayout overview = whiteCard(page);
        add(overview, text(med.paused ? "PAUSED IN MEDORA" : "ACTIVE MEDICATION", 12, ui.forestGreen, true), 0, dp(6));
        add(overview, text(med.name, 24, ui.deepForest, true), 0, dp(4));
        add(overview, text(value(med.dosage) + " · " + value(med.dosageForm), 17, ui.textPrimary, true), 0, dp(8));
        add(overview, text("Dosage description entered by you. Follow your prescription, not guidance from MEDORA.", 13, ui.textMuted, false), 0, dp(2));

        LinearLayout stockCard = whiteCard(page);
        RoomStockRepository.StockSummary stockSum = stockSummary(med);
        RefillPrediction prediction = stockSum == null ? null : stockSum.prediction;
        LinearLayout stockHeader = horizontal();
        stockHeader.addView(text("Stock & refill prediction", 18, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (prediction != null && currentStock(med) != null) {
            statusPill(stockHeader, stockLevelLabel(prediction.getLevel()),
                    stockLevelBg(prediction.getLevel()), stockLevelFg(prediction.getLevel()));
        }
        add(stockCard, stockHeader, 0, dp(8));

        if (currentStock(med) == null) {
            add(stockCard, text("No stock count entered yet. Add your current supply to track estimated remaining units and refill dates.", 14, ui.textSecondary, false), 0, dp(10));
            actionButton(stockCard, "Add stock count", false, () -> promptStockUpdate(med));
        } else {
            stockProgressBar(stockCard, med, stockSum);
            labelValue(stockCard, snapshot.stockRemaining.containsKey(med.medicationId) ? "Estimated remainder" : "Your entered stock count",
                    currentStock(med) + " " + stockUnit(med));
            if (prediction != null && prediction.getScheduledDailyUnits() > 0) {
                labelValue(stockCard, "Daily scheduled use", prediction.getScheduledDailyUnits() + " " + stockUnit(med) + " / day");
            } else if (med.paused) {
                labelValue(stockCard, "Daily scheduled use", "Paused");
            }
            if (prediction != null && prediction.isCoveredThroughEndDate() && prediction.getCourseEndDate() != null) {
                labelValue(stockCard, "Supply outlook", "Covers through end date ("
                        + prediction.getCourseEndDate().format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())) + ")");
            } else if (prediction != null && prediction.getEstimatedDaysRemaining() != null && prediction.getPredictedRunOutDate() != null) {
                labelValue(stockCard, "Estimated supply", "~" + prediction.getEstimatedDaysRemaining() + " days (until "
                        + prediction.getPredictedRunOutDate().format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault())) + ")");
                if (prediction.getSuggestedRefillDate() != null && prediction.getLeadDays() > 0) {
                    labelValue(stockCard, "Suggested refill date", prediction.getSuggestedRefillDate()
                            .format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.getDefault()))
                            + " (" + prediction.getLeadDays() + " days before)");
                }
            }
            if (!simpleView && prediction != null && prediction.getObservedDailyUnits() != null
                    && prediction.getScheduledDailyUnits() > 0
                    && Math.abs(prediction.getObservedDailyUnits() - prediction.getScheduledDailyUnits()) >= 0.15 * prediction.getScheduledDailyUnits()
                    && prediction.getObservedDaysRemaining() != null) {
                add(stockCard, text(String.format(Locale.getDefault(),
                        "Recent 14-day reported pace (~%.1f %s/day) would last about %d days.",
                        prediction.getObservedDailyUnits(), stockUnit(med), prediction.getObservedDaysRemaining()),
                        13, ui.textSecondary, false), 0, dp(6));
            }
            if (isLowStock(med)) {
                add(stockCard, text("Stock estimate needs attention. Check your supply directly before refilling.", 14, ui.error, true), 0, dp(6));
            }
            add(stockCard, text(snapshot.stockRemaining.containsKey(med.medicationId)
                    ? "Estimate subtracts only doses you reported as Taken since you last checked stock. Not recorded remains unknown."
                    : "Enter units used per scheduled dose in Edit medication to estimate days remaining.", 13, ui.textMuted, false), 0, dp(8));

            actionButton(stockCard, "Add refill", true, () -> promptAddRefill(med));
            actionButton(stockCard, "Update count", false, () -> promptStockUpdate(med));
            actionButton(stockCard, med.refillReminderAtEpochMs == null ? "Set refill reminder" : "Change refill reminder", false,
                    () -> chooseRefillReminder(med));
            if (med.refillReminderAtEpochMs != null) {
                actionButton(stockCard, "Remove refill reminder", false, () -> clearRefillReminder(med));
            }

            if (!simpleView && stockSum != null && !stockSum.recentEvents.isEmpty()) {
                addHairline(stockCard);
                add(stockCard, text("Recent stock updates", 13, ui.forestGreen, true), 0, dp(6));
                int evShown = 0;
                for (StockEventEntity ev : stockSum.recentEvents) {
                    if (evShown++ >= 3) break;
                    String when = Instant.ofEpochMilli(ev.createdAtEpochMs).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.getDefault()));
                    String prefix = StockEventEntity.TYPE_REFILL.equals(ev.eventType) ? "Refill +" + ev.deltaUnits
                            : StockEventEntity.TYPE_INITIAL.equals(ev.eventType) ? "Initial count " + ev.resultingBaselineCount
                            : "Adjusted to " + ev.resultingBaselineCount;
                    add(stockCard, text(prefix + " " + stockUnit(med) + " · " + when, 13, ui.textSecondary, false), 0, dp(3));
                }
            }
        }

        LinearLayout scheduleCard = whiteCard(page);
        add(scheduleCard, text("Schedule and reminders", 18, ui.deepForest, true), 0, dp(8));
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
        LinearLayout prescription = whiteCard(page);
        add(prescription, text("Prescription photo", 18, ui.deepForest, true), 0, dp(6));
        add(prescription, text(med.prescriptionImageUri == null ? "No image is linked. The selected image stays with its file provider on this device." : "An image is linked for this medicine. It is not sent to a caregiver.", 13, ui.textSecondary, false), 0, dp(8));
        if (med.prescriptionImageUri != null) actionButton(prescription, "View prescription image", false, () -> openPrescriptionImage(med));
        actionButton(prescription, med.prescriptionImageUri == null ? "Attach prescription image" : "Replace prescription image", false, this::choosePrescriptionImage);
        if (med.prescriptionImageUri != null) actionButton(prescription, "Remove linked image", false, () -> removePrescriptionImage(med));
        LinearLayout recent = whiteCard(page);
        add(recent, text("Recent dose records", 18, ui.deepForest, true), 0, dp(4));
        add(recent, text("What you recorded, not verified ingestion.", 13, ui.textSecondary, false), 0, dp(8));
        List<DoseOccurrenceEntity> medHistory = snapshot.history.getOrDefault(med.medicationId, Collections.emptyList());
        int shown = 0;
        for (DoseOccurrenceEntity row : medHistory) {
            if (shown++ >= 5) break;
            addDoseHistoryCard(recent, row);
        }
        if (medHistory.isEmpty()) add(recent, text("No dose records yet.", 14, ui.textMuted, false), 0, dp(6));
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
                .setNegativeButton("Keep image", null).setPositiveButton("Remove link", (dialog, which) -> runIo(() -> {
                    Uri uri = Uri.parse(med.prescriptionImageUri);
                    med.prescriptionImageUri = null;
                    med.updatedAtEpochMs = System.currentTimeMillis();
                    dao.updateMedication(med);
                    try { getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                    catch (SecurityException ignored) { }
                    postUi(this::refreshData);
                })).show();
    }

    private void chooseRefillReminder(MedicationEntity med) {
        RoomStockRepository.StockSummary summary = stockSummary(med);
        LocalDate suggested = summary == null ? null : summary.prediction.getSuggestedRefillDate();
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        LocalDate initial = suggested != null && !suggested.isBefore(tomorrow) ? suggested : tomorrow;
        DatePickerDialog pickerDialog = new DatePickerDialog(this, (picker, year, month, day) -> {
            LocalDate picked = LocalDate.of(year, month + 1, day);
            long at = picked.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (at <= System.currentTimeMillis()) {
                new AlertDialog.Builder(this).setMessage("Choose a future date. The reminder is set for 9:00 AM local time.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            runIo(() -> {
                MedicationEntity current = dao.medication(med.medicationId);
                if (current == null) return;
                current.refillReminderAtEpochMs = at;
                current.updatedAtEpochMs = System.currentTimeMillis();
                dao.updateMedication(current);
                com.medora.app.reminder.RefillReminderScheduler.schedule(this, activeUid, current.medicationId, at);
                postUi(() -> {
                    refreshData();
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        new AlertDialog.Builder(this).setTitle("Allow refill reminders?")
                                .setMessage("The reminder is scheduled, but Android needs notification access to show it.")
                                .setPositiveButton("Allow notifications", (d, w) -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_REFILL_NOTIFICATIONS))
                                .setNegativeButton("Keep scheduled", null).show();
                    } else Toast.makeText(this, "Refill reminder scheduled for 9:00 AM.", Toast.LENGTH_LONG).show();
                });
            });
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        if (suggested != null) {
            pickerDialog.setTitle("Suggested: " + suggested.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault())));
        }
        pickerDialog.show();
    }

    private void clearRefillReminder(MedicationEntity med) {
        new AlertDialog.Builder(this).setTitle("Remove refill reminder?").setMessage("The stock estimate will stay unchanged.")
                .setNegativeButton("Keep reminder", null).setPositiveButton("Remove", (dialog, which) -> runIo(() -> {
                    MedicationEntity current = dao.medication(med.medicationId);
                    if (current == null) return;
                    current.refillReminderAtEpochMs = null;
                    current.updatedAtEpochMs = System.currentTimeMillis();
                    dao.updateMedication(current);
                    com.medora.app.reminder.RefillReminderScheduler.cancel(this, activeUid, current.medicationId);
                    postUi(this::refreshData);
                })).show();
    }

    private void showRecordDose() {
        DoseOccurrenceEntity row = findOccurrence(selectedOccurrenceId);
        if (row == null) { screen = recordReturnScreen; render(); return; }
        MedicationEntity med = findMedication(row.medicationId);
        if (med == null) { screen = recordReturnScreen; render(); return; }
        LinearLayout page = beginScreen(null, "Record this dose", null);
        actionButton(page, "‹  Back", false, () -> { screen = recordReturnScreen; selectedOccurrenceId = null; render(); });
        LinearLayout dose = whiteCard(page);
        add(dose, text("SCHEDULED OCCURRENCE", 12, ui.forestGreen, true), 0, dp(8));
        add(dose, text(med.name, 24, ui.deepForest, true), 0, dp(6));
        add(dose, text(value(med.dosage) + " · 1 " + value(med.dosageForm).toLowerCase(Locale.getDefault()), 17, ui.textPrimary, true), 0, dp(6));
        add(dose, text("Dosage description entered by you", 13, ui.textSecondary, false), 0, dp(8));
        LocalDateTimeParts when = localParts(row.scheduledAtEpochMs);
        add(dose, text(when.date.format(DATE) + "\n" + when.time.format(TIME), 15, ui.textPrimary, true), 0, dp(8));
        statusPill(dose, statusLabel(row.status), statusBgColor(row.status), statusFgColor(row.status));
        sectionHeading(page, "What happened with this dose?", null);
        add(page, text("Choose what happened at the scheduled time. This records your report; it does not verify that medicine was taken.", 14, ui.textSecondary, false), 0, dp(12));
        if (DoseStatus.UNCONFIRMED.name().equals(row.status) && row.scheduledAtEpochMs <= System.currentTimeMillis()) {
            actionButton(page, "I took it", true, () -> recordOutcome(row, DoseStatus.TAKEN));
            actionButton(page, "I did not take it", false, () -> recordOutcome(row, DoseStatus.MARKED_NOT_TAKEN));
            actionButton(page, "Keep not recorded", false, () -> { screen = recordReturnScreen; selectedOccurrenceId = null; render(); });
        } else if (DoseStatus.UNCONFIRMED.name().equals(row.status)) {
            infoCard(page, "Scheduled for later", "You can record what happened after the scheduled time. No outcome has been recorded yet.");
            actionButton(page, "View medicine details", false, () -> {
                selectedMedicationId = med.medicationId;
                detailsReturnScreen = "record";
                screen = "details";
                render();
            });
            actionButton(page, "calendar".equals(recordReturnScreen) ? "Back to calendar" : "Back to home",
                    true, () -> { screen = recordReturnScreen; selectedOccurrenceId = null; render(); });
        } else {
            infoCard(page, "Outcome recorded", "This is your report, not verified ingestion. You can change the recorded outcome if you made a mistake.");
            actionButton(page, "Change outcome", false, this::showChangeOutcome);
            actionButton(page, "View medicine details", false, () -> {
                selectedMedicationId = med.medicationId;
                detailsReturnScreen = "record";
                screen = "details";
                render();
            });
            actionButton(page, "Done", true, () -> { screen = recordReturnScreen; selectedOccurrenceId = null; render(); });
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
            add(card, text(med.name, 19, ui.deepForest, true), 0, dp(6));
            add(card, text("Removed from your active MEDORA schedule. Future reminders are off. Previous dose records are kept.", 14, ui.textSecondary, false), 0, dp(12));
            actionButton(card, "Restore medication", true, () -> restore(med));
        }
        if (!any) infoCard(page, "No archived medicines", "Medicines you archive will appear here.");
    }

    private LinearLayout formTimesChipContainer;

    private void showForm() {
        boolean editing = editingMedicationId != null;
        LinearLayout page = beginScreen(null, editing ? "Edit Medication" : "Add Medication",
                "Enter the details from your prescription. Fields marked Required must be completed.");
        actionButton(page, "‹  Back", false, () -> { screen = editing ? "details" : "medicines"; render(); });
        MedicationEntity existing = editing ? findMedication(editingMedicationId) : null;
        if (existing != null && nameInput == null) loadForm(existing);

        sectionHeading(page, "1. Medication details", null);
        LinearLayout infoCard = whiteCard(page);
        nameInput = formField(infoCard, "Medication name · Required", "Enter medication name", InputType.TYPE_CLASS_TEXT, existing == null ? "" : existing.name);
        dosageInput = formField(infoCard, "Dosage description · Required", "For example, 500 mg · 1 tablet", InputType.TYPE_CLASS_TEXT, existing == null ? "" : value(existing.dosage));
        add(infoCard, text("Use your words, exactly as prescribed. MEDORA does not suggest or calculate a dose.", 13, ui.textMuted, false), 0, dp(12));
        addDosageFormSelector(infoCard);

        sectionHeading(page, "2. Schedule", null);
        LinearLayout scheduleCard = whiteCard(page);
        add(scheduleCard, text("Frequency · Required", 14, ui.textPrimary, true), 0, dp(6));
        LinearLayout freqRow = horizontal();
        statusPill(freqRow, "Daily", ui.mint, ui.deepForest);
        add(scheduleCard, freqRow, 0, dp(14));

        add(scheduleCard, text("Scheduled times · Required", 14, ui.textPrimary, true), 0, dp(6));
        formTimesChipContainer = vertical();
        add(scheduleCard, formTimesChipContainer, 0, dp(4));
        formTimesValue = text("", 14, ui.textSecondary, false);
        updateFormTimes();
        add(scheduleCard, text("Device time now: " + LocalTime.now().format(TIME), 12, ui.textMuted, false), 0, dp(8));
        actionButton(scheduleCard, "+ Add scheduled time", false, this::chooseTime);
        formStartValue = dateRow(scheduleCard, "Start date · Required", formStart, false);
        formEndValue = dateRow(scheduleCard, "End date · Optional", formEnd, true);

        sectionHeading(page, "3. Reminders and stock", null);
        LinearLayout reminderStockCard = whiteCard(page);
        LinearLayout reminderBox = vertical();
        reminderBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        reminderBox.setBackground(round(ui.softSage, 14));
        LinearLayout reminderRow = horizontal();
        reminderRow.addView(text("Reminders", 16, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
        remindersSwitch = new Switch(this);
        remindersSwitch.setText("On");
        remindersSwitch.setTextSize(14 * textScale);
        remindersSwitch.setMinHeight(dp(48));
        remindersSwitch.setChecked(existing == null || existing.remindersEnabled);
        remindersSwitch.setContentDescription("Medication reminders");
        reminderRow.addView(remindersSwitch, new LinearLayout.LayoutParams(-2, dp(48)));
        reminderBox.addView(reminderRow, matchWrap());
        add(reminderBox, text("An exact-time alarm at each scheduled time. You can turn reminders off anytime.", 13, ui.textSecondary, false), 0, 0);
        add(reminderStockCard, reminderBox, 0, dp(14));

        stockInput = formField(reminderStockCard, "Stock on hand · Optional", "Number currently available", InputType.TYPE_CLASS_NUMBER, existing == null || existing.stockCount == null ? "" : String.valueOf(existing.stockCount));
        stockUnitInput = formField(reminderStockCard, "Stock unit · Optional", "For example, tablets or mL", InputType.TYPE_CLASS_TEXT,
                existing == null || existing.stockUnitLabel == null ? stockUnit(formDosageForm) : existing.stockUnitLabel);
        stockUnitsInput = formField(reminderStockCard, "Units used per scheduled dose · Optional", "Same unit as stock count", InputType.TYPE_CLASS_NUMBER,
                existing == null || existing.stockUnitsPerDose == null ? "" : String.valueOf(existing.stockUnitsPerDose));
        add(reminderStockCard, text("MEDORA subtracts only doses you report as Taken after the stock count was checked.", 13, ui.textMuted, false), 0, dp(12));
        thresholdInput = formField(reminderStockCard, "Low-stock notice level · Optional", "Show a notice at this number", InputType.TYPE_CLASS_NUMBER, existing == null || existing.lowStockThreshold == null ? "" : String.valueOf(existing.lowStockThreshold));
        addRefillLeadDaysSelector(reminderStockCard);
        add(reminderStockCard, text("This estimate is not a verified count. Check your supply directly.", 13, ui.textMuted, false), 0, dp(2));

        actionButton(page, editing ? "Save changes" : "Save Medication", true, this::saveMedication);
        actionButton(page, "Cancel", false, () -> { clearForm(); screen = editing ? "details" : "medicines"; render(); });
    }

    private void addDosageFormSelector(LinearLayout parent) {
        add(parent, text("Dosage form · Required", 14, ui.textPrimary, true), 0, dp(8));
        LinearLayout row = horizontal();
        String[] options = {"Tablet", "Capsule", "Liquid", "Other"};
        final List<TextView> pills = new ArrayList<>();
        Runnable syncPills = () -> {
            for (int i = 0; i < options.length; i++) {
                boolean selected = options[i].equals(formDosageForm);
                TextView p = pills.get(i);
                p.setBackground(round(selected ? ui.forestGreen : ui.softSage, 14));
                p.setTextColor(selected ? ui.surface : ui.deepForest);
                p.setContentDescription("Dosage form " + options[i] + (selected ? ", selected" : ""));
            }
        };
        for (int i = 0; i < options.length; i++) {
            String option = options[i];
            TextView pill = text(option, 13, ui.deepForest, true);
            pill.setGravity(Gravity.CENTER);
            pill.setMinHeight(dp(44));
            pill.setFocusable(true);
            pill.setClickable(true);
            pill.setOnClickListener(v -> {
                String oldDefault = stockUnit(formDosageForm);
                formDosageForm = option;
                if (stockUnitInput != null && (stockUnitInput.getText().toString().trim().isEmpty()
                        || stockUnitInput.getText().toString().trim().equals(oldDefault))) {
                    stockUnitInput.setText(stockUnit(option));
                }
                syncPills.run();
            });
            pills.add(pill);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(pill, lp);
        }
        syncPills.run();
        add(parent, row, 0, dp(4));
    }

    private void addRefillLeadDaysSelector(LinearLayout parent) {
        add(parent, text("Refill notice lead time · Optional", 14, ui.textPrimary, true), 0, dp(8));
        LinearLayout row = horizontal();
        int[] values = {3, 5, 7, 0};
        String[] labels = {"3 days", "5 days", "7 days", "Off"};
        final List<TextView> pills = new ArrayList<>();
        Runnable syncPills = () -> {
            for (int i = 0; i < values.length; i++) {
                boolean selected = values[i] == formRefillLeadDays;
                TextView p = pills.get(i);
                p.setBackground(round(selected ? ui.forestGreen : ui.softSage, 14));
                p.setTextColor(selected ? ui.surface : ui.deepForest);
                p.setContentDescription("Refill notice lead time " + labels[i] + (selected ? ", selected" : ""));
            }
        };
        for (int i = 0; i < values.length; i++) {
            int val = values[i];
            TextView pill = text(labels[i], 13, ui.deepForest, true);
            pill.setGravity(Gravity.CENTER);
            pill.setMinHeight(dp(44));
            pill.setFocusable(true);
            pill.setClickable(true);
            pill.setOnClickListener(v -> {
                formRefillLeadDays = val;
                syncPills.run();
            });
            pills.add(pill);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (i > 0) lp.leftMargin = dp(6);
            row.addView(pill, lp);
        }
        syncPills.run();
        add(parent, row, 0, dp(6));
    }

    private void loadForm(MedicationEntity med) {
        formTimes.clear();
        for (MedicationScheduleEntity row : snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList())) {
            try { formTimes.add(LocalTime.parse(row.localTime)); } catch (RuntimeException ignored) { }
        }
        if (formTimes.isEmpty()) formTimes.add(LocalTime.of(8, 0));
        formDosageForm = value(med.dosageForm);
        formRefillLeadDays = med.refillLeadDays == null ? RefillPredictionCalculator.DEFAULT_REFILL_LEAD_DAYS : med.refillLeadDays;
        formStart = snapshot.schedules.getOrDefault(med.medicationId, Collections.emptyList()).isEmpty()
                ? LocalDate.now() : LocalDate.ofEpochDay(snapshot.schedules.get(med.medicationId).get(0).effectiveFromEpochDay);
        formEnd = med.endDateEpochDay == null ? null : LocalDate.ofEpochDay(med.endDateEpochDay);
    }

    private void clearForm() {
        nameInput = null; dosageInput = null; stockInput = null; thresholdInput = null; stockUnitsInput = null; stockUnitInput = null;
        formTimesValue = null; formStartValue = null; formEndValue = null; remindersSwitch = null; formTimesChipContainer = null;
        formTimes.clear(); formStart = LocalDate.now(); formEnd = null; formDosageForm = "Tablet";
        formRefillLeadDays = RefillPredictionCalculator.DEFAULT_REFILL_LEAD_DAYS; editingMedicationId = null;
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
        if (formTimes.isEmpty()) {
            chooseTime();
            return;
        }
        List<String> labels = new ArrayList<>();
        for (LocalTime time : formTimes) labels.add(time.format(TIME) + "  ·  Remove");
        labels.add("+ Add a time");
        String[] options = labels.toArray(new String[0]);
        showChoiceDialog("Scheduled times", options, which -> {
            if (which == options.length - 1) chooseTime();
            else { formTimes.remove(which); updateFormTimes(); }
        });
    }

    private String joinFormTimes() {
        List<String> out = new ArrayList<>();
        for (LocalTime time : formTimes) out.add(time.format(TIME));
        return String.join(", ", out);
    }

    private void updateFormTimes() {
        if (formTimesChipContainer != null) {
            formTimesChipContainer.removeAllViews();
            if (formTimes.isEmpty()) {
                TextView empty = text("No reminder times selected yet", 14, ui.textMuted, false);
                empty.setPadding(dp(12), dp(12), dp(12), dp(12));
                empty.setBackground(ui.roundedBorder(ui.cream, ui.divider, 1, 12));
                empty.setMinimumHeight(dp(48));
                empty.setOnClickListener(v -> chooseTime());
                formTimesChipContainer.addView(empty, matchWrap());
            } else {
                for (int i = 0; i < formTimes.size(); i++) {
                    LocalTime t = formTimes.get(i);
                    LinearLayout row = horizontal();
                    row.setPadding(dp(14), dp(10), dp(14), dp(10));
                    row.setBackground(round(ui.mint, 12));
                    row.addView(text(t.format(TIME), 15, ui.deepForest, true), new LinearLayout.LayoutParams(0, -2, 1));
                    TextView remove = text("Remove", 13, ui.forestGreen, true);
                    remove.setGravity(Gravity.CENTER);
                    remove.setMinimumHeight(dp(36));
                    remove.setPadding(dp(8), 0, dp(4), 0);
                    row.addView(remove);
                    row.setFocusable(true);
                    row.setClickable(true);
                    row.setContentDescription("Remove scheduled time " + t.format(TIME));
                    row.setOnClickListener(v -> {
                        formTimes.remove(t);
                        updateFormTimes();
                    });
                    add(formTimesChipContainer, row, 0, dp(6));
                }
            }
        }
        if (formTimesValue != null) {
            String shown = formTimes.isEmpty() ? "Tap to select each reminder time" : joinFormTimes();
            formTimesValue.setText(shown); formTimesValue.setContentDescription("Scheduled times: " + shown);
        }
    }

    private TextView dateRow(LinearLayout parent, String label, LocalDate value, boolean optional) {
        add(parent, text(label, 14, ui.textPrimary, true), 0, dp(6));
        TextView valueView = text(value == null ? "No end date" : value.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())), 15, ui.textPrimary, false);
        valueView.setContentDescription(label + ", " + (value == null ? "No end date" : value.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))));
        valueView.setPadding(dp(14), dp(12), dp(14), dp(12));
        valueView.setBackgroundResource(R.drawable.bg_medora_input);
        valueView.setMinimumHeight(dp(50));
        valueView.setFocusable(true);
        valueView.setClickable(true);
        valueView.setOnClickListener(v -> {
            if (optional && formEnd != null) {
                showChoiceDialog("End date", new String[]{"Choose a date", "No end date"}, which -> {
                    if (which == 0) showDatePicker(true); else { formEnd = null; updateDateRows(); }
                });
            } else showDatePicker(optional);
        });
        add(parent, valueView, 0, dp(12));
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

    private EditText formField(LinearLayout parent, String label, String hint, int type, String value) {
        TextView fieldLabel = text(label, 14, ui.textPrimary, true);
        add(parent, fieldLabel, 0, dp(6));
        EditText input = field(hint, type, value);
        input.setId(View.generateViewId());
        fieldLabel.setLabelFor(input.getId());
        input.setContentDescription(label + ". " + hint);
        add(parent, input, 0, dp(12));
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
        int leadDays = formRefillLeadDays;
        String id = editingMedicationId == null ? UUID.randomUUID().toString() : editingMedicationId;
        long now = System.currentTimeMillis();
        boolean reminders = remindersSwitch != null && remindersSwitch.isChecked();
        List<LocalTime> times = new ArrayList<>(formTimes);
        LocalDate start = formStart, end = formEnd;
        runIo(() -> {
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
                    leadDays,
                    old == null ? null : old.lastRefillQuantity,
                    old == null ? null : old.lastRefilledAtEpochMs,
                    old == null ? now : old.createdAtEpochMs, now);
            LocalDate today = LocalDate.now();
            LocalTime nowTime = LocalTime.now();
            if (old != null) {
                for (DoseOccurrenceEntity existingOcc : dao.occurrencesForMedication(id)) {
                    if ("UNCONFIRMED".equals(existingOcc.status) && existingOcc.scheduledAtEpochMs >= now) {
                        ReminderScheduler.cancel(getApplicationContext(), activeUid, existingOcc.occurrenceId);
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
            if (stockValue != null && (old == null || !java.util.Objects.equals(old.stockCount, stockValue))) {
                int prev = old == null || old.stockCount == null ? 0 : old.stockCount;
                String eventType = (old == null || old.stockCount == null)
                        ? StockEventEntity.TYPE_INITIAL : StockEventEntity.TYPE_MANUAL_ADJUSTMENT;
                dao.insertStockEvent(new StockEventEntity(
                        UUID.randomUUID().toString(), id, eventType,
                        stockValue - prev, stockValue, now, "Saved in medication form"));
            }
            postUi(() -> {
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
                    runIo(() -> {
                        LocalDate tomorrow = LocalDate.now().plusDays(1);
                        if (!med.paused) {
                            for (DoseOccurrenceEntity existingOcc : dao.occurrencesForMedication(med.medicationId)) {
                                if ("UNCONFIRMED".equals(existingOcc.status) && existingOcc.scheduledAtEpochMs >= now) {
                                    ReminderScheduler.cancel(getApplicationContext(), activeUid, existingOcc.occurrenceId);
                                }
                            }
                            dao.pauseMedication(med.medicationId, now, LocalDate.now().toEpochDay());
                        } else {
                            LocalDate pausedDay = med.pausedAtEpochMs == null ? LocalDate.now() : Instant.ofEpochMilli(med.pausedAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate();
                            List<MedicationScheduleEntity> rows = dao.schedulesEndingOn(med.medicationId, pausedDay.toEpochDay());
                            List<MedicationScheduleEntity> replacements = createRestoredSchedules(med, rows, tomorrow);
                            dao.resumeMedication(med.medicationId, replacements, now);
                        }
                        postUi(() -> { selectedMedicationId = med.medicationId; refreshData(); });
                    });
                }, null);
    }

    private void confirmArchive(MedicationEntity med) {
        showDesignDialog("Archive " + med.name + "?",
                "Remove this medicine from your active MEDORA schedule and turn off future reminders. Your past dose records will be kept. This is not advice to stop treatment.",
                "Archive in MEDORA", "Cancel", () -> runIo(() -> {
                    long now = System.currentTimeMillis();
                    for (DoseOccurrenceEntity existingOcc : dao.occurrencesForMedication(med.medicationId)) {
                        if ("UNCONFIRMED".equals(existingOcc.status) && existingOcc.scheduledAtEpochMs >= now) {
                            ReminderScheduler.cancel(getApplicationContext(), activeUid, existingOcc.occurrenceId);
                        }
                    }
                    RefillReminderScheduler.cancel(getApplicationContext(), activeUid, med.medicationId);
                    dao.archiveMedication(med.medicationId, now, LocalDate.now().toEpochDay());
                    postUi(() -> { screen = "medicines"; refreshData(); });
                }), null);
    }

    private void restore(MedicationEntity med) {
        runIo(() -> {
            LocalDate archivedDay = med.archivedAtEpochMs == null ? LocalDate.now() : Instant.ofEpochMilli(med.archivedAtEpochMs).atZone(ZoneId.systemDefault()).toLocalDate();
            List<MedicationScheduleEntity> rows = dao.schedulesEndingOn(med.medicationId, archivedDay.toEpochDay());
            List<MedicationScheduleEntity> replacements = createRestoredSchedules(med, rows, LocalDate.now().plusDays(1));
            dao.restoreMedication(med.medicationId, replacements, System.currentTimeMillis());
            if (med.refillReminderAtEpochMs != null)
                com.medora.app.reminder.RefillReminderScheduler.schedule(this, activeUid, med.medicationId,
                        Math.max(System.currentTimeMillis() + 1000L, med.refillReminderAtEpochMs));
            postUi(() -> { screen = "medicines"; refreshData(); });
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
        runIo(() -> {
            int count = dao.recordOutcomeOnce(row.occurrenceId, status.name(), System.currentTimeMillis());
            if (count == 1) {
                ReminderScheduler.cancel(getApplicationContext(), activeUid, row.occurrenceId);
                if (status == DoseStatus.TAKEN) {
                    StockAlertEvaluator.evaluateAfterDoseTaken(getApplicationContext(), activeUid, row.occurrenceId);
                }
            }
            postUi(() -> {
                if (count == 1) confirmation(status);
                else new AlertDialog.Builder(this).setMessage("This dose already has a recorded outcome.").setPositiveButton("OK", null).show();
                refreshData();
            });
        });
    }

    private void snooze(DoseOccurrenceEntity row) {
        Instant until = Instant.now().plusSeconds(10 * 60L);
        runIo(() -> {
            dao.setSnooze(row.occurrenceId, until.toEpochMilli());
            MedicationEntity med = dao.medication(row.medicationId);
            DoseOccurrenceEntity updated = dao.occurrence(row.occurrenceId);
            if (med != null && updated != null) ReminderScheduler.schedule(getApplicationContext(), activeUid, updated, med);
            postUi(() -> {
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
                "Done", "Change outcome", () -> { screen = recordReturnScreen; selectedOccurrenceId = null; render(); }, this::showChangeOutcome);
    }

    private void showChangeOutcome() {
        DoseOccurrenceEntity row = findOccurrence(selectedOccurrenceId);
        if (row == null) { render(); return; }
        showDesignDialog("Change recorded outcome", "Choose the outcome you want MEDORA to record for this scheduled dose.",
                "I took it", "I did not take it", () -> changeOutcome(row, DoseStatus.TAKEN),
                () -> changeOutcome(row, DoseStatus.MARKED_NOT_TAKEN));
    }

    private void changeOutcome(DoseOccurrenceEntity row, DoseStatus updated) {
        runIo(() -> {
            dao.changeRecordedOutcome(row.occurrenceId, updated.name(), System.currentTimeMillis());
            ReminderScheduler.cancel(getApplicationContext(), activeUid, row.occurrenceId);
            postUi(() -> { screen = recordReturnScreen; selectedOccurrenceId = null; refreshData(); });
        });
    }

    private void doseCard(LinearLayout page, DoseOccurrenceEntity row, boolean actions) {
        MedicationEntity med = findMedication(row.medicationId);
        if (med == null) return;
        boolean due = actions && row.status.equals("UNCONFIRMED") && row.scheduledAtEpochMs <= System.currentTimeMillis();
        LinearLayout card = whiteCard(page);
        if (due) {
            card.setBackground(ui.roundedBorder(ui.surface, ui.warning, 1, 18));
        }

        LinearLayout top = horizontal();
        LinearLayout timeBadge = horizontal();
        timeBadge.setPadding(dp(10), dp(6), dp(12), dp(6));
        timeBadge.setBackground(ui.rounded(due ? ui.warningSurface : ui.softSage, 14));
        android.widget.ImageView clockIcon = new android.widget.ImageView(this);
        clockIcon.setImageResource(R.drawable.ic_clock);
        clockIcon.setColorFilter(due ? ui.deepForest : ui.forestGreen);
        timeBadge.addView(clockIcon, new LinearLayout.LayoutParams(dp(14), dp(14)));
        TextView timeTxt = text(timeAt(row.scheduledAtEpochMs).format(TIME), 13, due ? ui.deepForest : ui.forestGreen, true);
        timeTxt.setPadding(dp(6), 0, 0, 0);
        timeBadge.addView(timeTxt);
        top.addView(timeBadge, new LinearLayout.LayoutParams(-2, -2));

        android.view.View spacer = new android.view.View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));
        statusPill(top, statusLabel(row.status), statusBgColor(row.status), statusFgColor(row.status));
        add(card, top, 0, dp(12));

        LinearLayout medRow = horizontal();
        TextView rx = text("Rx", 15, ui.forestGreen, true);
        rx.setGravity(Gravity.CENTER);
        rx.setBackground(ui.rounded(ui.mint, 14));
        rx.setMinimumWidth(dp(46));
        rx.setMinimumHeight(dp(46));
        medRow.addView(rx);

        LinearLayout description = vertical();
        description.addView(text(med.name, 17, ui.textPrimary, true));
        description.addView(text(value(med.dosage) + " · " + value(med.dosageForm), 14, ui.textSecondary, false));
        LinearLayout.LayoutParams descParams = new LinearLayout.LayoutParams(0, -2, 1);
        descParams.leftMargin = dp(12);
        medRow.addView(description, descParams);
        medRow.setFocusable(true);
        medRow.setClickable(true);
        medRow.setContentDescription("View medicine details for " + med.name);
        medRow.setOnClickListener(v -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "home"; screen = "details"; render(); });
        add(card, medRow, 0, dp(12));

        if (actions && row.status.equals("UNCONFIRMED")) {
            if (due) {
                String formWord = med.dosageForm == null || med.dosageForm.trim().isEmpty()
                        ? "medicine"
                        : med.dosageForm.trim().toLowerCase(Locale.getDefault());
                LinearLayout dueBanner = vertical();
                dueBanner.setPadding(dp(12), dp(10), dp(12), dp(10));
                dueBanner.setBackground(ui.rounded(ui.warningSurface, 14));
                add(dueBanner, text("Due now · Use this " + formWord + " now", 14, ui.textPrimary, true), 0, dp(2));
                add(dueBanner, text(med.name + " (" + value(med.dosage) + ") has reached its scheduled time.", 13, ui.textSecondary, false), 0, 0);
                add(card, dueBanner, 0, dp(12));
            }
            actionButton(card, due ? "Record outcome" : "View dose details", true, () -> { selectedOccurrenceId = row.occurrenceId; recordReturnScreen = "home"; screen = "record"; render(); });
            if (due && med.remindersEnabled) {
                actionButton(card, "Remind me in 10 minutes", false, () -> snooze(row));
            }
            LinearLayout linkRow = horizontal();
            textAction(linkRow, "View medicine details", () -> { selectedMedicationId = med.medicationId; detailsReturnScreen = "home"; screen = "details"; render(); });
            card.addView(linkRow, matchWrap());
        } else {
            card.setOnClickListener(v -> { selectedOccurrenceId = row.occurrenceId; recordReturnScreen = "home"; screen = "record"; render(); });
        }
    }

    private void addDoseSummary(LinearLayout parent, DoseOccurrenceEntity row) {
        MedicationEntity med = findMedication(row.medicationId);
        if (med == null) return;
        LinearLayout item = horizontal();
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setMinimumHeight(dp(56));
        item.setPadding(0, dp(10), 0, dp(10));

        TextView timeView = text(timeAt(row.scheduledAtEpochMs).format(TIME), 13, ui.textSecondary, true);
        timeView.setSingleLine(true);
        timeView.setMinWidth(dp(72));
        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(-2, -2);
        timeLp.rightMargin = dp(10);
        item.addView(timeView, timeLp);

        LinearLayout info = vertical();
        TextView medName = text(med.name, 15, ui.textPrimary, true);
        medName.setMaxLines(1);
        medName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        TextView medMeta = text(value(med.dosage) + " · " + value(med.dosageForm), 12, ui.textSecondary, false);
        medMeta.setMaxLines(1);
        medMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(medName);
        info.addView(medMeta);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, -2, 1);
        infoLp.rightMargin = dp(8);
        item.addView(info, infoLp);

        statusPill(item, statusLabel(row.status), statusBgColor(row.status), statusFgColor(row.status));
        item.setFocusable(true);
        item.setClickable(true);
        item.setContentDescription(med.name + " at " + timeAt(row.scheduledAtEpochMs).format(TIME) + ", " + statusLabel(row.status));
        item.setOnClickListener(v -> { selectedOccurrenceId = row.occurrenceId; recordReturnScreen = "home"; screen = "record"; render(); });
        add(parent, item, 0, dp(2));
    }

    private void addDoseHistoryCard(LinearLayout parent, DoseOccurrenceEntity row) {
        LinearLayout rowBox = horizontal();
        rowBox.setPadding(dp(12), dp(11), dp(12), dp(11));
        rowBox.setBackground(ui.rounded(ui.cream, 14));
        LinearLayout left = vertical();
        left.addView(text(localParts(row.scheduledAtEpochMs).date.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault())) + " · " + timeAt(row.scheduledAtEpochMs).format(TIME), 14, ui.textPrimary, true));
        if (row.recordedAtEpochMs != null) {
            left.addView(text("Recorded " + timeAt(row.recordedAtEpochMs).format(TIME), 12, ui.textMuted, false));
        }
        rowBox.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        statusPill(rowBox, statusLabel(row.status), statusBgColor(row.status), statusFgColor(row.status));
        add(parent, rowBox, 0, dp(8));
    }

    private void metricPair(LinearLayout parent, AdherenceSummary summary) {
        LinearLayout metrics = horizontal();
        metrics.setGravity(Gravity.TOP);

        LinearLayout rate = vertical();
        rate.setPadding(dp(12), dp(10), dp(12), dp(10));
        rate.setBackground(ui.rounded(ui.cream, 14));
        String rateValue = summary.hasRecordedOutcomes() ? String.format(Locale.getDefault(), "%.0f%%", summary.reportedTakingRatePercent().orElse(0)) : "—";
        add(rate, text(rateValue, 26, ui.deepForest, true), 0, dp(2));
        TextView rateLabel = text("Reported taking", 13, ui.textPrimary, true);
        rateLabel.setMaxLines(1);
        rateLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(rate, rateLabel, 0, dp(2));
        rate.addView(text(summary.hasRecordedOutcomes() ? summary.getTaken() + " of " + summary.getRecordedOutcomes() + " recorded" : "No outcomes yet", 12, ui.textSecondary, false));

        LinearLayout coverage = vertical();
        coverage.setPadding(dp(12), dp(10), dp(12), dp(10));
        coverage.setBackground(ui.rounded(ui.cream, 14));
        String coverageValue = summary.hasScheduledDoses() ? String.format(Locale.getDefault(), "%.0f%%", summary.recordingCoveragePercent().orElse(0)) : "—";
        add(coverage, text(coverageValue, 26, ui.forestGreen, true), 0, dp(2));
        TextView covLabel = text("Doses recorded", 13, ui.textPrimary, true);
        covLabel.setMaxLines(1);
        covLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        add(coverage, covLabel, 0, dp(2));
        coverage.addView(text(summary.getRecordedOutcomes() + " of " + summary.getEligibleDue() + " due doses", 12, ui.textSecondary, false));

        metrics.addView(rate, new LinearLayout.LayoutParams(0, -1, 1));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1);
        cp.leftMargin = dp(10);
        metrics.addView(coverage, cp);
        add(parent, metrics, 0, dp(12));
    }

    private void adherenceProgressBar(LinearLayout parent, AdherenceSummary summary) {
        double pct = summary.hasRecordedOutcomes() ? summary.reportedTakingRatePercent().orElse(0) : 0;
        int clamped = Math.max(0, Math.min(100, (int) Math.round(pct)));
        FrameLayout track = new FrameLayout(this);
        track.setBackground(ui.roundedBorder(ui.softSage, ui.divider, 1, 8));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(-1, dp(10));
        trackParams.bottomMargin = dp(12);
        if (clamped > 0) {
            LinearLayout row = horizontal();
            View fill = new View(this);
            fill.setBackground(ui.rounded(ui.success, 8));
            row.addView(fill, new LinearLayout.LayoutParams(0, dp(10), clamped));
            if (clamped < 100) {
                row.addView(new View(this), new LinearLayout.LayoutParams(0, dp(10), 100 - clamped));
            }
            track.addView(row, new FrameLayout.LayoutParams(-1, -1));
        }
        parent.addView(track, trackParams);
    }

    private void compactSummaryPills(LinearLayout parent, AdherenceSummary summary) {
        LinearLayout row = horizontal();
        statusPill(row, "Taken " + summary.getTaken(), ui.takenSurface, ui.deepForest);
        View g1 = new View(this);
        row.addView(g1, new LinearLayout.LayoutParams(dp(6), 1));
        statusPill(row, "Not taken " + summary.getMarkedNotTaken(), ui.missedSurface, ui.textPrimary);
        View g2 = new View(this);
        row.addView(g2, new LinearLayout.LayoutParams(dp(6), 1));
        statusPill(row, "Open " + summary.getUnconfirmed(), ui.neutralSurface, ui.textSecondary);
        add(parent, row, 0, dp(10));
    }

    private void statusPill(LinearLayout parent, String label, int bgColor, int fgColor) {
        TextView pill = text(label, 12, fgColor, true);
        pill.setSingleLine(true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(9), dp(5), dp(9), dp(5));
        pill.setBackground(ui.rounded(bgColor, 999));
        parent.addView(pill, new LinearLayout.LayoutParams(-2, -2));
    }

    private int statusBgColor(String status) {
        if ("TAKEN".equals(status)) return ui.mint;
        if ("MARKED_NOT_TAKEN".equals(status)) return ui.missedSurface;
        return ui.neutralSurface;
    }

    private int statusFgColor(String status) {
        if ("TAKEN".equals(status)) return ui.deepForest;
        if ("MARKED_NOT_TAKEN".equals(status)) return ui.textPrimary;
        return ui.textSecondary;
    }

    private void addHairline(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(ui.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        parent.addView(line, lp);
    }

    private void countRow(LinearLayout parent, String label, int count, int color) {
        LinearLayout row = horizontal();
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        row.setBackground(ui.rounded(color, 12));
        row.addView(text(label, 14, ui.textPrimary, false), new LinearLayout.LayoutParams(0, dp(28), 1));
        TextView n = text(String.valueOf(count), 15, ui.deepForest, true);
        n.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.addView(n);
        add(parent, row, 0, dp(6));
    }

    private void infoCard(LinearLayout parent, String title, String message) {
        LinearLayout card = vertical();
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(ui.rounded(ui.softSage, 18));
        add(card, text(title, 16, ui.deepForest, true), 0, dp(4));
        add(card, text(message, 14, ui.textSecondary, false), 0, 0);
        add(parent, card, 0, dp(12));
    }

    // Creates and attaches the card; callers add content to it and must not attach it again.
    private LinearLayout whiteCard(LinearLayout parent) {
        LinearLayout card = vertical();
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        card.setBackground(ui.rounded(ui.surface, 20));
        card.setElevation(dp(1));
        add(parent, card, 0, dp(14));
        return card;
    }

    private void sectionHeading(LinearLayout parent, String title, @Nullable String trailing) {
        LinearLayout row = horizontal();
        row.setPadding(0, dp(6), 0, dp(2));
        TextView left = text(title, 16, ui.deepForest, true);
        row.addView(left, new LinearLayout.LayoutParams(0, dp(36), 1));
        if (trailing != null) {
            TextView right = text(trailing, 13, ui.textSecondary, false);
            right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            row.addView(right);
        }
        add(parent, row, 0, dp(6));
    }

    private void labelValue(LinearLayout parent, String label, String value) {
        add(parent, text(label, 13, ui.textMuted, false), 0, dp(2));
        add(parent, text(value, 15, ui.textPrimary, true), 0, dp(10));
    }

    private void addText(LinearLayout parent, String value, int size, int color, boolean bold, int left, int bottom) {
        add(parent, text(value, size, color, bold), left, dp(bottom));
    }

    private void chip(LinearLayout parent, String value, int color) {
        boolean dark = color == ui.deepForest || color == ui.forestGreen || color == ui.success;
        TextView chip = text(value, 12, dark ? ui.surface : ui.textPrimary, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(12), dp(5), dp(12), dp(5));
        chip.setMinHeight(dp(32));
        chip.setBackground(ui.rounded(color, 999));
        parent.addView(chip, new LinearLayout.LayoutParams(-2, dp(34)));
    }

    private void actionButton(LinearLayout parent, String label, boolean primary, Runnable action) {
        Button button = baseButton(label, primary);
        button.setOnClickListener(v -> action.run());
        add(parent, button, 0, dp(8));
    }

    private Button baseButton(String label, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextSize(15 * textScale);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setTextColor(primary ? ui.surface : ui.forestGreen);
        button.setMinHeight(dp(50));
        button.setPadding(dp(14), dp(8), dp(14), dp(8));
        button.setBackgroundResource(primary ? R.drawable.bg_button_primary : R.drawable.bg_button_secondary);
        button.setStateListAnimator(null);
        button.setFocusable(true);
        button.setContentDescription(label);
        return button;
    }

    private void textAction(LinearLayout parent, String label, Runnable action) {
        TextView button = text(label, 13, ui.forestGreen, true);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(44));
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setFocusable(true);
        button.setClickable(true);
        button.setContentDescription(label);
        button.setOnClickListener(v -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
    }

    private void showChoiceDialog(String title, String[] options, java.util.function.IntConsumer onSelect) {
        new AlertDialog.Builder(this, R.style.MedoraAlertDialog)
                .setTitle(title)
                .setItems(options, (d, which) -> onSelect.accept(which))
                .show();
    }

    private void showDesignDialog(String title, String message, String primaryLabel, String secondaryLabel,
                                  Runnable primaryAction, @Nullable Runnable secondaryAction) {
        Dialog dialog = new Dialog(this);
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackgroundColor(0x66174638);
        LinearLayout card = vertical();
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        card.setBackground(ui.rounded(ui.surface, 22));
        add(card, text(title, 20, ui.deepForest, true), 0, dp(8));
        add(card, text(message, 14, ui.textSecondary, false), 0, dp(16));
        actionButton(card, primaryLabel, true, () -> { dialog.dismiss(); if (primaryAction != null) primaryAction.run(); });
        actionButton(card, secondaryLabel, false, () -> { dialog.dismiss(); if (secondaryAction != null) secondaryAction.run(); });
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        cp.setMargins(dp(20), dp(20), dp(20), dp(20));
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
        EditText input = new EditText(this);
        input.setTextSize(15 * textScale);
        input.setTextColor(ui.textPrimary);
        input.setHintTextColor(ui.textMuted);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        input.setMinHeight(dp(50));
        input.setBackgroundResource(R.drawable.bg_medora_input);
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
    private int dp(int value) { return ui.dp(value); }
    private GradientDrawable round(int color, int radius) {
        if (color == ui.surface) return ui.roundedBorder(color, ui.divider, 1, radius);
        return ui.rounded(color, radius);
    }
    private GradientDrawable circle(int color) { return ui.circle(color); }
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
        if (calendarDayTimeline != null) {
            DoseOccurrenceEntity calEntity = calendarDayTimeline.entitiesByOccurrenceId.get(id);
            if (calEntity != null) return calEntity;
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
        List<DaySummary> monthDays = new ArrayList<>();
        Map<String,List<MedicationScheduleEntity>> schedules = new HashMap<>();
        Map<String,List<DoseOccurrenceEntity>> history = new HashMap<>();
        Map<String,Integer> stockRemaining = new HashMap<>();
        Map<String,RoomStockRepository.StockSummary> stockSummaries = new HashMap<>();
        List<MedicationAdherenceBreakdown> weekBreakdowns = new ArrayList<>();
        List<MedicationAdherenceBreakdown> monthBreakdowns = new ArrayList<>();
        AdherenceSummary weekSummary = emptySummary();
        AdherenceSummary previousWeekSummary = emptySummary();
        AdherenceSummary monthSummary = emptySummary();
        AdherenceSummary previousMonthSummary = emptySummary();
        int activeCount, pausedCount;
        static AdherenceSummary emptySummary() { return new AdherenceSummary(0,0,0,0); }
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
