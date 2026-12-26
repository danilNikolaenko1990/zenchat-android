package de.danil.zenchat.core

import org.drinkless.tdlib.TdApi

// Several photos and videos sent together: Telegram shows them as one message with a grid.

private fun albumId(m: TdApi.Message): Long =
    if (m.content is TdApi.MessagePhoto || m.content is TdApi.MessageVideo) m.mediaAlbumId else 0

/** Splits the history into rows, keeping its order: an album of photos and videos is one row, the rest one each. */
fun albumRows(messages: List<TdApi.Message>): List<List<TdApi.Message>> {
    val out = mutableListOf<MutableList<TdApi.Message>>()
    var last = 0L
    for (m in messages) {
        val id = albumId(m)
        if (id != 0L && id == last) out.last() += m else out += mutableListOf(m)
        last = id
    }
    return out
}

/** The message that stands for the whole album (replies, reactions, editing): the one with the caption, or the first. */
fun albumMain(album: List<TdApi.Message>): TdApi.Message {
    fun caption(m: TdApi.Message) = when (val c = m.content) {
        is TdApi.MessagePhoto -> c.caption
        is TdApi.MessageVideo -> c.caption
        else -> null
    }
    val sorted = album.sortedBy { it.id }
    return sorted.firstOrNull { !caption(it)?.text.isNullOrEmpty() } ?: sorted.first()
}

/** Very wide and very tall pictures are cropped to these proportions, so none becomes a thin strip. */
private const val MIN_RATIO = 0.6f
private const val MAX_RATIO = 1.8f

fun tileRatio(width: Int, height: Int): Float =
    if (width <= 0 || height <= 0) 1f else (width.toFloat() / height).coerceIn(MIN_RATIO, MAX_RATIO)

/** How high a row of the grid should ideally be, as a part of its width. */
private const val ROW_HEIGHT = 0.5f
private const val MAX_IN_ROW = 3

/**
 * How many pictures go into each row of the grid, given their proportions in order. Every row takes the full width
 * with its pictures equally high; the split is chosen so that the rows are as close to the ideal height as possible.
 */
fun mosaic(ratios: List<Float>): List<Int> {
    val cost = FloatArray(ratios.size + 1) { if (it == 0) 0f else Float.MAX_VALUE }
    val count = IntArray(ratios.size + 1)
    for (end in 1..ratios.size) for (n in 1..minOf(MAX_IN_ROW, end)) {
        val off = 1 / ratios.subList(end - n, end).sum() - ROW_HEIGHT
        val c = cost[end - n] + off * off
        // Among equal splits, the one with the bigger pictures on top.
        if (c <= cost[end] + 1e-4f) {
            cost[end] = c
            count[end] = n
        }
    }
    val rows = mutableListOf<Int>()
    var end = ratios.size
    while (end > 0) {
        rows += count[end]
        end -= count[end]
    }
    return rows.reversed()
}

/** "[фото] ×3" for an album whose media are hidden. */
fun hiddenAlbumLabel(labels: List<String>): String =
    labels.groupingBy { it }.eachCount().entries.joinToString(" ") { (label, n) -> if (n > 1) "$label ×$n" else label }
