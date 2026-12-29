package com.kineticafeel.shortdrama.data

/** Keep the visible video at its current index while replacing the upcoming random feed. */
internal fun refreshForYouDramas(displayed: List<Drama>, visibleId: String?, fresh: List<Drama>): List<Drama> {
    if (fresh.isEmpty()) return emptyList()
    val visibleIndex = displayed.indexOfFirst { it.id == visibleId }
    if (visibleIndex < 0) return fresh.distinctBy { it.id }
    val updated = fresh.associateBy { it.id }
    val prefix = displayed.take(visibleIndex + 1).map { updated[it.id] ?: it }
    return (prefix + fresh).distinctBy { it.id }
}
