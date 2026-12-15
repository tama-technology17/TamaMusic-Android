package com.tamamusic.data.local

import androidx.datastore.core.CorruptionException
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

/**
 * Emits empty preferences instead of letting a corrupted DataStore file crash
 * every collector on every launch. JSON-level decode failures inside the
 * stores still degrade to empty values (and write paths that must not
 * overwrite unreadable blobs guard separately, see LibraryStore).
 */
internal fun Flow<Preferences>.orEmptyOnCorruption(): Flow<Preferences> =
    catch { error ->
        if (error is CorruptionException) {
            emit(emptyPreferences())
        } else {
            throw error
        }
    }
