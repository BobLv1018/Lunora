package com.lladlam.melox.miplay

import kotlin.math.roundToInt

/** Main-thread, per-speaker intents. MiLink reports percentages without request IDs. */
internal class MiPlayVolumeQueue {
    private class Intent(val percent: Int) {
        var sentAt: Long? = null
        var queriedAt: Long? = null
        var confirmed = false
    }

    private val intents = linkedMapOf<String, Intent>()
    val hasWork get() = intents.isNotEmpty()

    fun set(targets: Collection<String>, value: Float): Int? {
        if (targets.isEmpty() || !value.isFinite()) return null
        val percent = (value.coerceIn(0f, 1f) * 100).roundToInt()
        for (id in targets) {
            if (intents[id]?.percent != percent) intents[id] = Intent(percent)
        }
        return percent
    }

    fun remove(id: String) { intents.remove(id) }

    /** A late acknowledgement from a previous drag must not move the thumb. */
    fun report(id: String, value: Double): Int? {
        if (value !in 0.0..100.0) return null
        val percent = value.roundToInt()
        val intent = intents[id] ?: return percent
        if (intent.sentAt == null) return null
        if (intent.queriedAt != null) {
            intents.remove(id)
            return percent
        }
        intent.confirmed = percent == intent.percent
        return percent.takeIf { intent.confirmed }
    }

    fun tick(
        now: Long,
        send: (Array<String>, Int) -> Unit,
        query: (String) -> Unit,
        unconfirmed: (String) -> Unit,
    ) {
        val batches = mutableMapOf<Int, MutableList<String>>()
        val iterator = intents.iterator()
        while (iterator.hasNext()) {
            val (id, intent) = iterator.next()
            val sent = intent.sentAt
            val queried = intent.queriedAt
            when {
                sent == null -> {
                    intent.sentAt = now
                    batches.getOrPut(intent.percent) { mutableListOf() }.add(id)
                }
                queried != null -> if (now - queried >= 1_500L) {
                    iterator.remove()
                    unconfirmed(id)
                }
                now - sent >= 500L -> {
                    if (intent.confirmed) iterator.remove()
                    else {
                        // Read back once, never re-send an unconfirmed volume change.
                        intent.queriedAt = now
                        query(id)
                    }
                }
            }
        }
        batches.forEach { (percent, ids) -> send(ids.toTypedArray(), percent) }
    }
}
