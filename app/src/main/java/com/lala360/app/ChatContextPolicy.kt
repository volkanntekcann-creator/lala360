package com.lala360.app

/**
 * Excludes chat turns that predate a successful memory deletion.
 *
 * The transcript remains visible locally, but turns before this boundary must
 * not be re-sent as model context because they may contain a forgotten fact.
 */
internal fun <T> historyAfterMemoryForget(history: List<T>, contextStartIndex: Int): List<T> =
    history.drop(contextStartIndex.coerceIn(0, history.size))
