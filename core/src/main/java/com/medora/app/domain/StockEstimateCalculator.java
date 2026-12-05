package com.medora.app.domain;

import java.time.Instant;
import java.util.List;
import java.util.OptionalInt;

/** Estimates remaining stock only from user-reported TAKEN outcomes. */
public final class StockEstimateCalculator {
    private StockEstimateCalculator() {}

    public static OptionalInt estimateRemaining(Integer startingUnits, Integer unitsPerDose,
            Instant baselineAt, Instant now, List<DoseOccurrence> occurrences) {
        if (startingUnits == null || unitsPerDose == null || baselineAt == null || now == null
                || startingUnits < 0 || unitsPerDose < 1 || occurrences == null) {
            return OptionalInt.empty();
        }
        long reportedTaken = countReportedTakenSinceBaseline(baselineAt, now, occurrences);
        long remaining = (long) startingUnits - reportedTaken * unitsPerDose;
        return OptionalInt.of((int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, remaining)));
    }

    public static long countReportedTakenSinceBaseline(Instant baselineAt, Instant now, List<DoseOccurrence> occurrences) {
        if (baselineAt == null || now == null || occurrences == null) return 0L;
        return occurrences.stream()
                .filter(dose -> dose.getStatus() == DoseStatus.TAKEN)
                .filter(dose -> !dose.getScheduledAt().isBefore(baselineAt)
                        && !dose.getScheduledAt().isAfter(now))
                .count();
    }
}
