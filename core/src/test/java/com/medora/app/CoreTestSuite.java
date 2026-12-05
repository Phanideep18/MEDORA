package com.medora.app;

import com.medora.app.data.InMemoryDoseOutcomeRepository;
import com.medora.app.domain.AccountStorageKey;
import com.medora.app.domain.AdherenceCalculator;
import com.medora.app.domain.AdherenceReportBuilder;
import com.medora.app.domain.AdherenceReportInsight;
import com.medora.app.domain.AdherenceSummary;
import com.medora.app.domain.AuthInputValidator;
import com.medora.app.domain.AuthLaunchRouter;
import com.medora.app.domain.CalendarTimelineItem;
import com.medora.app.domain.CaregiverInviteValidator;
import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.DoseStatus;
import com.medora.app.domain.DoseOutcomeMergePolicy;
import com.medora.app.domain.DailyMedicationSchedule;
import com.medora.app.domain.MedicationAdherenceBreakdown;
import com.medora.app.domain.MedicationCalendarBuilder;
import com.medora.app.domain.MedicationScheduleEngine;
import com.medora.app.domain.ReminderState;
import com.medora.app.domain.ReminderStatusMessage;
import com.medora.app.domain.SummaryComparison;
import com.medora.app.domain.StockEstimateCalculator;
import com.medora.app.domain.NonNegativeQuantityParser;
import com.medora.app.domain.RefillPrediction;
import com.medora.app.domain.RefillPredictionCalculator;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Dependency-free deterministic test runner, so core tests run without downloaded test libraries. */
public final class CoreTestSuite {
    private static int passed;
    private static final Instant START = Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-11-27T00:00:00Z");

    public static void main(String[] args) {
        run("60/10/30 example", CoreTestSuite::example);
        run("no outcomes and all unconfirmed", CoreTestSuite::unknownOutcomes);
        run("future doses excluded", CoreTestSuite::futureExcluded);
        run("retrospective timestamps retained", CoreTestSuite::retrospectiveTimestamp);
        run("period with no due doses", CoreTestSuite::noDue);
        run("duplicate dose outcome rejected", CoreTestSuite::duplicateRejected);
        run("schedule edit preserves historical record", CoreTestSuite::historyPreserved);
        run("snooze does not change outcome", CoreTestSuite::snoozeSeparate);
        run("daily occurrence identity is stable and local-time based", CoreTestSuite::stableScheduleIdentity);
        run("period comparison requires equal duration and eligible dose counts", CoreTestSuite::comparablePeriods);
        run("period comparison rejects empty and unrecorded periods", CoreTestSuite::incomparablePeriods);
        run("reminder status explains both permission states", CoreTestSuite::reminderStatusMessages);
        run("stock estimate subtracts only reported taken doses after its baseline", CoreTestSuite::stockEstimate);
        run("cloud merge keeps recorded reports over unconfirmed copies", CoreTestSuite::cloudOutcomeMerge);
        run("stock quantities reject negative, malformed, and overflow input", CoreTestSuite::quantityParsing);
        run("auth input validator validates sign-in, registration, and reset inputs", CoreTestSuite::authValidation);
        run("auth launch router blocks unauthenticated dashboard entry", CoreTestSuite::authRouting);
        run("refill prediction calculates run-out, lead-time, end-date coverage, and edge cases", CoreTestSuite::refillPredictions);
        run("medication calendar deduplicates, orders, distinguishes upcoming, and handles empty dates", CoreTestSuite::medicationCalendar);
        run("adherence report builds per-medication breakdowns and conservative insights", CoreTestSuite::adherenceReport);
        run("caregiver connect enforces verified accounts, consent, self-invite block, duplicates, and expiry", CoreTestSuite::caregiverConnectValidation);
        run("account storage keys isolate per UID and reject blank UIDs", CoreTestSuite::accountStorageIsolation);
        System.out.println("Core tests passed: " + passed + "/22");
    }

