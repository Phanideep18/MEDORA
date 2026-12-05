package com.medora.app.data.cloud;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;
import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationDao;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.data.room.MedicationScheduleEntity;
import com.medora.app.domain.AccountStorageKey;
import com.medora.app.domain.DoseOutcomeMergePolicy;
import com.medora.app.domain.DoseStatus;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Local-first, per-account backup/sync. Cloud data is partitioned by Firebase UID;
 * the first link requires explicit user consent and only verified accounts are accepted.
 */
public final class FirestoreSyncRepository {
    public enum State { SYNCED, NEEDS_CONSENT, ACCOUNT_MISMATCH, FAILED }

    public static final class Result {
        public final State state;
        public final String message;
        private Result(State state, String message) { this.state = state; this.message = message; }
        static Result of(State state, String message) { return new Result(state, message); }
    }

    private static final String LEGACY_PREFS = "medora_cloud_sync";
    private static final String OWNER_UID = "local_data_owner_uid";
    private static final int BATCH_SIZE = 400;
    private static final long TASK_TIMEOUT_SECONDS = 45;
    private final String accountUid;
    private final SharedPreferences preferences;
    @Nullable private final FirebaseFirestore firestore;

    public FirestoreSyncRepository(Context context, String uid) {
        Context appContext = context.getApplicationContext();
        accountUid = uid == null ? "" : uid.trim();
        preferences = appContext.getSharedPreferences(AccountStorageKey.syncPrefsName(accountUid), Context.MODE_PRIVATE);
        if (!preferences.contains(OWNER_UID)) {
            SharedPreferences legacy = appContext.getSharedPreferences(LEGACY_PREFS, Context.MODE_PRIVATE);
            String legacyOwner = legacy.getString(OWNER_UID, null);
            if (accountUid.equals(legacyOwner)) {
                preferences.edit()
                        .putString(OWNER_UID, legacyOwner)
                        .putLong("last_successful_sync", legacy.getLong("last_successful_sync", 0L))
                        .apply();
            }
        }
        firestore = FirestoreProvider.get(appContext);
    }

    public String accountUid() { return accountUid; }

    public boolean isConfigured() { return firestore != null; }
    @Nullable public String linkedUid() { return preferences.getString(OWNER_UID, null); }

    /**
     * Must be invoked from a background executor. When the device has no linked UID,
     * allowFirstLink must only be true after the user confirms the privacy prompt.
     */
    public Result sync(FirebaseUser user, MedicationDao dao, boolean allowFirstLink) {
        if (firestore == null) return Result.of(State.FAILED, "Firestore is not initialized. Check the app Firebase configuration.");
        if (user == null) return Result.of(State.FAILED, "Sign in before syncing MEDORA data.");
        if (!user.isEmailVerified()) return Result.of(State.FAILED, "Verify your email before syncing medication data.");
        String uid = user.getUid();
        String linked = linkedUid();
        if (linked != null && !linked.equals(uid)) {
            return Result.of(State.ACCOUNT_MISMATCH,
                    "This device’s MEDORA data is linked to another account. Sign in to that account to sync; this prevents mixing private medication records.");
        }
        if (linked == null && !allowFirstLink) {
            return Result.of(State.NEEDS_CONSENT, "Review and confirm before linking this device’s local data to your Firebase account.");
        }

        try {
            List<MedicationEntity> localMedications = dao.allMedications();
            List<MedicationScheduleEntity> localSchedules = dao.allSchedules();
            List<DoseOccurrenceEntity> localOccurrences = dao.allOccurrences();
            String base = "users/" + uid;

            QuerySnapshot remoteMedicationDocs = Tasks.await(
                    firestore.collection(base + "/medications").get(Source.SERVER), TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            QuerySnapshot remoteScheduleDocs = Tasks.await(
                    firestore.collection(base + "/schedules").get(Source.SERVER), TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            QuerySnapshot remoteOccurrenceDocs = Tasks.await(
                    firestore.collection(base + "/occurrences").get(Source.SERVER), TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            Map<String, MedicationEntity> remoteMedications = parseMedications(remoteMedicationDocs);
            Map<String, MedicationEntity> medications = mergeMedications(localMedications, remoteMedications);
            Map<String, MedicationScheduleEntity> schedules = mergeSchedules(localSchedules,
                    parseSchedules(remoteScheduleDocs), localMedications, remoteMedications, medications);
            Map<String, DoseOccurrenceEntity> occurrences = mergeOccurrences(localOccurrences,
                    parseOccurrences(remoteOccurrenceDocs), medications, schedules);

            List<MedicationEntity> mergedMedications = new ArrayList<>(medications.values());
            List<MedicationScheduleEntity> mergedSchedules = new ArrayList<>(schedules.values());
            List<DoseOccurrenceEntity> mergedOccurrences = new ArrayList<>(occurrences.values());

            // Apply local first. A network failure can never remove the existing local copy.
            dao.mergeCloudSnapshot(mergedMedications, mergedSchedules, mergedOccurrences);
            writeCollection(firestore, base + "/medications", mergedMedications, row -> medicationMap(row));
            writeCollection(firestore, base + "/schedules", mergedSchedules,
                    row -> scheduleMap(row, medications.get(row.medicationId)));
            writeCollection(firestore, base + "/occurrences", mergedOccurrences, row -> occurrenceMap(row));

            preferences.edit().putString(OWNER_UID, uid).putLong("last_successful_sync", System.currentTimeMillis()).apply();
            return Result.of(State.SYNCED, "MEDORA data synced to your private Firebase account. Your on-device copy remains available.");
        } catch (Exception failure) {
            Throwable cause = failure;
            while (cause != null && !(cause instanceof FirebaseFirestoreException) && cause.getCause() != cause) {
                cause = cause.getCause();
            }
            if (cause instanceof FirebaseFirestoreException) {
                FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) cause).getCode();
                if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    return Result.of(State.FAILED, "Firebase denied this sync. Deploy the MEDORA Firestore rules and confirm this verified account is signed in.");
                }
                if (code == FirebaseFirestoreException.Code.UNAVAILABLE || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
                    return Result.of(State.FAILED, "Could not reach Firestore. Your local data is safe; check internet access and try again.");
                }
            }
            return Result.of(State.FAILED, "MEDORA could not sync. Your local data is safe. Check Firestore setup and try again.");
        }
    }

