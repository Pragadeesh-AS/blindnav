package com.blindnavai.app.data.repository

import androidx.room.withTransaction
import com.blindnavai.app.data.local.TextSizePreference
import com.blindnavai.app.data.local.UserPreferences
import com.blindnavai.app.data.local.UserPreferencesRepository
import com.blindnavai.app.data.local.db.BlindNavDatabase
import com.blindnavai.app.data.local.db.EmergencyContactEntity
import com.blindnavai.app.data.local.db.ObstacleLogEntity
import com.blindnavai.app.data.local.db.ReadingHistoryEntity
import com.blindnavai.app.data.local.db.SavedDestinationEntity
import com.blindnavai.app.data.local.db.SavedWaypointEntity
import kotlinx.coroutines.flow.Flow

class BlindNavRepository(
    private val database: BlindNavDatabase,
    private val preferencesRepository: UserPreferencesRepository
) {
    private val readingDao = database.readingHistoryDao()
    private val waypointDao = database.savedWaypointDao()
    private val obstacleLogDao = database.obstacleLogDao()
    private val emergencyContactDao = database.emergencyContactDao()

    val userPreferences: Flow<UserPreferences> = preferencesRepository.preferencesFlow

    fun observeReadingHistory(): Flow<List<ReadingHistoryEntity>> =
        readingDao.observeRecentReadings()

    fun searchReadingHistory(query: String): Flow<List<ReadingHistoryEntity>> {
        val clean = query.trim()
        if (clean.isEmpty()) return observeReadingHistory()
        val escaped = clean
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return readingDao.searchReadings(escaped)
    }

    fun observeWaypoints(): Flow<List<SavedWaypointEntity>> =
        waypointDao.observeWaypoints()

    fun observeSavedDestinations(): Flow<List<SavedDestinationEntity>> =
        waypointDao.observeWaypoints()

    fun observeObstacleLogs(): Flow<List<ObstacleLogEntity>> =
        obstacleLogDao.observeRecentObstacles()

    fun observeEmergencyContacts(): Flow<List<EmergencyContactEntity>> =
        emergencyContactDao.observeContacts()

    suspend fun saveReading(text: String): Long {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return -1L
        return readingDao.insertReading(
            ReadingHistoryEntity(
                recognizedText = trimmed,
                characterCount = trimmed.length,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun toggleReadingFavorite(id: Long, favorite: Boolean) {
        readingDao.setFavorite(id, favorite)
    }

    suspend fun deleteReading(id: Long) {
        readingDao.deleteById(id)
    }

    suspend fun clearReadingHistory() {
        readingDao.clearAll()
    }

    suspend fun saveWaypoint(
        name: String,
        notes: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        addressQuery: String = ""
    ): Long {
        return waypointDao.insertWaypoint(
            SavedWaypointEntity(
                name = name.trim().ifEmpty { "Saved Place" },
                notes = notes.trim(),
                addressQuery = addressQuery.trim(),
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracyMeters,
                hasCoordinates = true,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveNamedDestination(
        name: String,
        addressQuery: String,
        notes: String = ""
    ): Long {
        val cleanQuery = addressQuery.trim()
        val cleanName = name.trim().ifEmpty { cleanQuery.ifEmpty { "Saved Destination" } }
        return waypointDao.insertWaypoint(
            SavedWaypointEntity(
                name = cleanName,
                notes = notes.trim(),
                addressQuery = cleanQuery.ifEmpty { cleanName },
                latitude = 0.0,
                longitude = 0.0,
                accuracyMeters = 0f,
                hasCoordinates = false,
                createdAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteWaypoint(id: Long) {
        waypointDao.deleteById(id)
    }

    suspend fun logObstacle(
        label: String,
        zone: String,
        urgency: String,
        confidence: Float
    ): Long {
        return obstacleLogDao.insertLog(
            ObstacleLogEntity(
                label = label,
                zone = zone,
                urgency = urgency,
                confidence = confidence,
                timestampEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearObstacleLogs() {
        obstacleLogDao.clearAll()
    }

    suspend fun addEmergencyContact(
        name: String,
        phoneNumber: String,
        relationship: String = "",
        isPrimary: Boolean = false
    ): Long {
        val now = System.currentTimeMillis()
        if (isPrimary) {
            emergencyContactDao.clearPrimaryFlags()
        }
        return emergencyContactDao.insertContact(
            EmergencyContactEntity(
                name = name.trim(),
                phoneNumber = phoneNumber.trim(),
                relationship = relationship.trim(),
                isPrimary = isPrimary,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
        )
    }

    suspend fun updateEmergencyContact(contact: EmergencyContactEntity) {
        if (contact.isPrimary) {
            emergencyContactDao.clearPrimaryFlags()
        }
        emergencyContactDao.updateContact(
            contact.copy(
                name = contact.name.trim(),
                phoneNumber = contact.phoneNumber.trim(),
                relationship = contact.relationship.trim(),
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteEmergencyContact(id: Long) {
        emergencyContactDao.deleteById(id)
    }

    suspend fun setPrimaryEmergencyContact(id: Long) {
        emergencyContactDao.setPrimaryContact(id)
    }

    suspend fun updateSpeechRate(rate: Float) = preferencesRepository.updateSpeechRate(rate)
    suspend fun updateSpeechPitch(pitch: Float) = preferencesRepository.updateSpeechPitch(pitch)
    suspend fun updateObstacleConfidenceThreshold(threshold: Float) =
        preferencesRepository.updateObstacleConfidenceThreshold(threshold)

    suspend fun updateUseHardwareAcceleration(enabled: Boolean) =
        preferencesRepository.updateUseHardwareAcceleration(enabled)

    suspend fun updateHapticFeedbackEnabled(enabled: Boolean) =
        preferencesRepository.updateHapticFeedbackEnabled(enabled)

    suspend fun updateHapticIntensity(intensity: com.blindnavai.app.accessibility.HapticIntensity) =
        preferencesRepository.updateHapticIntensity(intensity)

    suspend fun updateHapticTriggerMode(mode: com.blindnavai.app.navigation.HapticTriggerMode) =
        preferencesRepository.updateHapticTriggerMode(mode)

    suspend fun updateAutoAnnounceObstacles(enabled: Boolean) =
        preferencesRepository.updateAutoAnnounceObstacles(enabled)

    suspend fun updateAutoReadScannedText(enabled: Boolean) =
        preferencesRepository.updateAutoReadScannedText(enabled)

    suspend fun updatePreferredCameraIndex(index: Int) =
        preferencesRepository.updatePreferredCameraIndex(index)

    suspend fun updateHighContrastMode(enabled: Boolean) =
        preferencesRepository.updateHighContrastMode(enabled)

    suspend fun updateAnnounceCooldownMs(cooldownMs: Long) =
        preferencesRepository.updateAnnounceCooldownMs(cooldownMs)

    suspend fun acceptSafetyDisclaimer() =
        preferencesRepository.setSafetyDisclaimerAccepted(true)

    suspend fun resetOnboarding() =
        preferencesRepository.setSafetyDisclaimerAccepted(false)

    suspend fun updateEmergencyContact(name: String, number: String) =
        preferencesRepository.updateEmergencyContact(name, number)

    suspend fun updateTtsLanguageTag(languageTag: String) =
        preferencesRepository.updateTtsLanguageTag(languageTag)

    suspend fun updateTextSizePreference(preference: TextSizePreference) =
        preferencesRepository.updateTextSizePreference(preference)

    suspend fun updateWakeWordEnabled(enabled: Boolean) =
        preferencesRepository.updateWakeWordEnabled(enabled)

    suspend fun clearSavedDestinations() {
        waypointDao.clearAll()
    }

    suspend fun clearAllLocalData() {
        database.withTransaction {
            readingDao.clearAll()
            waypointDao.clearAll()
            obstacleLogDao.clearAll()
            emergencyContactDao.clearAll()
        }
        preferencesRepository.clearAll()
    }
}