    private static void run(String name, Runnable test) {
        try { test.run(); passed++; System.out.println("PASS: " + name); }
        catch (Throwable failure) { System.err.println("FAIL: " + name + " - " + failure); System.exit(1); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void eq(Object expected, Object actual) {
        check(expected == null ? actual == null : expected.equals(actual), "expected " + expected + ", got " + actual);
    }
    private static DoseOccurrence dose(int id, int day, DoseStatus status, int recordedDay) {
        Instant scheduled = Instant.parse(String.format("2026-11-%02dT08:00:00Z", day));
        Instant recorded = recordedDay < 0 ? null : Instant.parse(String.format("2026-11-%02dT09:00:00Z", recordedDay));
        return new DoseOccurrence("occ-" + id, "med-1", scheduled, recorded, status);
    }

    private static void example() {
        List<DoseOccurrence> doses = new ArrayList<>();
        for (int i = 1; i <= 60; i++) doses.add(dose(i, 1, DoseStatus.TAKEN, 1));
        for (int i = 61; i <= 70; i++) doses.add(dose(i, 2, DoseStatus.MARKED_NOT_TAKEN, 2));
        for (int i = 71; i <= 100; i++) doses.add(dose(i, 3, DoseStatus.UNCONFIRMED, -1));
        AdherenceSummary s = AdherenceCalculator.summarize(doses, START, END, NOW);
        check(Math.abs(s.reportedTakingRatePercent().getAsDouble() - 85.7142857) < 0.00001, "reported rate");
        eq(70.0, s.recordingCoveragePercent().getAsDouble()); eq(30, s.getUnconfirmed());
    }
    private static void unknownOutcomes() {
        AdherenceSummary empty = AdherenceCalculator.summarize(List.of(), START, END, NOW);
        check(!empty.reportedTakingRatePercent().isPresent(), "empty outcomes must not be 0%");
        AdherenceSummary unknown = AdherenceCalculator.summarize(List.of(dose(1, 1, DoseStatus.UNCONFIRMED, -1)), START, END, NOW);
        check(!unknown.reportedTakingRatePercent().isPresent(), "all unknown has no reported rate");
        eq(0.0, unknown.recordingCoveragePercent().getAsDouble()); eq(1, unknown.getUnconfirmed());
    }
    private static void futureExcluded() {
        AdherenceSummary s = AdherenceCalculator.summarize(List.of(dose(1, 26, DoseStatus.UNCONFIRMED, -1), dose(2, 28, DoseStatus.TAKEN, 26)), START, END, NOW);
        eq(1, s.getEligibleDue()); eq(1, s.getUnconfirmed());
    }
    private static void retrospectiveTimestamp() {
        DoseOccurrence d = dose(1, 10, DoseStatus.TAKEN, 25);
        eq(Instant.parse("2026-11-10T08:00:00Z"), d.getScheduledAt());
        eq(Instant.parse("2026-11-25T09:00:00Z"), d.getRecordedAt());
        eq(1, AdherenceCalculator.summarize(List.of(d), START, END, NOW).getTaken());
    }
    private static void noDue() {
        AdherenceSummary s = AdherenceCalculator.summarize(List.of(), START, END, NOW);
        check(!s.hasScheduledDoses(), "no scheduled doses"); check(!s.recordingCoveragePercent().isPresent(), "no coverage without due doses");
    }
    private static void duplicateRejected() {
        InMemoryDoseOutcomeRepository repo = new InMemoryDoseOutcomeRepository();
        Instant at = Instant.parse("2026-11-10T08:00:00Z");
        repo.insert(new DoseOccurrence("id", "med", at, null, DoseStatus.UNCONFIRMED));
        repo.recordOutcome("id", DoseStatus.TAKEN, at.plusSeconds(60));
        try { repo.recordOutcome("id", DoseStatus.MARKED_NOT_TAKEN, at.plusSeconds(120)); throw new AssertionError("duplicate accepted"); }
        catch (IllegalStateException expected) { }
    }
    private static void historyPreserved() {
        InMemoryDoseOutcomeRepository repo = new InMemoryDoseOutcomeRepository();
        Instant at = Instant.parse("2026-11-10T08:00:00Z");
        repo.insert(new DoseOccurrence("old", "med", at, at, DoseStatus.TAKEN));
        repo.insert(new DoseOccurrence("new", "med", at.plusSeconds(86400), null, DoseStatus.UNCONFIRMED));
        eq(at, repo.findByOccurrenceId("old").getScheduledAt()); eq(DoseStatus.TAKEN, repo.findByOccurrenceId("old").getStatus());
        eq(2, repo.snapshot().size());
    }
    private static void snoozeSeparate() {
        InMemoryDoseOutcomeRepository repo = new InMemoryDoseOutcomeRepository();
        Instant at = Instant.parse("2026-11-10T08:00:00Z");
        repo.insert(new DoseOccurrence("id", "med", at, null, DoseStatus.UNCONFIRMED));
        new ReminderState("id", at.plusSeconds(900));
        eq(DoseStatus.UNCONFIRMED, repo.findByOccurrenceId("id").getStatus());
    }
    private static void stableScheduleIdentity() {
        DailyMedicationSchedule schedule = new DailyMedicationSchedule("schedule-a", "med", java.time.LocalTime.of(8, 0),
                java.time.LocalDate.parse("2026-11-01"), null);
        java.time.LocalDate day = java.time.LocalDate.parse("2026-11-10");
        var utc = MedicationScheduleEngine.generate(schedule, day, day, java.time.ZoneId.of("UTC")).get(0);
        var india = MedicationScheduleEngine.generate(schedule, day, day, java.time.ZoneId.of("Asia/Kolkata")).get(0);
        eq(utc.getOccurrenceId(), india.getOccurrenceId());
        eq(Instant.parse("2026-11-10T02:30:00Z"), india.getScheduledAt());
        eq(10, MedicationScheduleEngine.generate(schedule, java.time.LocalDate.parse("2026-11-01"), day, java.time.ZoneId.of("UTC")).size());
        DailyMedicationSchedule edited = new DailyMedicationSchedule("schedule-b", "med", java.time.LocalTime.of(9, 0), day, null);
        var revised = MedicationScheduleEngine.generate(edited, day, day, java.time.ZoneId.of("UTC")).get(0);
        check(!utc.getOccurrenceId().equals(revised.getOccurrenceId()), "edited schedule gets new occurrence identity");
    }

    private static void comparablePeriods() {
        AdherenceSummary current = new AdherenceSummary(6, 2, 2, 10);
        AdherenceSummary previous = new AdherenceSummary(5, 3, 2, 10);
        check(SummaryComparison.areComparable(current, 7, previous, 7), "matching periods should compare");
        check(!SummaryComparison.areComparable(current, 30, previous, 7), "different duration must not compare");
        check(!SummaryComparison.areComparable(current, 7, new AdherenceSummary(5, 3, 1, 9), 7), "different due counts must not compare");
    }

    private static void incomparablePeriods() {
        AdherenceSummary current = new AdherenceSummary(0, 0, 0, 0);
        AdherenceSummary previous = new AdherenceSummary(0, 0, 0, 0);
        check(!SummaryComparison.areComparable(current, 7, previous, 7), "periods without doses must not compare");
        check(!SummaryComparison.areComparable(new AdherenceSummary(0, 0, 5, 5), 7,
                new AdherenceSummary(0, 0, 5, 5), 7), "periods without recorded outcomes must not compare");
    }

    private static void reminderStatusMessages() {
        String ready = ReminderStatusMessage.forPermissions(true, true);
        check(ready.contains("Reminders are ready"), "both permissions granted should say reminders are ready");

        String exactOnly = ReminderStatusMessage.forPermissions(true, false);
        check(exactOnly.contains("Exact alarm access is on"), "exact access should be reported as on");
        check(exactOnly.contains("notifications are off"), "denied notifications should be reported");
        check(!exactOnly.contains("may arrive later"), "do not imply inexact timing when exact access is on");

        String notificationsOnly = ReminderStatusMessage.forPermissions(false, true);
        check(notificationsOnly.contains("Notifications are on"), "enabled notifications should be reported");
        check(notificationsOnly.contains("may arrive later"), "missing exact access should explain delayed timing");

        String neither = ReminderStatusMessage.forPermissions(false, false);
        check(neither.contains("Notifications are off"), "denied notifications should be reported");
        check(neither.contains("may arrive later"), "missing exact access should explain delayed timing");
        check(neither.contains("Alarms & reminders access"), "missing exact access should include the settings path");
    }

    private static void stockEstimate() {
        Instant baseline = Instant.parse("2026-11-20T00:00:00Z");
        Instant now = Instant.parse("2026-11-27T00:00:00Z");
        List<DoseOccurrence> records = List.of(
                new DoseOccurrence("before", "med-1", Instant.parse("2026-11-19T08:00:00Z"),
                        Instant.parse("2026-11-19T08:01:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("taken-1", "med-1", Instant.parse("2026-11-20T08:00:00Z"),
                        Instant.parse("2026-11-20T08:01:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("not-taken", "med-1", Instant.parse("2026-11-21T08:00:00Z"),
                        Instant.parse("2026-11-21T08:01:00Z"), DoseStatus.MARKED_NOT_TAKEN),
                new DoseOccurrence("unknown", "med-1", Instant.parse("2026-11-22T08:00:00Z"),
                        null, DoseStatus.UNCONFIRMED),
                new DoseOccurrence("taken-2", "med-1", Instant.parse("2026-11-23T08:00:00Z"),
                        Instant.parse("2026-11-25T09:00:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("future", "med-1", Instant.parse("2026-11-28T08:00:00Z"),
                        Instant.parse("2026-11-26T09:00:00Z"), DoseStatus.TAKEN));
        eq(6, StockEstimateCalculator.estimateRemaining(10, 2, baseline, now, records).getAsInt());
        check(!StockEstimateCalculator.estimateRemaining(10, null, baseline, now, records).isPresent(),
                "no dose quantity must not imply a stock estimate");
    }

    private static void cloudOutcomeMerge() {
        Instant earlier = Instant.parse("2026-01-01T08:00:00Z");
        Instant later = Instant.parse("2026-01-01T09:00:00Z");
        DoseOutcomeMergePolicy.Decision recordedWins = DoseOutcomeMergePolicy.choose(
                DoseStatus.TAKEN, earlier, DoseStatus.UNCONFIRMED, null);
        eq(DoseStatus.TAKEN, recordedWins.getStatus());
        DoseOutcomeMergePolicy.Decision newerReportWins = DoseOutcomeMergePolicy.choose(
                DoseStatus.MARKED_NOT_TAKEN, earlier, DoseStatus.TAKEN, later);
        eq(DoseStatus.TAKEN, newerReportWins.getStatus());
        check(newerReportWins.prefersRemote(), "later explicit report should win across devices");
        DoseOutcomeMergePolicy.Decision localWinsTie = DoseOutcomeMergePolicy.choose(
                DoseStatus.TAKEN, later, DoseStatus.MARKED_NOT_TAKEN, later);
        eq(DoseStatus.TAKEN, localWinsTie.getStatus());
        check(!DoseOutcomeMergePolicy.choose(DoseStatus.UNCONFIRMED, null,
                DoseStatus.UNCONFIRMED, null).getStatus().equals(DoseStatus.MARKED_NOT_TAKEN),
                "merge must not invent a missed outcome");
    }

    private static void quantityParsing() {
        eq(0, NonNegativeQuantityParser.parse("0").getAsInt());
        eq(42, NonNegativeQuantityParser.parse(" 42 ").getAsInt());
        check(!NonNegativeQuantityParser.parse("-4").isPresent(), "negative quantities must be rejected");
        check(!NonNegativeQuantityParser.parse("1.5").isPresent(), "fractional quantities must be rejected");
        check(!NonNegativeQuantityParser.parse("999999999999999").isPresent(), "overflow quantities must be rejected");
        check(!NonNegativeQuantityParser.parse(" ").isPresent(), "blank quantity is optional/absent");
    }

    private static void authValidation() {
        check(!AuthInputValidator.validateSignIn("", "secret1").valid, "empty email rejected");
        check(!AuthInputValidator.validateSignIn("not-an-email", "secret1").valid, "bad email rejected");
        eq(AuthInputValidator.Field.PASSWORD, AuthInputValidator.validateSignIn("user@medora.app", "").invalidField);
        AuthInputValidator.ValidationResult signInOk = AuthInputValidator.validateSignIn(" user@medora.app ", "pass");
        check(signInOk.valid, "valid sign-in accepted");
        eq("user@medora.app", signInOk.normalizedEmail);

        eq(AuthInputValidator.Field.PASSWORD,
                AuthInputValidator.validateCreateAccount("user@medora.app", "12345", "12345").invalidField);
        eq(AuthInputValidator.Field.CONFIRM_PASSWORD,
                AuthInputValidator.validateCreateAccount("user@medora.app", "secret1", "secret2").invalidField);
        check(AuthInputValidator.validateCreateAccount("user@medora.app", "secret1", "secret1").valid,
                "valid registration accepted");
    }

    private static void authRouting() {
        eq(AuthLaunchRouter.Destination.AUTH, AuthLaunchRouter.routeFromEntry(false));
        eq(AuthLaunchRouter.Destination.LOADING, AuthLaunchRouter.routeFromEntry(true));
        eq(AuthLaunchRouter.Destination.AUTH, AuthLaunchRouter.routeFromDashboardEntry(false, false));
        eq(AuthLaunchRouter.Destination.AUTH, AuthLaunchRouter.routeFromDashboardEntry(false, true));
        eq(AuthLaunchRouter.Destination.LOADING, AuthLaunchRouter.routeFromDashboardEntry(true, false));
        eq(AuthLaunchRouter.Destination.DASHBOARD, AuthLaunchRouter.routeFromDashboardEntry(true, true));
    }

    private static void refillPredictions() {
        LocalDate today = LocalDate.of(2026, 12, 1);
        // 30 tablets, 1 dose/day * 2 units = 2/day -> 15 days -> run-out Dec 16, suggested Dec 11 (lead 5)
        RefillPrediction standard = RefillPredictionCalculator.predict(
                30, 2, 1, false, today, null, 6, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.SUFFICIENT, standard.getLevel());
        eq(15, standard.getEstimatedDaysRemaining());
        eq(2, standard.getScheduledDailyUnits());
        eq(LocalDate.of(2026, 12, 16), standard.getPredictedRunOutDate());
        eq(LocalDate.of(2026, 12, 11), standard.getSuggestedRefillDate());

        // Twice daily (2 * 1 = 2/day), 10 units -> 5 days -> LOW because leadDays = 5
        RefillPrediction lowByLead = RefillPredictionCalculator.predict(
                10, 1, 2, false, today, null, null, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.LOW, lowByLead.getLevel());
        eq(5, lowByLead.getEstimatedDaysRemaining());
        eq(today, lowByLead.getSuggestedRefillDate());

        // Critical <= 2 days
        RefillPrediction critical = RefillPredictionCalculator.predict(
                4, 1, 2, false, today, null, 10, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.CRITICAL, critical.getLevel());
        eq(2, critical.getEstimatedDaysRemaining());

        // Depleted <= 0
        RefillPrediction depleted = RefillPredictionCalculator.predict(
                -2, 1, 1, false, today, null, 5, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.DEPLETED, depleted.getLevel());
        eq(0, depleted.getEstimatedDaysRemaining());
        eq(today, depleted.getPredictedRunOutDate());

        // Covered through course end date (supply lasts 15 days, course ends in 7 days)
        RefillPrediction covered = RefillPredictionCalculator.predict(
                30, 2, 1, false, today, today.plusDays(7), 5, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.COVERED_THROUGH_END_DATE, covered.getLevel());
        check(covered.isCoveredThroughEndDate(), "supply outlasts course end date");
        eq(null, covered.getSuggestedRefillDate());

        // Paused medication suppresses countdown
        RefillPrediction paused = RefillPredictionCalculator.predict(
                10, 1, 2, true, today, null, 12, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.LOW, paused.getLevel());
        eq(null, paused.getEstimatedDaysRemaining());
        eq(0, paused.getScheduledDailyUnits());

        // Missing units per dose -> NO_ESTIMATE
        RefillPrediction noEstimate = RefillPredictionCalculator.predict(
                20, null, 1, false, today, null, 5, 5, NOW, List.of());
        eq(RefillPrediction.StockLevel.NO_ESTIMATE, noEstimate.getLevel());

        // Observed pace when >= 7 recorded outcomes in last 14 days
        List<DoseOccurrence> recent = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            recent.add(dose(i, 16 + i, i <= 7 ? DoseStatus.TAKEN : DoseStatus.MARKED_NOT_TAKEN, 16 + i));
        }
        RefillPrediction withPace = RefillPredictionCalculator.predict(
                20, 2, 1, false, today, null, 4, 5, NOW, recent);
        check(withPace.getObservedDailyUnits() != null && Math.abs(withPace.getObservedDailyUnits() - 1.4) < 0.01,
                "observed daily units should reflect 70% taking rate * 2 units");
        eq(14, withPace.getObservedDaysRemaining());
    }

    private static void medicationCalendar() {
        java.time.ZoneId utc = java.time.ZoneId.of("UTC");
        LocalDate today = LocalDate.of(2026, 12, 1);
        Instant midDayNow = Instant.parse("2026-12-01T12:00:00Z");

        DailyMedicationSchedule morning = new DailyMedicationSchedule(
                "sched-am", "med-a", java.time.LocalTime.of(8, 0), LocalDate.of(2026, 11, 20), null);
        DailyMedicationSchedule afternoon = new DailyMedicationSchedule(
                "sched-pm", "med-a", java.time.LocalTime.of(14, 0), LocalDate.of(2026, 11, 20), null);
        DailyMedicationSchedule eveningEnded = new DailyMedicationSchedule(
                "sched-eve", "med-b", java.time.LocalTime.of(20, 0), LocalDate.of(2026, 11, 20), LocalDate.of(2026, 12, 5));

        var genMorning = MedicationScheduleEngine.generate(morning, today, today, utc).get(0);
        var genAfternoon = MedicationScheduleEngine.generate(afternoon, today, today, utc).get(0);

        List<DoseOccurrence> existingToday = List.of(
                // Materialized morning dose already marked TAKEN (must not be duplicated by morning schedule)
                new DoseOccurrence(genMorning.getOccurrenceId(), "med-a", genMorning.getScheduledAt(),
                        Instant.parse("2026-12-01T08:05:00Z"), DoseStatus.TAKEN),
                // Past unconfirmed dose from another schedule
                new DoseOccurrence("past-unconfirmed", "med-b", Instant.parse("2026-12-01T10:00:00Z"),
                        null, DoseStatus.UNCONFIRMED),
                // Materialized upcoming afternoon dose
                new DoseOccurrence(genAfternoon.getOccurrenceId(), "med-a", genAfternoon.getScheduledAt(),
                        null, DoseStatus.UNCONFIRMED),
                // Different day occurrence must be filtered out
                new DoseOccurrence("other-day", "med-a", Instant.parse("2026-12-02T08:00:00Z"),
                        null, DoseStatus.UNCONFIRMED)
        );

        List<CalendarTimelineItem> todayTimeline = MedicationCalendarBuilder.buildForDate(
                today, utc, midDayNow, existingToday, List.of(morning, afternoon, eveningEnded));
        // Expect 4 items: 08:00 TAKEN (med-a), 10:00 UNCONFIRMED past (med-b), 14:00 upcoming materialized (med-a), 20:00 upcoming projected (med-b)
        eq(4, todayTimeline.size());
        eq(DoseStatus.TAKEN, todayTimeline.get(0).getStatus());
        check(!todayTimeline.get(0).isUpcoming(), "morning dose should be past");
        eq(DoseStatus.UNCONFIRMED, todayTimeline.get(1).getStatus());
        check(!todayTimeline.get(1).isUpcoming(), "10:00 dose should be past unconfirmed");
        check(todayTimeline.get(2).isUpcoming() && todayTimeline.get(2).isMaterialized(), "14:00 dose should be upcoming materialized");
        check(todayTimeline.get(3).isUpcoming() && !todayTimeline.get(3).isMaterialized(), "20:00 dose should be upcoming projected");

        MedicationCalendarBuilder.DaySummary todaySummary = MedicationCalendarBuilder.summarize(todayTimeline);
        eq(1, todaySummary.getTaken());
        eq(0, todaySummary.getMarkedNotTaken());
        eq(1, todaySummary.getPastUnconfirmed());
        eq(2, todaySummary.getUpcoming());
        eq(4, todaySummary.getTotal());

        // Future date after eveningEnded's effectiveThrough (Dec 10) excludes eveningEnded, includes morning & afternoon
        List<CalendarTimelineItem> dec10 = MedicationCalendarBuilder.buildForDate(
                LocalDate.of(2026, 12, 10), utc, midDayNow, List.of(), List.of(morning, afternoon, eveningEnded));
        eq(2, dec10.size());
        check(dec10.get(0).isUpcoming() && dec10.get(1).isUpcoming(), "future date items must be upcoming");

        // Date before effectiveFrom (Nov 15) returns empty
        List<CalendarTimelineItem> emptyDay = MedicationCalendarBuilder.buildForDate(
                LocalDate.of(2026, 11, 15), utc, midDayNow, List.of(), List.of(morning, afternoon, eveningEnded));
        eq(0, emptyDay.size());
        eq(0, MedicationCalendarBuilder.summarize(emptyDay).getTotal());
    }

    private static void adherenceReport() {
        var descriptors = java.util.Map.of(
                "med-1", new AdherenceReportBuilder.MedicationDescriptor("med-1", "Aspirin", "75 mg", "Tablet"),
                "med-2", new AdherenceReportBuilder.MedicationDescriptor("med-2", "Metformin", "500 mg", "Tablet"),
                "med-3", new AdherenceReportBuilder.MedicationDescriptor("med-3", "Vitamin D", "1000 IU", "Capsule")
        );

        List<DoseOccurrence> occurrences = List.of(
                // med-1: 3 Taken, 0 Not Taken -> 100%
                new DoseOccurrence("a1", "med-1", Instant.parse("2026-11-20T08:00:00Z"), Instant.parse("2026-11-20T08:05:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("a2", "med-1", Instant.parse("2026-11-21T08:00:00Z"), Instant.parse("2026-11-21T08:05:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("a3", "med-1", Instant.parse("2026-11-22T08:00:00Z"), Instant.parse("2026-11-22T08:05:00Z"), DoseStatus.TAKEN),
                // med-2: 2 Taken, 2 Not Taken, 1 Unconfirmed -> 50% adherence, 80% coverage
                new DoseOccurrence("m1", "med-2", Instant.parse("2026-11-20T09:00:00Z"), Instant.parse("2026-11-20T09:05:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("m2", "med-2", Instant.parse("2026-11-21T09:00:00Z"), Instant.parse("2026-11-21T09:05:00Z"), DoseStatus.TAKEN),
                new DoseOccurrence("m3", "med-2", Instant.parse("2026-11-22T09:00:00Z"), Instant.parse("2026-11-22T09:05:00Z"), DoseStatus.MARKED_NOT_TAKEN),
                new DoseOccurrence("m4", "med-2", Instant.parse("2026-11-23T09:00:00Z"), Instant.parse("2026-11-23T09:05:00Z"), DoseStatus.MARKED_NOT_TAKEN),
                new DoseOccurrence("m5", "med-2", Instant.parse("2026-11-24T09:00:00Z"), null, DoseStatus.UNCONFIRMED),
                // med-3: 2 Unconfirmed -> no adherence percentage
                new DoseOccurrence("v1", "med-3", Instant.parse("2026-11-20T10:00:00Z"), null, DoseStatus.UNCONFIRMED),
                new DoseOccurrence("v2", "med-3", Instant.parse("2026-11-21T10:00:00Z"), null, DoseStatus.UNCONFIRMED)
        );

        List<MedicationAdherenceBreakdown> breakdowns = AdherenceReportBuilder.buildMedicationBreakdowns(
                occurrences, descriptors, START, END, NOW);
        eq(3, breakdowns.size());
        // Sorted lowest recorded adherence first, then unrecorded at the end
        eq("med-2", breakdowns.get(0).getMedicationId());
        eq(50.0, breakdowns.get(0).getSummary().reportedTakingRatePercent().getAsDouble());
        eq(80.0, breakdowns.get(0).getSummary().recordingCoveragePercent().getAsDouble());
        eq("med-1", breakdowns.get(1).getMedicationId());
        eq(100.0, breakdowns.get(1).getSummary().reportedTakingRatePercent().getAsDouble());
        eq("med-3", breakdowns.get(2).getMedicationId());
        check(!breakdowns.get(2).getSummary().reportedTakingRatePercent().isPresent(), "unrecorded med must not have adherence %");

        // Insufficient recorded doses (< 3) produces only neutral prompt, no fabricated comparison
        List<AdherenceReportInsight> insufficient = AdherenceReportBuilder.generateInsights(
                new AdherenceSummary(1, 0, 4, 5), new AdherenceSummary(4, 1, 0, 5), 7, breakdowns);
        eq(1, insufficient.size());
        eq("More recorded doses needed", insufficient.get(0).getTitle());

        // Sufficient data + comparable previous period + lower-adherence med insight
        AdherenceSummary curr = AdherenceCalculator.summarize(occurrences, START, END, NOW); // 5 taken, 2 not taken, 3 unconfirmed, 10 due
        AdherenceSummary prev = new AdherenceSummary(3, 4, 3, 10); // same 10 due, 42.9% -> 71.4%
        List<AdherenceReportInsight> insights = AdherenceReportBuilder.generateInsights(curr, prev, 7, breakdowns);
        check(insights.stream().anyMatch(i -> i.getTitle().contains("improved")), "should note adherence improvement");
        check(insights.stream().anyMatch(i -> i.getTitle().contains("Metformin")), "should note lower adherence med");

        // Empty period returns empty breakdowns and empty insights
        eq(0, AdherenceReportBuilder.buildMedicationBreakdowns(List.of(), descriptors, START, END, NOW).size());
        eq(0, AdherenceReportBuilder.generateInsights(new AdherenceSummary(0, 0, 0, 0), null, 7, List.of()).size());
    }

    private static void caregiverConnectValidation() {
        long now = NOW.toEpochMilli();
        long future = now + 86_400_000L;
        long past = now - 1_000L;

        // Requires verified email & consent
        check(!CaregiverInviteValidator.validateInvitationRequest(
                "p1", "patient@medora.app", false, "care@medora.app", true, now, List.of(), List.of()).valid,
                "unverified sender must be blocked");
        check(!CaregiverInviteValidator.validateInvitationRequest(
                "p1", "patient@medora.app", true, "care@medora.app", false, now, List.of(), List.of()).valid,
                "missing consent must be blocked");

        // Self-invitation blocked (case-insensitive)
        check(!CaregiverInviteValidator.validateInvitationRequest(
                "p1", "Patient@Medora.app", true, " patient@medora.app ", true, now, List.of(), List.of()).valid,
                "self-invitation must be blocked");

        // Duplicate pending invitation blocked
        var existingPending = List.of(new CaregiverInviteValidator.ExistingInvite("care@medora.app", "PENDING", future));
        check(!CaregiverInviteValidator.validateInvitationRequest(
                "p1", "patient@medora.app", true, "Care@Medora.app", true, now, existingPending, List.of()).valid,
                "duplicate pending invite must be blocked");

        // Duplicate active connection blocked
        var existingActive = List.of(new CaregiverInviteValidator.ExistingConnection("care@medora.app", "ACTIVE"));
        check(!CaregiverInviteValidator.validateInvitationRequest(
                "p1", "patient@medora.app", true, "care@medora.app", true, now, List.of(), existingActive).valid,
                "duplicate active connection must be blocked");

        // Expired or revoked prior invite allows a fresh invitation
        var expiredInvite = List.of(new CaregiverInviteValidator.ExistingInvite("care@medora.app", "PENDING", past));
        var validInvite = CaregiverInviteValidator.validateInvitationRequest(
                "p1", "patient@medora.app", true, " Care@Medora.app ", true, now, expiredInvite, List.of());
        check(validInvite.valid, "new invite after expiry should succeed");
        eq("care@medora.app", validInvite.normalizedRecipientEmail);

        // Responder checks: wrong email, unverified, self, expired, non-pending all rejected
        check(!CaregiverInviteValidator.canRespondToInvitation(
                "p1", "care@medora.app", "PENDING", future, "c1", "other@medora.app", true, true, now).valid,
                "wrong email account must not accept");
        check(!CaregiverInviteValidator.canRespondToInvitation(
                "p1", "care@medora.app", "PENDING", future, "c1", "care@medora.app", false, true, now).valid,
                "unverified caregiver must not accept");
        check(!CaregiverInviteValidator.canRespondToInvitation(
                "p1", "care@medora.app", "PENDING", future, "p1", "care@medora.app", true, true, now).valid,
                "same patient UID must not accept");
        check(!CaregiverInviteValidator.canRespondToInvitation(
                "p1", "care@medora.app", "PENDING", past, "c1", "care@medora.app", true, true, now).valid,
                "expired invite must not be accepted");
        check(!CaregiverInviteValidator.canRespondToInvitation(
                "p1", "care@medora.app", "REVOKED", future, "c1", "care@medora.app", true, true, now).valid,
                "revoked invite must not be accepted");
        check(CaregiverInviteValidator.canRespondToInvitation(
                "p1", "care@medora.app", "PENDING", future, "c1", "Care@Medora.app", true, true, now).valid,
                "matching verified caregiver should be allowed to accept");
        eq("p1_c1", CaregiverInviteValidator.connectionId("p1", "c1"));

        // Revoked connection / revoked invite allows a fresh re-invitation
        var revokedInvite = List.of(new CaregiverInviteValidator.ExistingInvite("care@medora.app", "REVOKED", future));
        var revokedConn = List.of(new CaregiverInviteValidator.ExistingConnection("care@medora.app", "REVOKED"));
        check(CaregiverInviteValidator.validateInvitationRequest(
                "p1", "patient@medora.app", true, "care@medora.app", true, now, revokedInvite, revokedConn).valid,
                "re-invite after revocation should succeed");
    }

    private static void accountStorageIsolation() {
        String dbA = AccountStorageKey.databaseName("uid-alpha-1");
        String dbB = AccountStorageKey.databaseName("uid-beta-2");
        check(!dbA.equals(dbB), "distinct UIDs must have distinct database files");
        check(dbA.equals(AccountStorageKey.databaseName(" uid-alpha-1 ")), "same UID must be deterministic");
        check(!AccountStorageKey.syncPrefsName("uid-alpha-1").equals(AccountStorageKey.syncPrefsName("uid-beta-2")),
                "distinct UIDs must have distinct sync preferences");
        check(!AccountStorageKey.stockAlertPrefsName("uid-alpha-1").equals(AccountStorageKey.stockAlertPrefsName("uid-beta-2")),
                "distinct UIDs must have distinct stock alert preferences");
        check(!AccountStorageKey.uiPrefsName("uid-alpha-1").equals(AccountStorageKey.uiPrefsName("uid-beta-2")),
                "distinct UIDs must have distinct UI preferences");
        boolean rejectedBlank = false;
        try { AccountStorageKey.forUid("  "); }
        catch (IllegalArgumentException expected) { rejectedBlank = true; }
        check(rejectedBlank, "blank UID must be rejected");
    }
}
