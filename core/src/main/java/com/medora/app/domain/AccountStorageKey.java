package com.medora.app.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Maps a Firebase user ID to a deterministic, filesystem-safe storage suffix so each
 * authenticated account gets its own isolated Room database and preferences files.
 */
public final class AccountStorageKey {
    private AccountStorageKey() {}

    public static String forUid(String uid) {
        if (uid == null || uid.trim().isEmpty()) {
            throw new IllegalArgumentException("Authenticated user ID is required");
        }
        String trimmed = uid.trim();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(trimmed.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(24);
            for (int i = 0; i < 12; i++) {
                hex.append(String.format("%02x", digest[i]));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static String databaseName(String uid) {
        return "medora_" + forUid(uid) + ".db";
    }

    public static String syncPrefsName(String uid) {
        return "medora_cloud_sync_" + forUid(uid);
    }

    public static String stockAlertPrefsName(String uid) {
        return "medora_stock_alerts_" + forUid(uid);
    }

    public static String uiPrefsName(String uid) {
        return "medora_ui_" + forUid(uid);
    }
}
