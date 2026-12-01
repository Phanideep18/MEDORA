package com.medora.app.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Computes per-medication adherence breakdowns and conservative data-driven insights
 * without altering MEDORA's core AdherenceCalculator rules or inventing missing outcomes.
 */
public final class AdherenceReportBuilder {
    public static final class MedicationDescriptor {
        public final String medicationId;
        public final String name;
        public final String dosage;
        public final String dosageForm;

        public MedicationDescriptor(String medicationId, String name, String dosage, String dosageForm) {
            this.medicationId = medicationId;
            this.name = name;
            this.dosage = dosage;
            this.dosageForm = dosageForm;
        }
    }

    private static final int MIN_OUTCOMES_FOR_INSIGHTS = 3;

    private AdherenceReportBuilder() {}

    public static List<MedicationAdherenceBreakdown> buildMedicationBreakdowns(
            Collection<DoseOccurrence> occurrences,
            Map<String, MedicationDescriptor> descriptors,
            Instant startInclusive,
            Instant endExclusive,
            Instant now) {
        Objects.requireNonNull(occurrences, "occurrences");
        Objects.requireNonNull(descriptors, "descriptors");
        Objects.requireNonNull(startInclusive, "startInclusive");
        Objects.requireNonNull(endExclusive, "endExclusive");
        Objects.requireNonNull(now, "now");

        Map<String, List<DoseOccurrence>> byMed = new LinkedHashMap<>();
        for (DoseOccurrence dose : occurrences) {
            Instant scheduled = dose.getScheduledAt();
            if (scheduled.isBefore(startInclusive) || !scheduled.isBefore(endExclusive) || scheduled.isAfter(now)) {
                continue;
            }
            byMed.computeIfAbsent(dose.getMedicationId(), k -> new ArrayList<>()).add(dose);
        }

        List<MedicationAdherenceBreakdown> result = new ArrayList<>();
        for (Map.Entry<String, List<DoseOccurrence>> entry : byMed.entrySet()) {
            MedicationDescriptor info = descriptors.get(entry.getKey());
            if (info == null) continue;
            AdherenceSummary summary = AdherenceCalculator.summarize(entry.getValue(), startInclusive, endExclusive, now);
            if (!summary.hasScheduledDoses()) continue;
            result.add(new MedicationAdherenceBreakdown(
                    info.medicationId, info.name, info.dosage, info.dosageForm, summary));
        }

        result.sort(Comparator
                .comparingDouble((MedicationAdherenceBreakdown b) ->
                        b.getSummary().reportedTakingRatePercent().isPresent()
                                ? b.getSummary().reportedTakingRatePercent().getAsDouble()
                                : 101.0)
                .thenComparing(b -> b.getMedicationName().toLowerCase(Locale.ROOT)));
        return result;
    }

