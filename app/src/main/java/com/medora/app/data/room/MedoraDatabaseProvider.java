package com.medora.app.data.room;

import android.content.Context;
import androidx.room.Room;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

public final class MedoraDatabaseProvider {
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
    private static volatile MedoraDatabase instance;
    private MedoraDatabaseProvider() {}

    public static MedoraDatabase get(Context context) {
        MedoraDatabase local = instance;
        if (local == null) {
            synchronized (MedoraDatabaseProvider.class) {
                local = instance;
                if (local == null) {
                    local = Room.databaseBuilder(context.getApplicationContext(), MedoraDatabase.class, "medora.db")
                            .addMigrations(MIGRATION_1_2)
                            .addMigrations(MIGRATION_2_3)
                            .build();
                    instance = local;
                }
            }
        }
        return local;
    }
}
