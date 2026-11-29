package com.medora.app.domain;

import java.time.Instant;

/** Conflict policy for syncing a reported dose outcome across a device and its private account. */
public final class DoseOutcomeMergePolicy {
    public static final class Decision {
        private final DoseStatus status;
        private final Instant recordedAt;
        private final boolean preferRemote;

        private Decision(DoseStatus status, Instant recordedAt, boolean preferRemote) {
            this.status = status;
            this.recordedAt = recordedAt;
            this.preferRemote = preferRemote;
        }
        public DoseStatus getStatus() { return status; }
        public Instant getRecordedAt() { return recordedAt; }
        public boolean prefersRemote() { return preferRemote; }
    }

    private DoseOutcomeMergePolicy() {}

    /** An unconfirmed copy never replaces a recorded outcome; newer explicit reports win. */
    public static Decision choose(DoseStatus local, Instant localRecordedAt,
            DoseStatus remote, Instant remoteRecordedAt) {
        boolean localRecorded = isRecorded(local, localRecordedAt);
        boolean remoteRecorded = isRecorded(remote, remoteRecordedAt);
        if (localRecorded && !remoteRecorded) return new Decision(local, localRecordedAt, false);
        if (remoteRecorded && !localRecorded) return new Decision(remote, remoteRecordedAt, true);
        if (localRecorded && remoteRecorded && remoteRecordedAt.isAfter(localRecordedAt)) {
            return new Decision(remote, remoteRecordedAt, true);
        }
        return new Decision(local, localRecorded ? localRecordedAt : null, false);
    }

    private static boolean isRecorded(DoseStatus status, Instant recordedAt) {
        return status != null && status != DoseStatus.UNCONFIRMED && recordedAt != null;
    }
}
