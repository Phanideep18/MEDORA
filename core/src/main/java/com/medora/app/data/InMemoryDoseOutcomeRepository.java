package com.medora.app.data;

import com.medora.app.domain.DoseOccurrence;
import com.medora.app.domain.DoseStatus;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Deterministic repository used by core tests; production storage will use Room. */
public final class InMemoryDoseOutcomeRepository implements DoseOutcomeRepository {
    private final Map<String, DoseOccurrence> occurrences = new LinkedHashMap<>();

    public synchronized void insert(DoseOccurrence occurrence) {
        if (occurrences.containsKey(occurrence.getOccurrenceId()))
            throw new IllegalStateException("Dose occurrence already exists: " + occurrence.getOccurrenceId());
        occurrences.put(occurrence.getOccurrenceId(), occurrence);
    }

    @Override public synchronized DoseOccurrence findByOccurrenceId(String id) { return occurrences.get(id); }

    @Override public synchronized void recordOutcome(String id, DoseStatus status, Instant recordedAt) {
        DoseOccurrence old = occurrences.get(id);
        if (old == null) throw new IllegalArgumentException("Unknown occurrence: " + id);
        if (old.getStatus() != DoseStatus.UNCONFIRMED)
            throw new IllegalStateException("Outcome already recorded for occurrence: " + id);
        if (status == DoseStatus.UNCONFIRMED) throw new IllegalArgumentException("An outcome must be explicitly reported");
        occurrences.put(id, new DoseOccurrence(id, old.getMedicationId(), old.getScheduledAt(), recordedAt, status));
    }

    /** Schedule edits add new occurrences; existing occurrence history is never rewritten. */
    public synchronized Map<String, DoseOccurrence> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(occurrences));
    }
}
