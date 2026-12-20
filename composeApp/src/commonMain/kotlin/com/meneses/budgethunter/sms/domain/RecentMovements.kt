package com.meneses.budgethunter.sms.domain

/**
 * The movements read automatically a short while ago, with the channels that already told about
 * each, so the same movement told by another channel (the SMS, the bank's app and its email) is
 * registered only once: by whichever arrives first.
 *
 * The channels tell nothing in common but the bank, the kind of movement and its amount, so that
 * is what [Movement.key] holds ([MovementFingerprints.ofMovement]). A report joins the oldest
 * movement that matches and that its channel has not told about yet: two equal purchases told by
 * the SMS are two movements, and the two emails that follow join one each. Only when a channel
 * loses one of two equal movements in the window does the other channel's copy of it join the
 * wrong one, and that movement is lost. So is one of two different movements the bank tells by
 * different channels (a purchase by SMS, a transfer by email) when both are of the same kind and
 * amount within the window: why the window is short. Rare enough for not making the user pick a
 * single channel.
 */
object RecentMovements {

    /** Emails can take minutes after the SMS; past this, an equal amount is another movement. */
    const val WINDOW_MILLIS: Long = 15 * 60 * 1000L

    /** Far more than a window of movements, while the stored list stays small. */
    const val CAPACITY = 100

    /** A movement registered at [readAt] (epoch millis), already told by [channels]. */
    data class Movement(val key: String, val readAt: Long, val channels: Set<ReadingChannel>)

    /**
     * The movement among [stored] that a report of [key] by [channel] at [now] is a copy of: the
     * oldest one of that key read within [WINDOW_MILLIS] before [now] that [channel] has not
     * told about. Null when it is a new movement.
     */
    fun findMatch(stored: List<Movement>, key: String, channel: ReadingChannel, now: Long): Movement? =
        stored
            .filter { it.key == key && channel !in it.channels && it.isWithinWindowOf(now) }
            .minByOrNull { it.readAt }

    /**
     * [stored] with the report of [key] by [channel] at [now]: its channel added to the movement
     * [findMatch] gives, or a new movement at the end when there is none. The movements past the
     * window are dropped, and the oldest past [CAPACITY].
     */
    fun record(stored: List<Movement>, key: String, channel: ReadingChannel, now: Long): List<Movement> {
        val match = findMatch(stored, key, channel, now) ?: return add(stored, key, channel, now)
        // By identity: two movements can be equal (same key, time and channels)
        val index = stored.indexOfFirst { it === match }
        return pruned(stored.toMutableList().also { it[index] = match.copy(channels = match.channels + channel) }, now)
    }

    /** [stored] with a new movement of [key] told by [channel] at [now], whatever matches it. */
    fun add(stored: List<Movement>, key: String, channel: ReadingChannel, now: Long): List<Movement> =
        pruned(stored + Movement(key, now, setOf(channel)), now)

    // One read after now (the clock went back) is kept: it may still be within a window later
    private fun pruned(movements: List<Movement>, now: Long): List<Movement> =
        movements.filter { now - it.readAt <= WINDOW_MILLIS }.takeLast(CAPACITY)

    /** The movements as [encode] left them; whatever cannot be read is skipped. */
    fun decode(stored: String?): List<Movement> =
        stored.orEmpty().split(MOVEMENT_SEPARATOR).mapNotNull { encoded ->
            val parts = encoded.split(FIELD_SEPARATOR)
            if (parts.size != 3 || parts[0].isEmpty()) return@mapNotNull null
            val readAt = parts[1].toLongOrNull() ?: return@mapNotNull null
            val channels = parts[2].split(CHANNEL_SEPARATOR)
                .mapNotNullTo(mutableSetOf()) { name -> ReadingChannel.entries.find { it.name == name } }
            if (channels.isEmpty()) return@mapNotNull null
            Movement(parts[0], readAt, channels)
        }

    fun encode(movements: List<Movement>): String =
        movements.joinToString(MOVEMENT_SEPARATOR) { movement ->
            listOf(
                movement.key,
                movement.readAt.toString(),
                movement.channels.joinToString(CHANNEL_SEPARATOR) { it.name }
            ).joinToString(FIELD_SEPARATOR)
        }

    private fun Movement.isWithinWindowOf(now: Long): Boolean = now - readAt in 0..WINDOW_MILLIS

    private const val MOVEMENT_SEPARATOR = ","
    private const val FIELD_SEPARATOR = ";"
    private const val CHANNEL_SEPARATOR = "+"
}
