package com.medora.app.data.cloud;

import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.medora.app.domain.AdherenceSummary;
import com.medora.app.domain.CaregiverInviteValidator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Manages opt-in, UID-bound Caregiver Connect invitations, connections, and read-only
 * weekly adherence summaries in Cloud Firestore. Never exposes private medication records.
 */
public final class CaregiverConnectRepository {
    public static final long INVITATION_TTL_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final long TASK_TIMEOUT_SECONDS = 30L;
    private static final String COL_INVITATIONS = "caregiver_invitations";
    private static final String COL_CONNECTIONS = "caregiver_connections";
    private static final String COL_SUMMARIES = "caregiver_summaries";

    public static final class DayTrendPoint {
        public final String dayLabel;
        public final int taken;
        public final int eligibleDue;

        public DayTrendPoint(String dayLabel, int taken, int eligibleDue) {
            this.dayLabel = dayLabel;
            this.taken = taken;
            this.eligibleDue = eligibleDue;
        }
    }

    public static final class Invitation {
        public final String invitationId;
        public final String patientUid;
        public final String patientEmail;
        public final String patientDisplayName;
        public final String caregiverEmail;
        @Nullable public final String caregiverUid;
        public final String status;
        public final boolean consentConfirmed;
        public final long createdAtEpochMs;
        public final long expiresAtEpochMs;
        public final long updatedAtEpochMs;

        public Invitation(String invitationId, String patientUid, String patientEmail,
                          String patientDisplayName, String caregiverEmail, @Nullable String caregiverUid,
                          String status, boolean consentConfirmed, long createdAtEpochMs,
                          long expiresAtEpochMs, long updatedAtEpochMs) {
            this.invitationId = invitationId;
            this.patientUid = patientUid;
            this.patientEmail = patientEmail;
            this.patientDisplayName = patientDisplayName;
            this.caregiverEmail = caregiverEmail;
            this.caregiverUid = caregiverUid;
            this.status = status;
            this.consentConfirmed = consentConfirmed;
            this.createdAtEpochMs = createdAtEpochMs;
            this.expiresAtEpochMs = expiresAtEpochMs;
            this.updatedAtEpochMs = updatedAtEpochMs;
        }
    }

    public static final class Connection {
        public final String connectionId;
        public final String patientUid;
        public final String patientDisplayName;
        public final String caregiverUid;
        public final String caregiverEmail;
        public final String invitationId;
        public final String status;
        public final long createdAtEpochMs;
        public final long updatedAtEpochMs;

        public Connection(String connectionId, String patientUid, String patientDisplayName,
                          String caregiverUid, String caregiverEmail, String invitationId,
                          String status, long createdAtEpochMs, long updatedAtEpochMs) {
            this.connectionId = connectionId;
            this.patientUid = patientUid;
            this.patientDisplayName = patientDisplayName;
            this.caregiverUid = caregiverUid;
            this.caregiverEmail = caregiverEmail;
            this.invitationId = invitationId;
            this.status = status;
            this.createdAtEpochMs = createdAtEpochMs;
            this.updatedAtEpochMs = updatedAtEpochMs;
        }
    }

    public static final class SharedSummary {
        public final String connectionId;
        public final String patientUid;
        public final String caregiverUid;
        public final String patientDisplayName;
        public final String periodStartIso;
        public final String periodEndIso;
        public final int eligibleDue;
        public final int taken;
        public final int markedNotTaken;
        public final int unconfirmed;
        @Nullable public final Double recordingCoveragePercent;
        @Nullable public final Double reportedAdherencePercent;
        public final List<DayTrendPoint> dailyTrend;
        public final long updatedAtEpochMs;

