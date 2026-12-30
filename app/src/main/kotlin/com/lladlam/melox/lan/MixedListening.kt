package com.lladlam.melox.lan

/** Only acknowledged outputs count. A paired peer or a discovery hit is not a listener. */
internal fun mixedListeningLabel(lan: Int, speakers: Int, playHere: Boolean): String? =
    if (playHere && lan > 0 && speakers > 0) "一起听 · " + (lan + speakers) + " 台" else null

/**
 * MiPlay mirrors the player's normal output. The LAN tap can keep feeding its own
 * receivers, but must not silence the mirror once the new speaker is connected.
 * Do not change a running cast on a failed/cancelled handshake, or apply a
 * different selection that arrived while the system was negotiating.
 */
internal suspend fun joinListeningSpeaker(
    selection: Set<String>,
    connect: suspend () -> Boolean,
    unmuteMirror: () -> Unit,
    currentSelection: () -> Set<String>,
    startTogether: suspend () -> Boolean,
): Boolean {
    if (!connect()) return false
    unmuteMirror()
    if (selection.isEmpty()) return true
    return selection == currentSelection() && startTogether()
}

/** Keep the existing mirror until the replacement LAN group can actually take over. */
internal fun activateListeningGroup(
    together: Boolean,
    activate: (Boolean) -> Boolean,
    disconnectMiPlay: () -> Unit,
): Boolean {
    if (!activate(together)) return false
    if (!together) disconnectMiPlay()
    return true
}
