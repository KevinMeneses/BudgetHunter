package com.meneses.budgethunter.sms.domain

import com.meneses.budgethunter.sms.domain.RecentMovements.Movement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecentMovementsTest {

    private val window = RecentMovements.WINDOW_MILLIS

    private fun movement(key: String = KEY, readAt: Long = NOW, vararg channels: ReadingChannel) =
        Movement(key, readAt, channels.toSet().ifEmpty { setOf(ReadingChannel.SMS) })

    @Test
    fun `a report of another channel matches a movement of the same key`() {
        val stored = listOf(movement())

        assertEquals(stored[0], RecentMovements.findMatch(stored, KEY, ReadingChannel.EMAIL, NOW + 1_000))
    }

    @Test
    fun `add appends a new movement even when one matches`() {
        val stored = listOf(movement())

        val updated = RecentMovements.add(stored, KEY, ReadingChannel.EMAIL, NOW + 1_000)

        assertEquals(listOf(movement(), Movement(KEY, NOW + 1_000, setOf(ReadingChannel.EMAIL))), updated)
    }

    @Test
    fun `nothing matches when nothing is stored`() {
        assertNull(RecentMovements.findMatch(emptyList(), KEY, ReadingChannel.EMAIL, NOW))
    }

    @Test
    fun `a report of another key never matches`() {
        val stored = listOf(movement())

        assertNull(RecentMovements.findMatch(stored, "other", ReadingChannel.EMAIL, NOW))
    }

    @Test
    fun `a report of a channel that already told the movement does not match it`() {
        val stored = listOf(movement(channels = arrayOf(ReadingChannel.SMS)))

        assertNull(RecentMovements.findMatch(stored, KEY, ReadingChannel.SMS, NOW))
    }

    @Test
    fun `a report exactly at the end of the window still matches`() {
        val stored = listOf(movement())

        assertEquals(stored[0], RecentMovements.findMatch(stored, KEY, ReadingChannel.EMAIL, NOW + window))
    }

    @Test
    fun `a report one millisecond past the window does not match`() {
        val stored = listOf(movement())

        assertNull(RecentMovements.findMatch(stored, KEY, ReadingChannel.EMAIL, NOW + window + 1))
    }

    @Test
    fun `a movement read after now never matches`() {
        val stored = listOf(movement(readAt = NOW + 1))

        assertNull(RecentMovements.findMatch(stored, KEY, ReadingChannel.EMAIL, NOW))
    }

    @Test
    fun `a report joins the oldest movement it can`() {
        val older = movement(readAt = NOW)
        val newer = movement(readAt = NOW + 1_000)

        assertEquals(older, RecentMovements.findMatch(listOf(newer, older), KEY, ReadingChannel.EMAIL, NOW + 2_000))
    }

    @Test
    fun `a report skips an older movement its channel already told and joins the next`() {
        val older = movement(readAt = NOW, channels = arrayOf(ReadingChannel.SMS, ReadingChannel.EMAIL))
        val newer = movement(readAt = NOW + 1_000, channels = arrayOf(ReadingChannel.SMS))

        assertEquals(newer, RecentMovements.findMatch(listOf(older, newer), KEY, ReadingChannel.EMAIL, NOW + 2_000))
    }

    @Test
    fun `a report with no match is recorded as a new movement`() {
        val result = RecentMovements.record(emptyList(), KEY, ReadingChannel.SMS, NOW)

        assertEquals(listOf(Movement(KEY, NOW, setOf(ReadingChannel.SMS))), result)
    }

    @Test
    fun `a report that matches adds its channel and keeps the time of the first report`() {
        val stored = RecentMovements.record(emptyList(), KEY, ReadingChannel.SMS, NOW)

        val result = RecentMovements.record(stored, KEY, ReadingChannel.EMAIL, NOW + 5_000)

        assertEquals(listOf(Movement(KEY, NOW, setOf(ReadingChannel.SMS, ReadingChannel.EMAIL))), result)
    }

    @Test
    fun `the same channel twice records two movements`() {
        var stored = RecentMovements.record(emptyList(), KEY, ReadingChannel.SMS, NOW)
        stored = RecentMovements.record(stored, KEY, ReadingChannel.SMS, NOW + 1_000)

        assertEquals(2, stored.size)
    }

    @Test
    fun `two equal SMS then two emails leave two movements and a third email makes a third`() {
        var stored = RecentMovements.record(emptyList(), KEY, ReadingChannel.SMS, NOW)
        stored = RecentMovements.record(stored, KEY, ReadingChannel.SMS, NOW + 1_000)
        stored = RecentMovements.record(stored, KEY, ReadingChannel.EMAIL, NOW + 2_000)
        stored = RecentMovements.record(stored, KEY, ReadingChannel.EMAIL, NOW + 3_000)

        assertEquals(2, stored.size)
        assertEquals(listOf(true, true), stored.map { ReadingChannel.EMAIL in it.channels })

        stored = RecentMovements.record(stored, KEY, ReadingChannel.EMAIL, NOW + 4_000)

        assertEquals(3, stored.size)
    }

    @Test
    fun `the movements past the window are dropped when recording`() {
        val stored = listOf(movement(key = "old", readAt = NOW), movement(key = "recent", readAt = NOW + window))

        val result = RecentMovements.record(stored, KEY, ReadingChannel.SMS, NOW + window + 1)

        assertEquals(listOf("recent", KEY), result.map { it.key })
    }

    @Test
    fun `a movement exactly at the end of the window is kept when recording`() {
        val stored = listOf(movement(key = "edge", readAt = NOW))

        val result = RecentMovements.record(stored, KEY, ReadingChannel.SMS, NOW + window)

        assertEquals(listOf("edge", KEY), result.map { it.key })
    }

    @Test
    fun `the oldest movements are dropped past the capacity`() {
        var stored = emptyList<Movement>()
        for (n in 0..RecentMovements.CAPACITY) {
            stored = RecentMovements.record(stored, "k$n", ReadingChannel.SMS, NOW + n)
        }

        assertEquals(RecentMovements.CAPACITY, stored.size)
        assertEquals("k1", stored.first().key)
        assertEquals("k${RecentMovements.CAPACITY}", stored.last().key)
    }

    @Test
    fun `encoded movements decode to the same movements`() {
        val movements = listOf(
            Movement("bancolombia|OUTCOME|130500.00", NOW, setOf(ReadingChannel.SMS, ReadingChannel.EMAIL)),
            Movement("nu|INCOME|2000", NOW + 1_000, setOf(ReadingChannel.APP))
        )

        assertEquals(movements, RecentMovements.decode(RecentMovements.encode(movements)))
    }

    @Test
    fun `no movements encode and decode to no movements`() {
        assertEquals(emptyList(), RecentMovements.decode(RecentMovements.encode(emptyList())))
    }

    @Test
    fun `nothing stored decodes to no movements`() {
        assertEquals(emptyList(), RecentMovements.decode(null))
        assertEquals(emptyList(), RecentMovements.decode(""))
    }

    @Test
    fun `garbage decodes to no movements`() {
        assertEquals(emptyList(), RecentMovements.decode("not a movement at all"))
    }

    private companion object {
        const val KEY = "bancolombia|OUTCOME|5000"
        const val NOW = 1_795_227_302_131L
    }
}
