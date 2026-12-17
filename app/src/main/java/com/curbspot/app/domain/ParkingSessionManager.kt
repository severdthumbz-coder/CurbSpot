package com.curbspot.app.domain

import com.curbspot.app.domain.logic.MoveByRules
import com.curbspot.app.domain.logic.ReminderPlanner
import com.curbspot.app.domain.model.ParkingSession
import com.curbspot.app.domain.repository.ReminderScheduler
import com.curbspot.app.domain.repository.SessionNotifier
import com.curbspot.app.domain.repository.SessionRepository
import com.curbspot.app.domain.repository.SettingsRepository
import com.curbspot.app.domain.repository.StreetRepository
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Single owner of session state changes, so the database, alarms and notifications stay in step. */
@Singleton
class ParkingSessionManager @Inject constructor(
    private val sessions: SessionRepository,
    private val streets: StreetRepository,
    private val settings: SettingsRepository,
    private val scheduler: ReminderScheduler,
    private val notifier: SessionNotifier,
    private val clock: Clock,
) {
    private val lock = Mutex()

    /** Returns the new session id, or null if the driver is already parked. */
    suspend fun start(session: ParkingSession): Long? = lock.withLock {
        val id = sessions.insertIfIdle(session) ?: return@withLock null
        val saved = session.copy(id = id)
        notifier.showOngoing(saved)
        schedule(saved)
        id
    }

    suspend fun extend(minutes: Int) = lock.withLock {
        val active = sessions.activeNow() ?: return@withLock
        // Extending an overdue session counts from now, not from the missed deadline.
        val base = maxOf(active.expectedEndAt, clock.instant())
        expect(active, base.plus(Duration.ofMinutes(minutes.toLong())))
    }

    /** Sets when the driver expects to leave, and moves the reminder with it. */
    suspend fun leaveBy(time: Instant) = lock.withLock {
        val active = sessions.activeNow() ?: return@withLock
        expect(active, time)
    }

    /** Records, changes or (with null) removes the time a temporary sign gives. */
    suspend fun setTemporarySign(time: Instant?) = lock.withLock {
        val active = sessions.activeNow() ?: return@withLock
        // A warning already sent for a later time, or for the sign as it was, must not hide this.
        val done = active.cleaningNotifiedFor?.takeUnless {
            it == active.tempMoveBy || (time != null && time <= it)
        }
        val updated = active.copy(tempMoveBy = time, cleaningNotifiedFor = done)
        sessions.update(updated)
        schedule(updated)
    }

    suspend fun setTemporarySignPhoto(sessionId: Long, path: String) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        sessions.update(session.copy(tempSignPhoto = path))
        session.tempSignPhoto?.takeIf { it != path }?.let { File(it).delete() }
        Unit
    }

    private suspend fun expect(active: ParkingSession, time: Instant) {
        val updated = active.copy(expectedEndAt = time, timeChosen = true, expiryNotified = false)
        sessions.update(updated)
        notifier.showOngoing(updated)
        schedule(updated)
    }

    suspend fun setCost(sessionId: Long, cents: Long) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        sessions.update(session.copy(costCents = cents))
    }

    suspend fun setNote(sessionId: Long, note: String) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        sessions.update(session.copy(note = note.trim()))
    }

    suspend fun rename(sessionId: Long, address: String) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        val updated = session.copy(address = address)
        sessions.update(updated)
        if (updated.isActive) notifier.showOngoing(updated)
    }

    suspend fun setFacingReversed(sessionId: Long, reversed: Boolean) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        sessions.update(session.copy(facingReversed = reversed))
    }

    /** Replaces any earlier photo and removes its file. */
    suspend fun setPhoto(sessionId: Long, path: String) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        sessions.update(session.copy(photoPath = path))
        session.photoPath?.takeIf { it != path }?.let { File(it).delete() }
        Unit
    }

    suspend fun delete(sessionId: Long) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        if (session.isActive) return@withLock
        sessions.delete(sessionId)
        session.photoPath?.let { File(it).delete() }
        session.tempSignPhoto?.let { File(it).delete() }
        Unit
    }

    /**
     * Ends the session now, or at [at] if the car left earlier, such as when someone else moved it.
     * A time outside the stay is brought back into it.
     */
    suspend fun end(costCents: Long?, at: Instant? = null) = lock.withLock {
        val active = sessions.activeNow() ?: return@withLock
        val now = clock.instant()
        val endedAt = at?.coerceIn(active.startedAt, now) ?: now
        scheduler.cancel(active.id)
        notifier.clear(active.id)
        sessions.update(active.copy(endedAt = endedAt, costCents = costCents ?: active.costCents))
    }

    /** Re-creates alarms and the ongoing notification after reboot, update or a permission change. */
    suspend fun restore() = lock.withLock {
        val active = sessions.activeNow() ?: return@withLock
        notifier.showOngoing(active)
        var session = active
        // The deadline passed while the phone was off: warn now instead of staying silent.
        if (!session.expiryNotified && session.expectedEndAt <= clock.instant()) {
            notifier.expiring(session)
            session = session.copy(expiryNotified = true)
            sessions.update(session)
        }
        schedule(session)
    }

    suspend fun onExpiryAlarm(sessionId: Long) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        if (!session.isActive || session.expiryNotified) return@withLock
        notifier.expiring(session)
        sessions.update(session.copy(expiryNotified = true))
    }

    suspend fun onCleaningAlarm(sessionId: Long, cleaningStart: Instant) = lock.withLock {
        val session = sessions.get(sessionId) ?: return@withLock
        val done = session.cleaningNotifiedFor
        if (!session.isActive || (done != null && done >= cleaningStart)) return@withLock
        // The city may have suspended cleaning since the alarm was set, so look again.
        val due = MoveByRules.next(
            ReminderPlanner.termsOf(session),
            session.startedAt,
            cleaningStart,
            java.time.ZoneId.of(session.timeZoneId),
            streets.suspendedDates(session.cityId),
            after = cleaningStart.minusSeconds(1),
        )
        if (due?.at == cleaningStart) notifier.cleaning(session, cleaningStart, due.reason)
        val updated = session.copy(cleaningNotifiedFor = cleaningStart)
        sessions.update(updated)
        schedule(updated)
    }

    private suspend fun schedule(session: ParkingSession) {
        val prefs = settings.current()
        val now = clock.instant()
        scheduler.cancel(session.id)
        ReminderPlanner.expiry(session, now, prefs.expiryLeadMinutes)?.let {
            scheduler.scheduleExpiry(session.id, it.triggerAt)
        }
        ReminderPlanner.cleaning(
            session, now, prefs.cleaningLeadMinutes, streets.suspendedDates(session.cityId),
        )?.let { scheduler.scheduleCleaning(session.id, it.triggerAt, it.eventAt) }
    }
}
