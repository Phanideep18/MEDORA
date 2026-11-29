package com.medora.app.data.room;

import androidx.room.Database;
import androidx.room.RoomDatabase;

@Database(entities = {MedicationEntity.class, MedicationScheduleEntity.class, DoseOccurrenceEntity.class}, version = 3, exportSchema = true)
public abstract class MedoraDatabase extends RoomDatabase {
    public abstract MedicationDao medicationDao();
}
