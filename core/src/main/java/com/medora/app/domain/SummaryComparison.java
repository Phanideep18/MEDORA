package com.medora.app.domain;

/** Conservative comparability rule for descriptive period-to-period summaries. */
public final class SummaryComparison {
    private SummaryComparison() {}

    public static boolean areComparable(AdherenceSummary current, int currentDays,
            AdherenceSummary previous, int previousDays) {
        if (current == null || previous == null || currentDays <= 0 || previousDays <= 0) return false;
        return currentDays == previousDays
                && current.hasScheduledDoses() && previous.hasScheduledDoses()
                && current.getEligibleDue() == previous.getEligibleDue()
                && current.hasRecordedOutcomes() && previous.hasRecordedOutcomes();
    }
}
