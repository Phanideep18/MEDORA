package com.medora.app.data.room;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.room.Room;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.medora.app.domain.AccountStorageKey;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

public final class MedoraDatabaseProvider {
    private static final String LEGACY_DB_NAME = "medora.db";
    private static final String LEGACY_SYNC_PREFS = "medora_cloud_sync";
    private static final String LEGACY_OWNER_UID = "local_data_owner_uid";
    private static final String LEGACY_MIGRATED_KEY = "legacy_db_migrated";

    private static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE medications ADD COLUMN prescriptionImageUri TEXT");
            database.execSQL("ALTER TABLE medications ADD COLUMN refillReminderAtEpochMs INTEGER");
        }
    };
    private static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE medications ADD COLUMN stockUnitsPerDose INTEGER");
            database.execSQL("ALTER TABLE medications ADD COLUMN stockBaselineAtEpochMs INTEGER");
            database.execSQL("ALTER TABLE medications ADD COLUMN stockUnitLabel TEXT");
            // Existing stockCount values represented the user's current estimate. Establish a baseline now,
            // so older Taken records are never subtracted retroactively.
            database.execSQL("UPDATE medications SET stockBaselineAtEpochMs = CAST(strftime('%s','now') AS INTEGER) * 1000 WHERE stockCount IS NOT NULL");
            database.execSQL("UPDATE medications SET stockUnitLabel = CASE WHEN lower(dosageForm) = 'liquid' THEN 'bottles' WHEN lower(dosageForm) = 'capsule' THEN 'capsules' ELSE 'tablets' END");
        }
    };
    private static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE medications ADD COLUMN refillLeadDays INTEGER");
            database.execSQL("ALTER TABLE medications ADD COLUMN lastRefillQuantity INTEGER");
            database.execSQL("ALTER TABLE medications ADD COLUMN lastRefilledAtEpochMs INTEGER");
            database.execSQL("CREATE TABLE IF NOT EXISTS `stock_events` ("
                    + "`eventId` TEXT NOT NULL, "
                    + "`medicationId` TEXT NOT NULL, "
                    + "`eventType` TEXT NOT NULL, "
                    + "`deltaUnits` INTEGER NOT NULL, "
                    + "`resultingBaselineCount` INTEGER NOT NULL, "
                    + "`createdAtEpochMs` INTEGER NOT NULL, "
                    + "`note` TEXT, "
                    + "PRIMARY KEY(`eventId`), "
                    + "FOREIGN KEY(`medicationId`) REFERENCES `medications`(`medicationId`) ON UPDATE NO ACTION ON DELETE CASCADE)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_stock_events_medicationId_createdAtEpochMs` ON `stock_events` (`medicationId`, `createdAtEpochMs`)");
        }
    };
    private static volatile MedoraDatabase instance;
    @Nullable private static volatile String activeUid;
    private MedoraDatabaseProvider() {}

    public static MedoraDatabase get(Context context, String uid) {
        String normalizedUid = uid == null ? "" : uid.trim();
        if (normalizedUid.isEmpty()) {
            throw new IllegalStateException("Cannot open MEDORA database without an authenticated user.");
        }
        MedoraDatabase local = instance;
        if (local != null && normalizedUid.equals(activeUid)) {
            return local;
        }
        synchronized (MedoraDatabaseProvider.class) {
            if (instance != null && !normalizedUid.equals(activeUid)) {
                try {
                    instance.close();
                } catch (RuntimeException ignored) {
                }
                instance = null;
                activeUid = null;
            }
            if (instance == null) {
                Context appContext = context.getApplicationContext();
                String dbName = AccountStorageKey.databaseName(normalizedUid);
                migrateLegacyDatabaseIfOwned(appContext, normalizedUid, dbName);
                instance = Room.databaseBuilder(appContext, MedoraDatabase.class, dbName)
                        .addMigrations(MIGRATION_1_2)
                        .addMigrations(MIGRATION_2_3)
                        .addMigrations(MIGRATION_3_4)
                        .build();
                activeUid = normalizedUid;
            }
            return instance;
        }
    }

    public static synchronized void closeActive() {
        if (instance != null) {
            try {
                instance.close();
            } catch (RuntimeException ignored) {
            }
            instance = null;
        }
        activeUid = null;
    }

    public static synchronized void closeIfMatching(@Nullable String uid) {
        if (uid != null && uid.trim().equals(activeUid)) {
            closeActive();
        }
    }

    /**
     * Migrates the single pre-isolation medora.db once, strictly for the account already
     * recorded as its linked cloud-sync owner. Any other/new account starts completely fresh.
     */
    private static void migrateLegacyDatabaseIfOwned(Context appContext, String uid, String targetDbName) {
        File targetDb = appContext.getDatabasePath(targetDbName);
        if (targetDb.exists()) return;
        File legacyDb = appContext.getDatabasePath(LEGACY_DB_NAME);
        if (!legacyDb.exists()) return;

        SharedPreferences legacyPrefs = appContext.getSharedPreferences(LEGACY_SYNC_PREFS, Context.MODE_PRIVATE);
        if (legacyPrefs.getBoolean(LEGACY_MIGRATED_KEY, false)) return;
        String legacyOwnerUid = legacyPrefs.getString(LEGACY_OWNER_UID, null);
        if (!uid.equals(legacyOwnerUid)) return;

        File parent = targetDb.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        if (copyIfExists(legacyDb, targetDb)) {
            copyIfExists(new File(legacyDb.getPath() + "-wal"), new File(targetDb.getPath() + "-wal"));
            copyIfExists(new File(legacyDb.getPath() + "-shm"), new File(targetDb.getPath() + "-shm"));
            legacyPrefs.edit().putBoolean(LEGACY_MIGRATED_KEY, true).apply();
        }
    }

    private static boolean copyIfExists(File src, File dst) {
        if (!src.exists()) return false;
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) > 0) {
                out.write(buf, 0, read);
            }
            out.flush();
            return true;
        } catch (IOException failure) {
            if (dst.exists()) dst.delete();
            return false;
        }
    }
}
