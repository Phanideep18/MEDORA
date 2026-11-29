package com.medora.app.data;

import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.DoseStatus;
import java.time.Instant;

/** Persistence contract; implementations must enforce one outcome per occurrence ID. */
public interface DoseOutcomeRepository {
    DoseOccurrence findByOccurrenceId(String occurrenceId);

    /** Records an explicit user report and retains the original scheduled timestamp. */
    void recordOutcome(String occurrenceId, DoseStatus status, Instant recordedAt);
}