        public SharedSummary(String connectionId, String patientUid, String caregiverUid,
                             String patientDisplayName, String periodStartIso, String periodEndIso,
                             int eligibleDue, int taken, int markedNotTaken, int unconfirmed,
                             @Nullable Double recordingCoveragePercent, @Nullable Double reportedAdherencePercent,
                             List<DayTrendPoint> dailyTrend, long updatedAtEpochMs) {
            this.connectionId = connectionId;
            this.patientUid = patientUid;
            this.caregiverUid = caregiverUid;
            this.patientDisplayName = patientDisplayName;
            this.periodStartIso = periodStartIso;
            this.periodEndIso = periodEndIso;
            this.eligibleDue = eligibleDue;
            this.taken = taken;
            this.markedNotTaken = markedNotTaken;
            this.unconfirmed = unconfirmed;
            this.recordingCoveragePercent = recordingCoveragePercent;
            this.reportedAdherencePercent = reportedAdherencePercent;
            this.dailyTrend = dailyTrend;
            this.updatedAtEpochMs = updatedAtEpochMs;
        }
    }

    public static final class Overview {
        public final boolean success;
        public final String message;
        public final List<Invitation> sentInvitations;
        public final List<Invitation> incomingInvitations;
        public final List<Connection> patientConnections;
        public final List<Connection> caregiverConnections;

        public Overview(boolean success, String message,
                        List<Invitation> sentInvitations,
                        List<Invitation> incomingInvitations,
                        List<Connection> patientConnections,
                        List<Connection> caregiverConnections) {
            this.success = success;
            this.message = message;
            this.sentInvitations = sentInvitations;
            this.incomingInvitations = incomingInvitations;
            this.patientConnections = patientConnections;
            this.caregiverConnections = caregiverConnections;
        }

        public static Overview error(String message) {
            return new Overview(false, message, Collections.emptyList(), Collections.emptyList(),
                    Collections.emptyList(), Collections.emptyList());
        }
    }

    public static final class OperationResult {
        public final boolean success;
        public final String message;

        private OperationResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }

        public static OperationResult ok(String message) { return new OperationResult(true, message); }
        public static OperationResult fail(String message) { return new OperationResult(false, message); }
    }

    public static final class DashboardResult {
        public final boolean success;
        public final boolean accessRevoked;
        public final String message;
        @Nullable public final SharedSummary summary;

        private DashboardResult(boolean success, boolean accessRevoked, String message, @Nullable SharedSummary summary) {
            this.success = success;
            this.accessRevoked = accessRevoked;
            this.message = message;
            this.summary = summary;
        }

        public static DashboardResult loaded(@Nullable SharedSummary summary, String message) {
            return new DashboardResult(true, false, message, summary);
        }

        public static DashboardResult revoked(String message) {
            return new DashboardResult(false, true, message, null);
        }

        public static DashboardResult fail(String message) {
            return new DashboardResult(false, false, message, null);
        }
    }

    @Nullable private final FirebaseFirestore firestore;

    public CaregiverConnectRepository() {
        firestore = FirestoreProvider.get(null);
    }

    public boolean isConfigured() { return firestore != null; }

    public Overview loadOverview(@Nullable FirebaseUser user) {
        String guard = verifyUser(user);
        if (guard != null) return Overview.error(guard);
        String uid = user.getUid();
        String email = CaregiverInviteValidator.normalizeLowerEmail(user.getEmail());

        try {
            refreshTokenIfNeeded(user, false);
            try {
                return loadOverviewInternal(uid, email);
            } catch (Exception firstFailure) {
                FirebaseFirestoreException ffe = findFirestoreException(firstFailure);
                if (ffe != null && ffe.getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    refreshTokenIfNeeded(user, true);
                    return loadOverviewInternal(uid, email);
                }
                throw firstFailure;
            }
        } catch (Exception failure) {
            return Overview.error(errorMessage(failure, "Could not load caregiver connections."));
        }
    }

    private Overview loadOverviewInternal(String uid, String email) throws Exception {
        QuerySnapshot sentDocs = Tasks.await(
                firestore.collection(COL_INVITATIONS).whereEqualTo("patientUid", uid).get(Source.SERVER),
                TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        QuerySnapshot incomingDocs = Tasks.await(
                firestore.collection(COL_INVITATIONS)
                        .whereEqualTo("caregiverEmail", email)
                        .whereEqualTo("status", CaregiverInviteValidator.STATUS_PENDING)
                        .get(Source.SERVER),
                TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        QuerySnapshot patientConnDocs = Tasks.await(
                firestore.collection(COL_CONNECTIONS).whereEqualTo("patientUid", uid).get(Source.SERVER),
                TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        QuerySnapshot caregiverConnDocs = Tasks.await(
                firestore.collection(COL_CONNECTIONS).whereEqualTo("caregiverUid", uid).get(Source.SERVER),
                TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);

        long now = System.currentTimeMillis();
        List<Invitation> sent = parseInvitations(sentDocs, now);
        List<Invitation> incoming = new ArrayList<>();
        for (Invitation inv : parseInvitations(incomingDocs, now)) {
            if (!uid.equals(inv.patientUid) && CaregiverInviteValidator.STATUS_PENDING.equals(inv.status)) {
                incoming.add(inv);
            }
        }
        List<Connection> asPatient = new ArrayList<>();
        for (Connection c : parseConnections(patientConnDocs)) {
            if (CaregiverInviteValidator.CONNECTION_ACTIVE.equals(c.status)) asPatient.add(c);
        }
        List<Connection> asCaregiver = new ArrayList<>();
        for (Connection c : parseConnections(caregiverConnDocs)) {
            if (CaregiverInviteValidator.CONNECTION_ACTIVE.equals(c.status)) asCaregiver.add(c);
        }

        return new Overview(true, "", sent, incoming, asPatient, asCaregiver);
    }

    public OperationResult sendInvitation(@Nullable FirebaseUser patient, String rawCaregiverEmail, boolean consentConfirmed) {
        String guard = verifyUser(patient);
        if (guard != null) return OperationResult.fail(guard);
        String uid = patient.getUid();
        String senderEmail = CaregiverInviteValidator.normalizeLowerEmail(patient.getEmail());

        try {
            Overview current = loadOverview(patient);
            if (!current.success) return OperationResult.fail(current.message);

            long now = System.currentTimeMillis();
            List<CaregiverInviteValidator.ExistingInvite> existingInvites = new ArrayList<>();
            for (Invitation inv : current.sentInvitations) {
                existingInvites.add(new CaregiverInviteValidator.ExistingInvite(
                        inv.caregiverEmail, inv.status, inv.expiresAtEpochMs));
            }
            List<CaregiverInviteValidator.ExistingConnection> existingConnections = new ArrayList<>();
            for (Connection conn : current.patientConnections) {
                existingConnections.add(new CaregiverInviteValidator.ExistingConnection(
                        conn.caregiverEmail, conn.status));
            }

            CaregiverInviteValidator.ValidationResult validation = CaregiverInviteValidator.validateInvitationRequest(
                    uid, senderEmail, patient.isEmailVerified(), rawCaregiverEmail,
                    consentConfirmed, now, existingInvites, existingConnections);
            if (!validation.valid) return OperationResult.fail(validation.message);

            String invitationId = UUID.randomUUID().toString();
            Map<String, Object> doc = new HashMap<>();
            doc.put("patientUid", uid);
            doc.put("patientEmail", senderEmail);
            doc.put("patientDisplayName", displayNameFor(patient));
            doc.put("caregiverEmail", validation.normalizedRecipientEmail);
            doc.put("caregiverUid", null);
            doc.put("status", CaregiverInviteValidator.STATUS_PENDING);
            doc.put("consentConfirmed", true);
            doc.put("createdAtEpochMs", now);
            doc.put("expiresAtEpochMs", now + INVITATION_TTL_MS);
            doc.put("updatedAtEpochMs", now);

            Tasks.await(firestore.collection(COL_INVITATIONS).document(invitationId).set(doc),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return OperationResult.ok("Invitation sent to " + validation.normalizedRecipientEmail
                    + ". They can accept it inside MEDORA under Profile → Caregiver Connect.");
        } catch (Exception failure) {
            return OperationResult.fail(errorMessage(failure, "Could not send caregiver invitation."));
        }
    }

    public OperationResult respondToInvitation(@Nullable FirebaseUser caregiver, Invitation invitation, boolean accept) {
        String guard = verifyUser(caregiver);
        if (guard != null) return OperationResult.fail(guard);
        if (invitation == null) return OperationResult.fail("Invitation could not be found.");

        long now = System.currentTimeMillis();
        CaregiverInviteValidator.ValidationResult check = CaregiverInviteValidator.canRespondToInvitation(
                invitation.patientUid,
                invitation.caregiverEmail,
                invitation.status,
                invitation.expiresAtEpochMs,
                caregiver.getUid(),
                caregiver.getEmail(),
                caregiver.isEmailVerified(),
                accept,
                now);
        if (!check.valid) return OperationResult.fail(check.message);

        try {
            String nextStatus = accept
                    ? CaregiverInviteValidator.STATUS_ACCEPTED
                    : CaregiverInviteValidator.STATUS_REJECTED;
            Map<String, Object> inviteUpdate = new HashMap<>();
            inviteUpdate.put("status", nextStatus);
            inviteUpdate.put("caregiverUid", caregiver.getUid());
            inviteUpdate.put("updatedAtEpochMs", now);

            // Step 1: update invitation first so Firestore rules see status == 'ACCEPTED' on connection creation.
            Tasks.await(firestore.collection(COL_INVITATIONS).document(invitation.invitationId).update(inviteUpdate),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (!accept) {
                return OperationResult.ok("Invitation declined.");
            }

            String connId = CaregiverInviteValidator.connectionId(invitation.patientUid, caregiver.getUid());
            Map<String, Object> connDoc = new HashMap<>();
            connDoc.put("patientUid", invitation.patientUid);
            connDoc.put("patientDisplayName", invitation.patientDisplayName);
            connDoc.put("caregiverUid", caregiver.getUid());
            connDoc.put("caregiverEmail", check.normalizedRecipientEmail);
            connDoc.put("invitationId", invitation.invitationId);
            connDoc.put("status", CaregiverInviteValidator.CONNECTION_ACTIVE);
            connDoc.put("createdAtEpochMs", now);
            connDoc.put("updatedAtEpochMs", now);

            Tasks.await(firestore.collection(COL_CONNECTIONS).document(connId).set(connDoc),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return OperationResult.ok("Connected as caregiver. You can now view the shared weekly summary.");
        } catch (Exception failure) {
            return OperationResult.fail(errorMessage(failure,
                    accept ? "Could not accept invitation." : "Could not decline invitation."));
        }
    }

    public OperationResult revokePatientAccess(@Nullable FirebaseUser patient,
                                               @Nullable Connection connection,
                                               @Nullable Invitation invitation) {
        String guard = verifyUser(patient);
        if (guard != null) return OperationResult.fail(guard);
        long now = System.currentTimeMillis();

        try {
            if (connection != null) {
                Map<String, Object> connUpdate = new HashMap<>();
                connUpdate.put("status", CaregiverInviteValidator.CONNECTION_REVOKED);
                connUpdate.put("updatedAtEpochMs", now);
                Tasks.await(firestore.collection(COL_CONNECTIONS).document(connection.connectionId).update(connUpdate),
                        TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);

                // Best-effort cleanup of shared summary doc (Firestore rules already deny reads immediately on REVOKED).
                try {
                    Tasks.await(firestore.collection(COL_SUMMARIES).document(connection.connectionId).delete(),
                            TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (Exception ignored) { }

                if (connection.invitationId != null && !connection.invitationId.trim().isEmpty()) {
                    try {
                        Map<String, Object> invUpdate = new HashMap<>();
                        invUpdate.put("status", CaregiverInviteValidator.STATUS_REVOKED);
                        invUpdate.put("updatedAtEpochMs", now);
                        Tasks.await(firestore.collection(COL_INVITATIONS).document(connection.invitationId).update(invUpdate),
                                TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    } catch (Exception ignored) { }
                }
            }
            if (invitation != null && (connection == null || !invitation.invitationId.equals(connection.invitationId))) {
                Map<String, Object> invUpdate = new HashMap<>();
                invUpdate.put("status", CaregiverInviteValidator.STATUS_REVOKED);
                invUpdate.put("updatedAtEpochMs", now);
                Tasks.await(firestore.collection(COL_INVITATIONS).document(invitation.invitationId).update(invUpdate),
                        TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
            return OperationResult.ok("Caregiver access revoked.");
        } catch (Exception failure) {
            return OperationResult.fail(errorMessage(failure, "Could not revoke caregiver access."));
        }
    }

    public OperationResult disconnectAsCaregiver(@Nullable FirebaseUser caregiver, Connection connection) {
        String guard = verifyUser(caregiver);
        if (guard != null) return OperationResult.fail(guard);
        if (connection == null) return OperationResult.fail("Connection not found.");
        try {
            Map<String, Object> update = new HashMap<>();
            update.put("status", CaregiverInviteValidator.CONNECTION_REVOKED);
            update.put("updatedAtEpochMs", System.currentTimeMillis());
            Tasks.await(firestore.collection(COL_CONNECTIONS).document(connection.connectionId).update(update),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return OperationResult.ok("Disconnected from patient.");
        } catch (Exception failure) {
            return OperationResult.fail(errorMessage(failure, "Could not disconnect."));
        }
    }

    public void publishSummaryForActiveConnections(
            @Nullable FirebaseUser patient,
            AdherenceSummary weekSummary,
            List<DayTrendPoint> trendPoints,
            LocalDate periodStart,
            LocalDate periodEnd) {
        if (firestore == null || patient == null || !patient.isEmailVerified() || weekSummary == null) return;
        try {
            QuerySnapshot docs = Tasks.await(
                    firestore.collection(COL_CONNECTIONS)
                            .whereEqualTo("patientUid", patient.getUid())
                            .get(Source.SERVER),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (docs.isEmpty()) return;

            long now = System.currentTimeMillis();
            String displayName = displayNameFor(patient);
            List<Map<String, Object>> trendList = new ArrayList<>();
            if (trendPoints != null) {
                for (DayTrendPoint pt : trendPoints) {
                    Map<String, Object> item = new HashMap<>();
                    item.put("dayLabel", pt.dayLabel);
                    item.put("taken", pt.taken);
                    item.put("eligibleDue", pt.eligibleDue);
                    trendList.add(item);
                }
            }

            for (DocumentSnapshot connDoc : docs.getDocuments()) {
                if (!CaregiverInviteValidator.CONNECTION_ACTIVE.equals(connDoc.getString("status"))) continue;
                String caregiverUid = connDoc.getString("caregiverUid");
                if (caregiverUid == null || caregiverUid.trim().isEmpty()) continue;

                Map<String, Object> payload = new HashMap<>();
                payload.put("patientUid", patient.getUid());
                payload.put("caregiverUid", caregiverUid);
                payload.put("patientDisplayName", displayName);
                payload.put("periodStartIso", periodStart.toString());
                payload.put("periodEndIso", periodEnd.toString());
                payload.put("eligibleDue", weekSummary.getEligibleDue());
                payload.put("taken", weekSummary.getTaken());
                payload.put("markedNotTaken", weekSummary.getMarkedNotTaken());
                payload.put("unconfirmed", weekSummary.getUnconfirmed());
                payload.put("recordingCoveragePercent", weekSummary.recordingCoveragePercent().isPresent()
                        ? weekSummary.recordingCoveragePercent().getAsDouble() : null);
                payload.put("reportedAdherencePercent", weekSummary.reportedTakingRatePercent().isPresent()
                        ? weekSummary.reportedTakingRatePercent().getAsDouble() : null);
                payload.put("dailyTrend", trendList);
                payload.put("updatedAtEpochMs", now);

                Tasks.await(firestore.collection(COL_SUMMARIES).document(connDoc.getId()).set(payload),
                        TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
        } catch (Exception ignored) {
            // Non-blocking background summary refresh; errors do not impact local Room data.
        }
    }

    public DashboardResult loadPatientSummary(@Nullable FirebaseUser caregiver, Connection connection) {
        String guard = verifyUser(caregiver);
        if (guard != null) return DashboardResult.fail(guard);
        if (connection == null) return DashboardResult.fail("Patient connection not found.");

        try {
            DocumentSnapshot connSnap = Tasks.await(
                    firestore.collection(COL_CONNECTIONS).document(connection.connectionId).get(Source.SERVER),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!connSnap.exists() || !CaregiverInviteValidator.CONNECTION_ACTIVE.equals(connSnap.getString("status"))) {
                return DashboardResult.revoked("This caregiver connection is no longer active.");
            }
            DocumentSnapshot sumSnap = Tasks.await(
                    firestore.collection(COL_SUMMARIES).document(connection.connectionId).get(Source.SERVER),
                    TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!sumSnap.exists()) {
                return DashboardResult.loaded(null, "Connected. Waiting for the patient's app to publish their weekly summary.");
            }
            return DashboardResult.loaded(parseSummary(sumSnap), "");
        } catch (Exception failure) {
            FirebaseFirestoreException ffe = findFirestoreException(failure);
            if (ffe != null && ffe.getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return DashboardResult.revoked("Access to this summary is not permitted or was revoked by the patient.");
            }
            return DashboardResult.fail(errorMessage(failure, "Could not load the patient's weekly summary."));
        }
    }

    @Nullable
    private String verifyUser(@Nullable FirebaseUser user) {
        if (firestore == null) return "Firestore is not initialized. Check the app Firebase configuration.";
        if (user == null) return "Sign in to use Caregiver Connect.";
        if (!user.isEmailVerified()) return "Verify your email address before using Caregiver Connect.";
        if (user.getEmail() == null || user.getEmail().trim().isEmpty()) {
            return "An authenticated email address is required for Caregiver Connect.";
        }
        return null;
    }

    private static String displayNameFor(FirebaseUser user) {
        String name = user.getDisplayName();
        return name != null && !name.trim().isEmpty() ? name.trim() : "MEDORA Patient";
    }

    private static List<Invitation> parseInvitations(QuerySnapshot docs, long nowMs) {
        List<Invitation> list = new ArrayList<>();
        for (DocumentSnapshot doc : docs.getDocuments()) {
            String patientUid = doc.getString("patientUid");
            String caregiverEmail = doc.getString("caregiverEmail");
            String status = doc.getString("status");
            if (patientUid == null || caregiverEmail == null || status == null) continue;
            long expiresAt = number(doc, "expiresAtEpochMs", 0L);
            String effectiveStatus = CaregiverInviteValidator.isExpired(status, expiresAt, nowMs)
                    ? CaregiverInviteValidator.STATUS_EXPIRED : status;
            list.add(new Invitation(
                    doc.getId(),
                    patientUid,
                    nonNull(doc.getString("patientEmail"), ""),
                    nonNull(doc.getString("patientDisplayName"), "MEDORA Patient"),
                    caregiverEmail,
                    doc.getString("caregiverUid"),
                    effectiveStatus,
                    Boolean.TRUE.equals(doc.getBoolean("consentConfirmed")),
                    number(doc, "createdAtEpochMs", 0L),
                    expiresAt,
                    number(doc, "updatedAtEpochMs", 0L)));
        }
        list.sort(Comparator.comparingLong((Invitation i) -> i.updatedAtEpochMs).reversed());
        return list;
    }

    private static List<Connection> parseConnections(QuerySnapshot docs) {
        List<Connection> list = new ArrayList<>();
        for (DocumentSnapshot doc : docs.getDocuments()) {
            String patientUid = doc.getString("patientUid");
            String caregiverUid = doc.getString("caregiverUid");
            String status = doc.getString("status");
            if (patientUid == null || caregiverUid == null || status == null) continue;
            list.add(new Connection(
                    doc.getId(),
                    patientUid,
                    nonNull(doc.getString("patientDisplayName"), "MEDORA Patient"),
                    caregiverUid,
                    nonNull(doc.getString("caregiverEmail"), ""),
                    nonNull(doc.getString("invitationId"), ""),
                    status,
                    number(doc, "createdAtEpochMs", 0L),
                    number(doc, "updatedAtEpochMs", 0L)));
        }
        list.sort(Comparator.comparingLong((Connection c) -> c.updatedAtEpochMs).reversed());
        return list;
    }

    @SuppressWarnings("unchecked")
    private static SharedSummary parseSummary(DocumentSnapshot doc) {
        List<DayTrendPoint> trend = new ArrayList<>();
        Object rawTrend = doc.get("dailyTrend");
        if (rawTrend instanceof List<?>) {
            for (Object entry : (List<?>) rawTrend) {
                if (entry instanceof Map<?, ?>) {
                    Map<String, Object> m = (Map<String, Object>) entry;
                    Object lbl = m.get("dayLabel");
                    Object t = m.get("taken");
                    Object d = m.get("eligibleDue");
                    String label = lbl == null ? "" : String.valueOf(lbl);
                    int taken = t instanceof Number ? ((Number) t).intValue() : 0;
                    int due = d instanceof Number ? ((Number) d).intValue() : 0;
                    trend.add(new DayTrendPoint(label, taken, due));
                }
            }
        }
        return new SharedSummary(
                doc.getId(),
                nonNull(doc.getString("patientUid"), ""),
                nonNull(doc.getString("caregiverUid"), ""),
                nonNull(doc.getString("patientDisplayName"), "MEDORA Patient"),
                nonNull(doc.getString("periodStartIso"), ""),
                nonNull(doc.getString("periodEndIso"), ""),
                intNum(doc, "eligibleDue"),
                intNum(doc, "taken"),
                intNum(doc, "markedNotTaken"),
                intNum(doc, "unconfirmed"),
                doubleNum(doc, "recordingCoveragePercent"),
                doubleNum(doc, "reportedAdherencePercent"),
                trend,
                number(doc, "updatedAtEpochMs", 0L));
    }

    private static long number(DocumentSnapshot doc, String key, long fallback) {
        Long v = doc.getLong(key);
        return v == null ? fallback : v;
    }

    private static int intNum(DocumentSnapshot doc, String key) {
        Long v = doc.getLong(key);
        return v == null ? 0 : v.intValue();
    }

    @Nullable
    private static Double doubleNum(DocumentSnapshot doc, String key) {
        Object v = doc.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : null;
    }

    private static String nonNull(@Nullable String v, String fallback) { return v == null ? fallback : v; }

    @Nullable
    private static FirebaseFirestoreException findFirestoreException(@Nullable Throwable failure) {
        Throwable cur = failure;
        while (cur != null) {
            if (cur instanceof FirebaseFirestoreException) return (FirebaseFirestoreException) cur;
            if (cur.getCause() == cur) break;
            cur = cur.getCause();
        }
        return null;
    }

    private static void refreshTokenIfNeeded(FirebaseUser user, boolean force) {
        try {
            Tasks.await(user.getIdToken(force), 10L, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // Proceeding with current token if offline or refresh fails; Firestore will surface any real error.
        }
    }

    private static String errorMessage(Exception failure, String fallback) {
        FirebaseFirestoreException ffe = findFirestoreException(failure);
        if (ffe != null) {
            FirebaseFirestoreException.Code code = ffe.getCode();
            if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return "Firestore denied this request. Ensure your email is verified (Profile → Firebase account → Check status) and Caregiver Connect rules are deployed.";
            }
            if (code == FirebaseFirestoreException.Code.FAILED_PRECONDITION) {
                return "Firestore query index is still initializing or missing. Please try again in a moment.";
            }
            if (code == FirebaseFirestoreException.Code.UNAVAILABLE || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
                return "Could not reach Firestore. Check internet access and try again.";
            }
        }
        return fallback;
    }
}