    public static List<AdherenceReportInsight> generateInsights(
            AdherenceSummary current,
            AdherenceSummary previous,
            int periodDays,
            List<MedicationAdherenceBreakdown> breakdowns) {
        List<AdherenceReportInsight> insights = new ArrayList<>();
        if (current == null || !current.hasScheduledDoses()) {
            return insights;
        }

        if (current.getRecordedOutcomes() < MIN_OUTCOMES_FOR_INSIGHTS) {
            insights.add(new AdherenceReportInsight(
                    "More recorded doses needed",
                    "Record at least " + MIN_OUTCOMES_FOR_INSIGHTS
                            + " dose outcomes in this period to unlock trend and medication comparisons.",
                    AdherenceReportInsight.Tone.NEUTRAL));
            return insights;
        }

        double coverage = current.recordingCoveragePercent().orElse(0);
        if (current.getUnconfirmed() == 0) {
            insights.add(new AdherenceReportInsight(
                    "Complete recording coverage",
                    "You recorded an outcome for all " + current.getEligibleDue() + " eligible doses in this period.",
                    AdherenceReportInsight.Tone.POSITIVE));
        } else if (coverage >= 80.0) {
            insights.add(new AdherenceReportInsight(
                    "Consistent recording",
                    String.format(Locale.getDefault(),
                            "You recorded %.0f%% of eligible doses (%d of %d). %d remain Not recorded.",
                            coverage, current.getRecordedOutcomes(), current.getEligibleDue(), current.getUnconfirmed()),
                    AdherenceReportInsight.Tone.POSITIVE));
        } else {
            insights.add(new AdherenceReportInsight(
                    "Unrecorded doses remain",
                    String.format(Locale.getDefault(),
                            "%d of %d eligible doses are Not recorded (%.0f%% coverage). Unrecorded doses are not counted as missed.",
                            current.getUnconfirmed(), current.getEligibleDue(), coverage),
                    AdherenceReportInsight.Tone.ATTENTION));
        }

        if (SummaryComparison.areComparable(current, periodDays, previous, periodDays)) {
            double currAdh = current.reportedTakingRatePercent().getAsDouble();
            double prevAdh = previous.reportedTakingRatePercent().getAsDouble();
            double adhDelta = currAdh - prevAdh;

            double currCov = current.recordingCoveragePercent().getAsDouble();
            double prevCov = previous.recordingCoveragePercent().getAsDouble();
            double covDelta = currCov - prevCov;

            if (adhDelta >= 5.0) {
                insights.add(new AdherenceReportInsight(
                        "Recorded adherence improved",
                        String.format(Locale.getDefault(),
                                "Recorded adherence rose from %.1f%% to %.1f%% (%+.1f percentage points) vs. the previous %d-day period.",
                                prevAdh, currAdh, adhDelta, periodDays),
                        AdherenceReportInsight.Tone.POSITIVE));
            } else if (adhDelta <= -5.0) {
                insights.add(new AdherenceReportInsight(
                        "Recorded adherence declined",
                        String.format(Locale.getDefault(),
                                "Recorded adherence moved from %.1f%% to %.1f%% (%+.1f percentage points) vs. the previous %d-day period.",
                                prevAdh, currAdh, adhDelta, periodDays),
                        AdherenceReportInsight.Tone.ATTENTION));
            } else {
                insights.add(new AdherenceReportInsight(
                        "Steady recorded adherence",
                        String.format(Locale.getDefault(),
                                "Recorded adherence stayed steady at %.1f%% compared to %.1f%% in the previous %d-day period.",
                                currAdh, prevAdh, periodDays),
                        AdherenceReportInsight.Tone.NEUTRAL));
            }

            if (Math.abs(covDelta) >= 5.0) {
                insights.add(new AdherenceReportInsight(
                        covDelta > 0 ? "Recording coverage increased" : "Recording coverage decreased",
                        String.format(Locale.getDefault(),
                                "Recording coverage changed from %.1f%% to %.1f%% (%+.1f percentage points) vs. the previous %d-day period.",
                                prevCov, currCov, covDelta, periodDays),
                        covDelta > 0 ? AdherenceReportInsight.Tone.POSITIVE : AdherenceReportInsight.Tone.ATTENTION));
            }
        }

        if (breakdowns != null) {
            MedicationAdherenceBreakdown lowest = null;
            MedicationAdherenceBreakdown highest = null;
            int eligibleForMedInsight = 0;
            for (MedicationAdherenceBreakdown b : breakdowns) {
                AdherenceSummary s = b.getSummary();
                if (s.getRecordedOutcomes() < MIN_OUTCOMES_FOR_INSIGHTS || !s.reportedTakingRatePercent().isPresent()) {
                    continue;
                }
                eligibleForMedInsight++;
                if (lowest == null || s.reportedTakingRatePercent().getAsDouble()
                        < lowest.getSummary().reportedTakingRatePercent().getAsDouble()) {
                    lowest = b;
                }
                if (highest == null || s.reportedTakingRatePercent().getAsDouble()
                        > highest.getSummary().reportedTakingRatePercent().getAsDouble()) {
                    highest = b;
                }
            }
            if (lowest != null) {
                double lowRate = lowest.getSummary().reportedTakingRatePercent().getAsDouble();
                double highRate = highest.getSummary().reportedTakingRatePercent().getAsDouble();
                boolean meaningfulGap = eligibleForMedInsight >= 2 && (highRate - lowRate) >= 10.0;
                if (meaningfulGap || lowRate < 80.0) {
                    insights.add(new AdherenceReportInsight(
                            "Lower recorded adherence: " + lowest.getMedicationName(),
                            String.format(Locale.getDefault(),
                                    "%s shows %.0f%% recorded adherence (%d Taken of %d recorded in this period).",
                                    lowest.getMedicationName(), lowRate,
                                    lowest.getSummary().getTaken(),
                                    lowest.getSummary().getRecordedOutcomes()),
                            AdherenceReportInsight.Tone.ATTENTION));
                }
            }
        }

        return insights;
    }
}
