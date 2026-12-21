package com.bepinex.android.ui.screens

import com.bepinex.android.R
import com.bepinex.android.market.MarketMod
import com.bepinex.android.ui.components.plainTextFromMarkdown
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

internal enum class MarketFilter(val labelRes: Int) {
    All(R.string.market_filter_all),
    Featured(R.string.market_filter_featured),
    Author(R.string.market_filter_author)
}

internal enum class MarketSort(val labelRes: Int) {
    Updated(R.string.market_sort_updated),
    Created(R.string.market_sort_created),
    Downloads(R.string.market_sort_downloads),
    Views(R.string.market_sort_views),
    Name(R.string.market_sort_name)
}

internal data class MarketQuery(
    val text: String = "",
    val filter: MarketFilter = MarketFilter.All,
    val sort: MarketSort = MarketSort.Updated,
    val author: String? = null,
    val category: String? = null,
    val tag: String? = null,
    val chinese: Boolean = true,
    val unknownAuthor: String = "",
    val zone: String = TimeZone.getDefault().id
) {
    val authorsOnly get() = filter == MarketFilter.Author && author == null
    val browsing get() = text.isBlank() && filter == MarketFilter.All &&
        sort == MarketSort.Updated && category == null && tag == null
}

internal class MarketDates(zone: TimeZone = TimeZone.getDefault()) {
    // Owned by one indexing job. SimpleDateFormat instances are not thread-safe.
    private val formats = listOf("yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss").map {
        SimpleDateFormat(it, Locale.US).apply {
            timeZone = zone
            isLenient = false
        }
    }
    fun parse(raw: String): Long? {
        if (raw.isBlank()) return null
        val value = raw.take(19)
        val format = formats[if (value.getOrNull(10) == 'T') 1 else 0]
        return runCatching { format.parse(value)?.time }.getOrNull()
    }
}

internal data class MarketRow(
    val mod: MarketMod,
    val updated: Long?,
    val created: Long?,
    val summary: String,
    val author: String = mod.displayAuthor.trim()
) {
    val id get() = mod.id

    fun matches(q: MarketQuery): Boolean {
        if (!q.category.isNullOrBlank() && mod.categoryId != q.category) return false
        if (q.filter != MarketFilter.Author && !q.tag.isNullOrBlank() &&
            mod.tags.none { it.id == q.tag || it.name == q.tag }) return false
        if (q.filter == MarketFilter.Featured && !mod.isFeatured) return false
        if (q.filter == MarketFilter.Author && author != q.author) return false
        return q.text.isEmpty() || mod.modName.contains(q.text, true) ||
            mod.englishName.contains(q.text, true) || mod.displayAuthor.contains(q.text, true) ||
            mod.modDescription.contains(q.text, true)
    }
}

private fun MarketQuery.order(): Comparator<MarketRow> = when (sort) {
    MarketSort.Updated -> compareByDescending<MarketRow> { it.updated ?: 0L }
    MarketSort.Created -> compareByDescending<MarketRow> { it.created ?: 0L }
    MarketSort.Downloads -> compareByDescending<MarketRow> { it.mod.downloadCount.toLongOrNull() ?: 0L }
    MarketSort.Views -> compareByDescending<MarketRow> { it.mod.viewCount.toLongOrNull() ?: 0L }
    MarketSort.Name -> compareBy<MarketRow, String>(String.CASE_INSENSITIVE_ORDER) { it.mod.localizedName(chinese) }
}.thenBy { it.id }

internal class MarketListing(
    val source: List<MarketMod>,
    val query: MarketQuery,
    val index: Map<String, MarketRow>,
    val rows: List<MarketRow>,
    val featured: List<MarketRow>,
    val authors: List<Pair<String, Int>>
)

private val spaces = Regex("""\s+""")

private fun summarize(raw: String): String {
    val text = plainTextFromMarkdown(raw).ifBlank { raw.trim().replace(spaces, " ") }
    return if (text.length <= 36) text else text.take(36).trimEnd() + "..."
}

internal suspend fun marketListing(
    mods: List<MarketMod>, query: MarketQuery, previous: MarketListing?
): MarketListing {
    if (previous?.source === mods && previous.query == query) return previous
    val old = previous?.takeIf { it.query.zone == query.zone }
    val dates by lazy { MarketDates(TimeZone.getTimeZone(query.zone)) }
    var keepOrder = old != null && old.query == query && old.index.size == mods.size
    val index = if (old != null && old.source === mods) old.index else mods.associate { mod ->
        currentCoroutineContext().ensureActive()
        val row = old?.index?.get(mod.id)
        val before = row?.mod
        val entry = when {
            row != null && before == mod -> row
            row != null && row.mod.copy(viewCount = mod.viewCount, downloadCount = mod.downloadCount) == mod -> {
                if ((query.sort == MarketSort.Views && row.mod.viewCount != mod.viewCount) ||
                    (query.sort == MarketSort.Downloads && row.mod.downloadCount != mod.downloadCount)) {
                    keepOrder = false
                }
                row.copy(mod = mod)
            }
            else -> {
                keepOrder = false
                val updated = dates.parse(mod.timestamp)
                MarketRow(
                    mod, updated, if (mod.createdAt == mod.timestamp) updated else dates.parse(mod.createdAt),
                    if (row != null && row.mod.modDescription == mod.modDescription) row.summary
                    else summarize(mod.modDescription)
                )
            }
        }
        mod.id to entry
    }
    // Malformed refreshes can contain the same ID twice and drop an older row.
    if (keepOrder && old != null && index.size == old.index.size) {
        return MarketListing(mods, query, index, old.rows.map { index.getValue(it.id) },
            old.featured.map { index.getValue(it.id) }, old.authors)
    }
    if (query.authorsOnly) {
        val authors = index.values.groupingBy { it.author }.eachCount().toList()
            .filter { it.first.ifBlank { query.unknownAuthor }.contains(query.text, true) }
            .sortedWith(compareBy<Pair<String, Int>> { it.first.isBlank() }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first })
        return MarketListing(mods, query, index, emptyList(), emptyList(), authors)
    }
    val rows = index.values.filter {
        currentCoroutineContext().ensureActive()
        it.matches(query)
    }.sortedWith(query.order())
    val featured = if (query.browsing) rows.filter { it.mod.isFeatured } else emptyList()
    return MarketListing(mods, query, index, rows, featured, emptyList())
}