    private interface Mapper<T> { Map<String, Object> map(T row); }

    private static <T> void writeCollection(FirebaseFirestore db, String path, List<T> rows, Mapper<T> mapper) throws Exception {
        for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
            WriteBatch batch = db.batch();
            int end = Math.min(start + BATCH_SIZE, rows.size());
            for (int i = start; i < end; i++) {
                T row = rows.get(i);
                String id = documentId(row);
                batch.set(db.collection(path).document(id), mapper.map(row), SetOptions.merge());
            }
            Tasks.await(batch.commit(), TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private static String documentId(Object row) {
        if (row instanceof MedicationEntity) return ((MedicationEntity) row).medicationId;
        if (row instanceof MedicationScheduleEntity) return ((MedicationScheduleEntity) row).scheduleId;
        return ((DoseOccurrenceEntity) row).occurrenceId;
    }

    private static Map<String, MedicationEntity> parseMedications(QuerySnapshot docs) {
        Map<String, MedicationEntity> result = new LinkedHashMap<>();
        for (DocumentSnapshot doc : docs.getDocuments()) {
            String id = doc.getId();
            String name = string(doc, "name"), form = string(doc, "dosageForm");
            if (name == null || form == null) continue;
            result.put(id, new MedicationEntity(id, name, string(doc, "dosage"), form,
                    bool(doc, "archived"), longValue(doc, "archivedAtEpochMs"), bool(doc, "paused"),
                    longValue(doc, "pausedAtEpochMs"), bool(doc, "remindersEnabled"), intValue(doc, "stockCount"),
                    intValue(doc, "lowStockThreshold"), intValue(doc, "stockUnitsPerDose"),
                    longValue(doc, "stockBaselineAtEpochMs"), string(doc, "stockUnitLabel"),
                    longValue(doc, "endDateEpochDay"), null, longValue(doc, "refillReminderAtEpochMs"),
                    intValue(doc, "refillLeadDays"), intValue(doc, "lastRefillQuantity"),
                    longValue(doc, "lastRefilledAtEpochMs"),
                    number(doc, "createdAtEpochMs", 0), number(doc, "updatedAtEpochMs", 0)));
        }
        return result;
    }

    private static Map<String, MedicationScheduleEntity> parseSchedules(QuerySnapshot docs) {
        Map<String, MedicationScheduleEntity> result = new LinkedHashMap<>();
        for (DocumentSnapshot doc : docs.getDocuments()) {
            String medicationId = string(doc, "medicationId"), localTime = string(doc, "localTime");
            if (medicationId == null || localTime == null) continue;
            result.put(doc.getId(), new MedicationScheduleEntity(doc.getId(), medicationId, localTime,
                    bool(doc, "active"), number(doc, "effectiveFromEpochDay", 0),
                    longValue(doc, "effectiveThroughEpochDay")));
        }
        return result;
    }

    private static Map<String, DoseOccurrenceEntity> parseOccurrences(QuerySnapshot docs) {
        Map<String, DoseOccurrenceEntity> result = new LinkedHashMap<>();
        for (DocumentSnapshot doc : docs.getDocuments()) {
            String medicationId = string(doc, "medicationId"), scheduleId = string(doc, "scheduleId");
            String status = string(doc, "status");
            if (medicationId == null || scheduleId == null || !validStatus(status)) continue;
            result.put(doc.getId(), new DoseOccurrenceEntity(doc.getId(), medicationId, scheduleId,
                    number(doc, "scheduledLocalDateEpochDay", 0), number(doc, "scheduledAtEpochMs", 0),
                    longValue(doc, "recordedAtEpochMs"), status, longValue(doc, "snoozedUntilEpochMs")));
        }
        return result;
    }

    private static Map<String, MedicationEntity> mergeMedications(List<MedicationEntity> local,
            Map<String, MedicationEntity> remote) {
        Map<String, MedicationEntity> merged = new LinkedHashMap<>();
        for (MedicationEntity row : local) merged.put(row.medicationId, row);
        for (MedicationEntity cloud : remote.values()) {
            MedicationEntity device = merged.get(cloud.medicationId);
            if (device == null || cloud.updatedAtEpochMs > device.updatedAtEpochMs) {
                if (device != null) cloud.prescriptionImageUri = device.prescriptionImageUri;
                merged.put(cloud.medicationId, cloud);
            }
        }
        return merged;
    }

    private static Map<String, MedicationScheduleEntity> mergeSchedules(List<MedicationScheduleEntity> local,
            Map<String, MedicationScheduleEntity> remote, List<MedicationEntity> localMeds,
            Map<String, MedicationEntity> remoteMeds, Map<String, MedicationEntity> mergedMeds) {
        Map<String, Long> localVersion = new HashMap<>(), remoteVersion = new HashMap<>();
        for (MedicationEntity med : localMeds) localVersion.put(med.medicationId, med.updatedAtEpochMs);
        for (MedicationEntity med : remoteMeds.values()) remoteVersion.put(med.medicationId, med.updatedAtEpochMs);
        Map<String, MedicationScheduleEntity> merged = new LinkedHashMap<>();
        for (MedicationScheduleEntity row : local) merged.put(row.scheduleId, row);
        for (MedicationScheduleEntity cloud : remote.values()) {
            MedicationScheduleEntity device = merged.get(cloud.scheduleId);
            long deviceRevision = device == null ? Long.MIN_VALUE : localVersion.getOrDefault(device.medicationId, 0L);
            long cloudRevision = remoteVersion.getOrDefault(cloud.medicationId, 0L);
            if (device == null || cloudRevision > deviceRevision) merged.put(cloud.scheduleId, cloud);
        }
        // Include only schedules whose parent exists in the merged account snapshot.
        merged.values().removeIf(row -> !mergedMeds.containsKey(row.medicationId));
        return merged;
    }

    private static Map<String, DoseOccurrenceEntity> mergeOccurrences(List<DoseOccurrenceEntity> local,
            Map<String, DoseOccurrenceEntity> remote, Map<String, MedicationEntity> medications,
            Map<String, MedicationScheduleEntity> schedules) {
        Map<String, DoseOccurrenceEntity> merged = new LinkedHashMap<>();
        for (DoseOccurrenceEntity row : local) merged.put(row.occurrenceId, row);
        for (DoseOccurrenceEntity cloud : remote.values()) {
            DoseOccurrenceEntity device = merged.get(cloud.occurrenceId);
            if (device == null) {
                merged.put(cloud.occurrenceId, cloud);
            } else {
                DoseOccurrenceEntity winner = outcomeWinner(device, cloud);
                DoseOccurrenceEntity combined = copy(winner);
                combined.snoozedUntilEpochMs = latest(device.snoozedUntilEpochMs, cloud.snoozedUntilEpochMs);
                // Keep this phone's local-clock schedule time when both copies already exist.
                combined.scheduledAtEpochMs = device.scheduledAtEpochMs;
                combined.scheduledLocalDateEpochDay = device.scheduledLocalDateEpochDay;
                combined.scheduleId = device.scheduleId;
                merged.put(combined.occurrenceId, combined);
            }
        }
        merged.values().removeIf(row -> !medications.containsKey(row.medicationId)
                || !schedules.containsKey(row.scheduleId));
        return merged;
    }

    private static DoseOccurrenceEntity outcomeWinner(DoseOccurrenceEntity local, DoseOccurrenceEntity remote) {
        DoseOutcomeMergePolicy.Decision decision = DoseOutcomeMergePolicy.choose(
                DoseStatus.valueOf(local.status), instant(local.recordedAtEpochMs),
                DoseStatus.valueOf(remote.status), instant(remote.recordedAtEpochMs));
        return decision.prefersRemote() ? remote : local;
    }

    private static DoseOccurrenceEntity copy(DoseOccurrenceEntity row) {
        return new DoseOccurrenceEntity(row.occurrenceId, row.medicationId, row.scheduleId,
                row.scheduledLocalDateEpochDay, row.scheduledAtEpochMs, row.recordedAtEpochMs,
                row.status, row.snoozedUntilEpochMs);
    }

    private static Map<String, Object> medicationMap(MedicationEntity row) {
        Map<String, Object> map = new HashMap<>();
        map.put("name", row.name); map.put("dosage", row.dosage); map.put("dosageForm", row.dosageForm);
        map.put("archived", row.archived); map.put("archivedAtEpochMs", row.archivedAtEpochMs);
        map.put("paused", row.paused); map.put("pausedAtEpochMs", row.pausedAtEpochMs);
        map.put("remindersEnabled", row.remindersEnabled); map.put("stockCount", row.stockCount);
        map.put("lowStockThreshold", row.lowStockThreshold); map.put("stockUnitsPerDose", row.stockUnitsPerDose);
        map.put("stockBaselineAtEpochMs", row.stockBaselineAtEpochMs); map.put("stockUnitLabel", row.stockUnitLabel);
        map.put("refillReminderAtEpochMs", row.refillReminderAtEpochMs); map.put("refillLeadDays", row.refillLeadDays);
        map.put("lastRefillQuantity", row.lastRefillQuantity); map.put("lastRefilledAtEpochMs", row.lastRefilledAtEpochMs);
        map.put("endDateEpochDay", row.endDateEpochDay);
        map.put("createdAtEpochMs", row.createdAtEpochMs); map.put("updatedAtEpochMs", row.updatedAtEpochMs);
        return map;
    }

    private static Map<String, Object> scheduleMap(MedicationScheduleEntity row, @Nullable MedicationEntity parent) {
        Map<String, Object> map = new HashMap<>();
        map.put("medicationId", row.medicationId); map.put("localTime", row.localTime); map.put("active", row.active);
        map.put("effectiveFromEpochDay", row.effectiveFromEpochDay); map.put("effectiveThroughEpochDay", row.effectiveThroughEpochDay);
        map.put("sourceMedicationUpdatedAtEpochMs", parent == null ? 0L : parent.updatedAtEpochMs);
        return map;
    }

    private static Map<String, Object> occurrenceMap(DoseOccurrenceEntity row) {
        Map<String, Object> map = new HashMap<>();
        map.put("medicationId", row.medicationId); map.put("scheduleId", row.scheduleId);
        map.put("scheduledLocalDateEpochDay", row.scheduledLocalDateEpochDay); map.put("scheduledAtEpochMs", row.scheduledAtEpochMs);
        map.put("recordedAtEpochMs", row.recordedAtEpochMs); map.put("status", row.status);
        map.put("snoozedUntilEpochMs", row.snoozedUntilEpochMs);
        return map;
    }

    private static boolean validStatus(@Nullable String status) {
        return "TAKEN".equals(status) || "MARKED_NOT_TAKEN".equals(status) || "UNCONFIRMED".equals(status);
    }
    private static String string(DocumentSnapshot doc, String key) { return doc.getString(key); }
    private static boolean bool(DocumentSnapshot doc, String key) { Boolean v = doc.getBoolean(key); return v != null && v; }
    @Nullable private static Integer intValue(DocumentSnapshot doc, String key) { Long v = doc.getLong(key); return v == null ? null : v.intValue(); }
    @Nullable private static Long longValue(DocumentSnapshot doc, String key) { return doc.getLong(key); }
    private static long number(DocumentSnapshot doc, String key, long fallback) { Long v = doc.getLong(key); return v == null ? fallback : v; }
    @Nullable private static java.time.Instant instant(@Nullable Long millis) {
        return millis == null ? null : java.time.Instant.ofEpochMilli(millis);
    }
    @Nullable private static Long latest(@Nullable Long a, @Nullable Long b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.max(a, b);
    }
}
