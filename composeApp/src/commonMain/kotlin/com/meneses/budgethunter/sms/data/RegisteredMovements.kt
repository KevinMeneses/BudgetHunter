package com.meneses.budgethunter.sms.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.meneses.budgethunter.sms.domain.MovementFingerprints
import com.meneses.budgethunter.sms.domain.ReadingChannel
import com.meneses.budgethunter.sms.domain.RecentMovements
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock

/**
 * The last movements registered automatically, kept on disk so a notification posted again after
 * the process died is not registered a second time ([MovementFingerprints]), nor a movement that
 * another of the bank's channels already told about ([RecentMovements]).
 *
 * Kept on the device and through sign out: they say what this device already read, whoever reads next.
 * A single in Koin: its lock is what keeps two copies handled at once from both being registered.
 */
class RegisteredMovements(
    private val preferences: DataStore<Preferences>,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() }
) {

    // Held while the entry is stored too (a local write, short): that is what makes check, store
    // and remember one step for two copies arriving at once
    private val mutex = Mutex()

    /**
     * Runs [register] unless [fingerprint] is among the last registered, or [movement] is one that
     * another channel told about a moment ago ([RecentMovements]). True when it ran, and then both
     * are remembered once it returns. A copy from another channel does not run [register] but is
     * remembered all the same: its fingerprint, so the same report posted again later stays a copy,
     * and its channel, so the next equal movement this channel tells about is a new one.
     *
     * A [register] that throws leaves nothing remembered, so the next copy of the notification
     * tries again instead of the movement being lost. Once it returned, the movement is registered
     * even if remembering it fails (a full disk): that only risks a copy later, while failing here
     * would report an entry that was added as an error. For the same reason, a list that cannot be
     * read is taken as empty: a copy is better than a movement lost.
     */
    suspend fun registerOnce(
        fingerprint: String?,
        movement: MovementReport? = null,
        register: suspend () -> Unit
    ): Boolean = mutex.withLock {
        val stored = try {
            preferences.data.first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (fingerprint != null && MovementFingerprints.isRemembered(stored?.get(KEY_REGISTERED_MOVEMENTS), fingerprint)) {
            return@withLock false
        }
        val readAt = now()
        val isCopy = movement != null && RecentMovements.findMatch(
            RecentMovements.decode(stored?.get(KEY_RECENT_MOVEMENTS)),
            movement.key,
            movement.channel,
            readAt
        ) != null

        if (!isCopy) register()
        // Not cancellable: the entry is stored, and a cancellation now (the listener going away)
        // would leave it unremembered, so its next copy would be stored again
        withContext(NonCancellable) {
            try {
                preferences.edit { current ->
                    fingerprint?.let { MovementFingerprints.remember(current[KEY_REGISTERED_MOVEMENTS], it) }
                        ?.let { current[KEY_REGISTERED_MOVEMENTS] = it }
                    movement?.let {
                        val recent = RecentMovements.decode(current[KEY_RECENT_MOVEMENTS])
                        // A movement registered is a new one even when the list, unread above, holds
                        // a match: joining it would make that movement's real copy register again
                        val updated = if (isCopy) {
                            RecentMovements.record(recent, it.key, it.channel, readAt)
                        } else {
                            RecentMovements.add(recent, it.key, it.channel, readAt)
                        }
                        current[KEY_RECENT_MOVEMENTS] = RecentMovements.encode(updated)
                    }
                }
            } catch (_: Exception) {
                // Registered all the same: see above
            }
        }
        !isCopy
    }

    private companion object {
        val KEY_REGISTERED_MOVEMENTS = stringPreferencesKey("registered_movements")

        // Bank, kind and amount hashed with the time and channels in clear: no names nor amounts
        val KEY_RECENT_MOVEMENTS = stringPreferencesKey("recent_movements")
    }
}

/**
 * A movement as another channel could tell about it too ([RecentMovements]): [key] is
 * [MovementFingerprints.ofMovement], [channel] the one that told about it this time.
 */
data class MovementReport(val key: String, val channel: ReadingChannel)
