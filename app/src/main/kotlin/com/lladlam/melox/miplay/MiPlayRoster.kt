package com.lladlam.melox.miplay

internal fun miPlayGroupIds(connected: Collection<String>, added: String): Array<String> =
    (connected + added).filter(String::isNotBlank).distinct().toTypedArray()

internal fun miPlayVolumeTargets(connected: Collection<String>, id: String?): List<String> =
    connected.filter { id == null || it == id }

internal data class MiPlayDevice(val id: String, val name: String, val room: String)

private fun MiPlayDevice.sameLabel(other: MiPlayDevice) =
    name != "MiPlay" && name.equals(other.name, ignoreCase = true) &&
        (room.isBlank() || other.room.isBlank() || room.equals(other.room, ignoreCase = true))

// Keep system IDs untouched for volume and disconnect commands.
internal fun miPlayDisplayRows(outputs: List<MiPlayDevice>, discovered: List<MiPlayDevice>): List<MiPlayDevice> {
    if (outputs.isEmpty() && discovered.size < 2) return discovered
    val rows = (outputs + discovered).distinctBy {
        val id = it.id.trim()
        if (id.matches(addressId)) id.replace("-", "").replace(":", "").lowercase() else id
    }
    val totals = rows.groupingBy { it.name.lowercase() }.eachCount()
    val index = mutableMapOf<String, Int>()
    return rows.map { row ->
        val key = row.name.lowercase()
        if (totals[key] == 1) row else {
            val number = (index[key] ?: 0) + 1
            index[key] = number
            row.copy(name = row.name + " · " + row.room.ifBlank { "音箱" } + " " + number)
        }
    }
}

private val addressId = Regex("(?i)(?:[0-9a-f]{2}[:-]?){5}[0-9a-f]{2}|[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")

/** Main-thread list. MiLink can send lost/found pairs for the same speaker during a scan. */
internal class MiPlayRoster {
    private val rows = linkedMapOf<String, MiPlayDevice>()
    private val expires = mutableMapOf<String, Long>()
    // Keep lost devices through brief discovery gaps, but never show a stale
    // alias beside a fresh report. Two live devices can share a room and name.
    val devices get(): List<MiPlayDevice> {
        val live = rows.values.filter { confirmed(it.id) }
        return rows.values.filter { row ->
            confirmed(row.id) || live.none { it.sameLabel(row) }
        }
    }
    val rechecking get() = expires.isNotEmpty()

    fun confirmed(id: String): Boolean = id in rows && id !in expires

    fun seen(id: String, name: String, room: String?): MiPlayDevice? {
        if (id.isBlank()) return null
        val old = rows[id]
        val current = MiPlayDevice(
            id,
            name.trim().takeUnless { it.isBlank() || it == "MiPlay" } ?: old?.name ?: "MiPlay",
            room?.trim()?.takeIf { it.isNotBlank() } ?: old?.room.orEmpty(),
        )
        expires.remove(id)
        rows[id] = current
        return current
    }

    fun lost(id: String?, now: Long) {
        if (id != null && id in rows) expires.getOrPut(id) { now + GRACE_MS }
    }

    fun invalidate(now: Long) {
        rows.keys.forEach { lost(it, now) }
    }

    fun expire(now: Long): Boolean {
        val removed = expires.filterValues { it <= now }.keys
        for (id in removed) {
            expires.remove(id)
            rows.remove(id)
        }
        return removed.isNotEmpty()
    }

    private companion object {
        const val GRACE_MS = 12_000L
    }
}
