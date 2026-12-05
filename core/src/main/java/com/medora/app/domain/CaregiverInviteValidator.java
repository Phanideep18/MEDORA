package com.medora.app.domain;

import java.util.Collection;
import java.util.Locale;

/**
 * Pure Java validation and authorization rules for Caregiver Connect Lite.
 * Mirrors server-side Firestore rule constraints for invitations and connections.
 */
public final class CaregiverInviteValidator {
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_ACCEPTED = "ACCEPTED";
    public static final String STATUS_REJECTED = "REJECTED";
    public static final String STATUS_REVOKED = "REVOKED";
    public static final String STATUS_EXPIRED = "EXPIRED";
    public static final String CONNECTION_ACTIVE = "ACTIVE";
    public static final String CONNECTION_REVOKED = "REVOKED";

    public static final class ExistingInvite {
        public final String caregiverEmail;
        public final String status;
        public final long expiresAtEpochMs;

        public ExistingInvite(String caregiverEmail, String status, long expiresAtEpochMs) {
            this.caregiverEmail = normalizeLowerEmail(caregiverEmail);
            this.status = status;
            this.expiresAtEpochMs = expiresAtEpochMs;
        }
    }

    public static final class ExistingConnection {
        public final String caregiverEmail;
        public final String status;

        public ExistingConnection(String caregiverEmail, String status) {
            this.caregiverEmail = normalizeLowerEmail(caregiverEmail);
            this.status = status;
        }
    }

    public static final class ValidationResult {
        public final boolean valid;
        public final String normalizedRecipientEmail;
        public final String message;

        private ValidationResult(boolean valid, String normalizedRecipientEmail, String message) {
            this.valid = valid;
            this.normalizedRecipientEmail = normalizedRecipientEmail;
            this.message = message;
        }

        public static ValidationResult ok(String normalizedEmail) {
            return new ValidationResult(true, normalizedEmail, "");
        }

        public static ValidationResult error(String message) {
            return new ValidationResult(false, "", message);
        }
    }

    private CaregiverInviteValidator() {}

    public static String normalizeLowerEmail(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static String connectionId(String patientUid, String caregiverUid) {
        if (patientUid == null || patientUid.trim().isEmpty()
                || caregiverUid == null || caregiverUid.trim().isEmpty()) {
            throw new IllegalArgumentException("Both patientUid and caregiverUid are required");
        }
        return patientUid.trim() + "_" + caregiverUid.trim();
    }

    public static ValidationResult validateInvitationRequest(
            String senderUid,
            String senderEmail,
            boolean senderEmailVerified,
            String rawRecipientEmail,
            boolean consentConfirmed,
            long nowEpochMs,
            Collection<ExistingInvite> existingInvites,
            Collection<ExistingConnection> existingConnections) {
        if (senderUid == null || senderUid.trim().isEmpty()) {
            return ValidationResult.error("Sign in before inviting a caregiver.");
        }
        if (!senderEmailVerified) {
            return ValidationResult.error("Verify your email before sharing with a caregiver.");
        }
        if (!consentConfirmed) {
            return ValidationResult.error("Confirm that you want to share your weekly adherence summary.");
        }
        AuthInputValidator.ValidationResult emailCheck = AuthInputValidator.validateEmailOnly(rawRecipientEmail);
        if (!emailCheck.valid) {
            return ValidationResult.error(emailCheck.message);
        }
        String recipient = normalizeLowerEmail(emailCheck.normalizedEmail);
        String sender = normalizeLowerEmail(senderEmail);
        if (recipient.equals(sender)) {
            return ValidationResult.error("You cannot invite your own email address.");
        }
        if (existingConnections != null) {
            for (ExistingConnection conn : existingConnections) {
                if (CONNECTION_ACTIVE.equals(conn.status) && recipient.equals(conn.caregiverEmail)) {
                    return ValidationResult.error("This caregiver is already connected.");
                }
            }
        }
        if (existingInvites != null) {
            for (ExistingInvite inv : existingInvites) {
                if (!recipient.equals(inv.caregiverEmail)) continue;
                if (STATUS_PENDING.equals(inv.status) && inv.expiresAtEpochMs > nowEpochMs) {
                    return ValidationResult.error("A pending invitation already exists for this email.");
                }
            }
        }
        return ValidationResult.ok(recipient);
    }

    public static boolean isExpired(String status, long expiresAtEpochMs, long nowEpochMs) {
        return STATUS_EXPIRED.equals(status)
                || (STATUS_PENDING.equals(status) && nowEpochMs > expiresAtEpochMs);
    }

    public static ValidationResult canRespondToInvitation(
            String invitationPatientUid,
            String invitationCaregiverEmail,
            String invitationStatus,
            long expiresAtEpochMs,
            String actorUid,
            String actorEmail,
            boolean actorEmailVerified,
            boolean accepting,
            long nowEpochMs) {
        if (actorUid == null || actorUid.trim().isEmpty()) {
            return ValidationResult.error("Sign in before responding to an invitation.");
        }
        if (!actorEmailVerified) {
            return ValidationResult.error("Verify your email before responding to a caregiver invitation.");
        }
        if (actorUid.equals(invitationPatientUid)) {
            return ValidationResult.error("You cannot accept your own caregiver invitation.");
        }
        String expected = normalizeLowerEmail(invitationCaregiverEmail);
        String actual = normalizeLowerEmail(actorEmail);
        if (expected.isEmpty() || !expected.equals(actual)) {
            return ValidationResult.error("This invitation belongs to another verified email address.");
        }
        if (!STATUS_PENDING.equals(invitationStatus)) {
            return ValidationResult.error("This invitation is no longer pending.");
        }
        if (accepting && nowEpochMs > expiresAtEpochMs) {
            return ValidationResult.error("This invitation has expired. Ask the patient to send a new one.");
        }
        return ValidationResult.ok(actual);
    }
}
