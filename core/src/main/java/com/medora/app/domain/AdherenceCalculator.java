package com.medora.app.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.Objects;

public final class AdherenceCalculator {
    private AdherenceCalculator() {}

    /** Period is [startInclusive, endExclusive); only already-due occurrences are counted. */
    public static AdherenceSummary summarize(Collection<DoseOccurrence> occurrences,
            Instant startInclusive, Instant endExclusive, Instant now) {
        Objects.requireNonNull(occurrences, "occurrences");
        Objects.requireNonNull(startInclusive, "startInclusive");
        Objects.requireNonNull(endExclusive, "endExclusive");
        Objects.requireNonNull(now, "now");
        if (!startInclusive.isBefore(endExclusive)) throw new IllegalArgumentException("Invalid reporting period");
        int taken = 0, notTaken = 0, unconfirmed = 0;
        for (DoseOccurrence dose : occurrences) {
            Instant scheduled = dose.getScheduledAt();
            if (scheduled.isBefore(startInclusive) || !scheduled.isBefore(endExclusive) || scheduled.isAfter(now)) continue;
            switch (dose.getStatus()) {
                case TAKEN: taken++; break;
                case MARKED_NOT_TAKEN: notTaken++; break;
                case UNCONFIRMED: unconfirmed++; break;
            }
        }
        return new AdherenceSummary(taken, notTaken, unconfirmed, taken + notTaken + unconfirmed);
    }
}
