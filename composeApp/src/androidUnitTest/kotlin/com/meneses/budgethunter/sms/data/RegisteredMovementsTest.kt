package com.meneses.budgethunter.sms.data

import com.meneses.budgethunter.sms.domain.MovementFingerprints
import com.meneses.budgethunter.sms.domain.ReadingChannel
import com.meneses.budgethunter.sms.domain.RecentMovements
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RegisteredMovementsTest {

    private val dataStore = InMemoryPreferencesDataStore()
    private var clock = 0L
    private var registrations = 0
    private val register: suspend () -> Unit = {
        // Gives way between reading what is remembered and remembering this one, like storing an entry does
        yield()
        registrations++
    }

    @Test
    fun `a movement is registered only the first time`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertTrue(registeredMovements.registerOnce("a1", register = register))
        assertFalse(registeredMovements.registerOnce("a1", register = register))
        assertTrue(registeredMovements.registerOnce("b2", register = register))
        assertEquals(2, registrations)
    }

    @Test
    fun `what was registered is remembered after the process restarts`() = runTest {
        RegisteredMovements(dataStore) { clock }.registerOnce("a1", register = register)

        assertFalse(RegisteredMovements(dataStore) { clock }.registerOnce("a1", register = register))
        assertEquals(1, registrations)
    }

    @Test
    fun `two copies handled at once register only one`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        val results = List(10) { async { registeredMovements.registerOnce("a1", register = register) } }.awaitAll()

        assertEquals(1, results.count { it })
        assertEquals(1, registrations)
    }

    @Test
    fun `a registration that fails is not remembered so the next copy tries again`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertFailsWith<IllegalStateException> {
            registeredMovements.registerOnce("a1") { error("database unavailable") }
        }

        assertTrue(registeredMovements.registerOnce("a1", register = register))
        assertEquals(1, registrations)
    }

    @Test
    fun `a movement registered but not remembered still counts as registered`() = runTest {
        dataStore.failWrites = true

        assertTrue(RegisteredMovements(dataStore) { clock }.registerOnce("a1", register = register))
        assertEquals(1, registrations)
    }

    @Test
    fun `a registration cancelled midway is not remembered`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertFailsWith<CancellationException> {
            registeredMovements.registerOnce("a1") { throw CancellationException("process going away") }
        }

        assertTrue(registeredMovements.registerOnce("a1", register = register))
    }

    @Test
    fun `the oldest movement is forgotten past the last 200`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }
        for (n in 0..MovementFingerprints.CAPACITY) registeredMovements.registerOnce("f$n", register = register)

        assertTrue(registeredMovements.registerOnce("f0", register = register))
        assertFalse(registeredMovements.registerOnce("f${MovementFingerprints.CAPACITY}", register = register))
    }

    @Test
    fun `a list that cannot be read does not keep a movement from being registered`() = runTest {
        dataStore.failReads = true

        assertTrue(RegisteredMovements(dataStore) { clock }.registerOnce("a1", register = register))
        assertEquals(1, registrations)
    }

    @Test
    fun `a movement stored right before a cancellation is still remembered`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        val job = launch {
            registeredMovements.registerOnce("a1") {
                registrations++
                coroutineContext.cancel()
            }
        }
        job.join()

        assertTrue(job.isCancelled)
        assertFalse(registeredMovements.registerOnce("a1", register = register))
        assertEquals(1, registrations)
    }

    private fun report(channel: ReadingChannel, key: String = "bank|OUTCOME|5000") = MovementReport(key, channel)

    @Test
    fun `a movement told by another channel within the window is not registered`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertTrue(registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS), register))
        clock += 60_000
        assertFalse(registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register))
        assertEquals(1, registrations)
    }

    @Test
    fun `a movement told by the same channel again is a new one`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertTrue(registeredMovements.registerOnce(null, report(ReadingChannel.SMS), register))
        assertTrue(registeredMovements.registerOnce(null, report(ReadingChannel.SMS), register))
        assertEquals(2, registrations)
    }

    @Test
    fun `a movement of another amount is registered`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }
        registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS, "bank|OUTCOME|5000"), register)

        assertTrue(registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL, "bank|OUTCOME|6000"), register))
    }

    @Test
    fun `a movement past the window is registered`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }
        registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS), register)
        clock += RecentMovements.WINDOW_MILLIS + 1

        assertTrue(registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register))
        assertEquals(2, registrations)
    }

    @Test
    fun `a movement exactly at the end of the window is not registered`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }
        registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS), register)
        clock += RecentMovements.WINDOW_MILLIS

        assertFalse(registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register))
    }

    @Test
    fun `a copy ignored for another channel is remembered even past the window`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }
        registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS), register)
        registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register)
        clock += RecentMovements.WINDOW_MILLIS * 2

        assertFalse(registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register))
        assertEquals(1, registrations)
    }

    @Test
    fun `the channel of an ignored copy is claimed so its next report is a new movement`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }
        registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS), register)
        registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register)

        assertTrue(registeredMovements.registerOnce("email-2", report(ReadingChannel.EMAIL), register))
        assertEquals(2, registrations)
    }

    @Test
    fun `a movement told by another channel is not registered after the process restarts`() = runTest {
        RegisteredMovements(dataStore) { clock }.registerOnce("sms-1", report(ReadingChannel.SMS), register)

        assertFalse(RegisteredMovements(dataStore) { clock }.registerOnce("email-1", report(ReadingChannel.EMAIL), register))
        assertEquals(1, registrations)
    }

    @Test
    fun `a movement whose registration fails leaves nothing for other channels to match`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertFailsWith<IllegalStateException> {
            registeredMovements.registerOnce("sms-1", report(ReadingChannel.SMS)) { error("database unavailable") }
        }

        assertTrue(registeredMovements.registerOnce("email-1", report(ReadingChannel.EMAIL), register))
    }

    @Test
    fun `with no fingerprint and no movement it is registered every time`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        assertTrue(registeredMovements.registerOnce(null, null, register))
        assertTrue(registeredMovements.registerOnce(null, null, register))
        assertEquals(2, registrations)
    }

    @Test
    fun `reports of one movement from three channels handled at once register only one`() = runTest {
        val registeredMovements = RegisteredMovements(dataStore) { clock }

        val results = listOf(ReadingChannel.SMS, ReadingChannel.APP, ReadingChannel.EMAIL).mapIndexed { i, channel ->
            async { registeredMovements.registerOnce("f$i", report(channel), register) }
        }.awaitAll()

        assertEquals(1, results.count { it })
        assertEquals(1, registrations)
    }
}
