package com.medora.app.domain;

import java.time.LocalDate;

/** Immutable stock status and refill prediction snapshot for one medication. */
public final class RefillPrediction {
    public enum StockLevel {
        NO_ESTIMATE,
        SUFFICIENT,
        LOW,
        CRITICAL,
        DEPLETED,
        COVERED_THROUGH_END_DATE
    }

    private final Integer remainingUnits;
    private final int scheduledDailyUnits;
    private final int leadDays;
    private final StockLevel level;
    private final Integer estimatedDaysRemaining;
    private final LocalDate predictedRunOutDate;
    private final LocalDate suggestedRefillDate;
    private final LocalDate courseEndDate;
    private final boolean coveredThroughEndDate;
    private final Double observedDailyUnits;
    private final Integer observedDaysRemaining;

    public RefillPrediction(
            Integer remainingUnits,
            int scheduledDailyUnits,
            int leadDays,
            StockLevel level,
            Integer estimatedDaysRemaining,
            LocalDate predictedRunOutDate,
            LocalDate suggestedRefillDate,
            LocalDate courseEndDate,
            boolean coveredThroughEndDate,
            Double observedDailyUnits,
            Integer observedDaysRemaining) {
        this.remainingUnits = remainingUnits;
        this.scheduledDailyUnits = scheduledDailyUnits;
        this.leadDays = leadDays;
        this.level = level;
        this.estimatedDaysRemaining = estimatedDaysRemaining;
        this.predictedRunOutDate = predictedRunOutDate;
        this.suggestedRefillDate = suggestedRefillDate;
        this.courseEndDate = courseEndDate;
        this.coveredThroughEndDate = coveredThroughEndDate;
        this.observedDailyUnits = observedDailyUnits;
        this.observedDaysRemaining = observedDaysRemaining;
    }

    public Integer getRemainingUnits() { return remainingUnits; }
    public int getScheduledDailyUnits() { return scheduledDailyUnits; }
    public int getLeadDays() { return leadDays; }
    public StockLevel getLevel() { return level; }
    public Integer getEstimatedDaysRemaining() { return estimatedDaysRemaining; }
    public LocalDate getPredictedRunOutDate() { return predictedRunOutDate; }
    public LocalDate getSuggestedRefillDate() { return suggestedRefillDate; }
    public LocalDate getCourseEndDate() { return courseEndDate; }
    public boolean isCoveredThroughEndDate() { return coveredThroughEndDate; }
    public Double getObservedDailyUnits() { return observedDailyUnits; }
    public Integer getObservedDaysRemaining() { return observedDaysRemaining; }

    public boolean needsAttention() {
        return level == StockLevel.LOW || level == StockLevel.CRITICAL || level == StockLevel.DEPLETED;
    }
}
