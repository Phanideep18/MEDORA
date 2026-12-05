package com.medora.app.data.cloud;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreSettings;
import com.google.firebase.firestore.MemoryCacheSettings;

/**
 * Provides a shared FirebaseFirestore instance configured with in-memory caching.
 * MEDORA persists all offline data in Room and always queries Firestore with Source.SERVER,
 * so Firestore's SQLite disk cache is unnecessary and avoided.
 */
final class FirestoreProvider {
    private static boolean settingsApplied;

    private FirestoreProvider() {}

    @Nullable
    static synchronized FirebaseFirestore get(@Nullable Context context) {
        try {
            FirebaseApp app = null;
            if (context != null) {
                app = FirebaseApp.initializeApp(context.getApplicationContext());
            }
            if (app == null) {
                app = FirebaseApp.getInstance();
            }
            FirebaseFirestore db = FirebaseFirestore.getInstance(app);
            if (!settingsApplied) {
                try {
                    FirebaseFirestoreSettings settings = new FirebaseFirestoreSettings.Builder()
                            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                            .build();
                    db.setFirestoreSettings(settings);
                } catch (IllegalStateException ignored) {
                    // Firestore instance was already started elsewhere; keep existing instance.
                }
                settingsApplied = true;
            }
            return db;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
