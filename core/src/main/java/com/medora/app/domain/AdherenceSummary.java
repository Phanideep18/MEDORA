package com.medora.app.domain;

import java.util.OptionalDouble;

/** Descriptive user-reported outcomes and coverage; never verified ingestion. */
public final class AdherenceSummary {
    private final int taken;
    private final int markedNotTaken;
    private final int unconfirmed;
    private final int eligibleDue;

    public AdherenceSummary(int taken, int markedNotTaken, int unconfirmed, int eligibleDue) {
        if (taken < 0 || markedNotTaken < 0 || unconfirmed < 0 || eligibleDue < 0)
            throw new IllegalArgumentException("Counts cannot be negative");
        if (taken + markedNotTaken + unconfirmed != eligibleDue)
            throw new IllegalArgumentException("Dose outcome counts must equal eligible due occurrences");
        this.taken = taken;
        this.markedNotTaken = markedNotTaken;
        this.unconfirmed = unconfirmed;
        this.eligibleDue = eligibleDue;
    }

    public int getTaken() { return taken; }
    public int getMarkedNotTaken() { return markedNotTaken; }
    public int getUnconfirmed() { return unconfirmed; }
    public int getEligibleDue() { return eligibleDue; }
    public int getRecordedOutcomes() { return taken + markedNotTaken; }
    public boolean hasScheduledDoses() { return eligibleDue > 0; }
    public boolean hasRecordedOutcomes() { return getRecordedOutcomes() > 0; }
    public OptionalDouble reportedTakingRatePercent() {
        int recorded = getRecordedOutcomes();
        return recorded == 0 ? OptionalDouble.empty() : OptionalDouble.of(100.0 * taken / recorded);
    }
    public OptionalDouble recordingCoveragePercent() {
        return eligibleDue == 0 ? OptionalDouble.empty() : OptionalDouble.of(100.0 * getRecordedOutcomes() / eligibleDue);
    }
}
