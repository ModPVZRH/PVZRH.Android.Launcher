package com.bepinex.android.ui.screens

import com.bepinex.android.market.MarketMod
import com.bepinex.android.market.MarketTag
import com.bepinex.android.ui.components.MarkdownDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.TimeZone

class MarketListingTest {
    private fun sample(id: String, updated: String = "2026-12-15 12:00:00") = MarketMod(
        id, "示例$id", "Example$id", "Author", "", "## Title\n\n- **Hello**", "", "", "", "",
        false, false, "BepInEx", false, "", "", "4.2", 0, "1", "2", false,
        "2026-01-10 10:00:00", updated, tags = listOf(MarketTag("1", "Tools"))
    )

    @Test fun parsesBothDateFormatsInLocalTimeAndKeepsIdTieBreak() = runBlocking {
        val dates = MarketDates(TimeZone.getTimeZone("GMT+08:00"))
        assertEquals(0L, dates.parse("1970-01-01T08:00:00.000"))
        assertEquals(0L, dates.parse("1970-01-01 08:00:00"))
        assertNull(dates.parse("2026-02-30 10:00:00"))
        assertNull(dates.parse(""))
        val source = listOf(sample("b"), sample("c", "invalid"), sample("a", "2026-12-15T12:00:00"))
        val result = marketListing(source, MarketQuery(), null)
        assertEquals(listOf("a", "b", "c"), result.rows.map { it.id })
        assertEquals("Title Hello", result.rows.first().summary)
        assertSame(result, marketListing(source, MarketQuery(), result))
    }

    @Test fun counterUpdatesReuseIndexAndRerankOnlyRelevantOrders() = runBlocking {
        val source = listOf(sample("a"), sample("b"))
        val next = listOf(source.first(), source.last().copy(viewCount = "42"))
        for (sort in MarketSort.entries) {
            val query = MarketQuery(sort = sort)
            val before = marketListing(source, query, null)
            val after = marketListing(next, query, before)
            assertSame(before.index["a"], after.index["a"])
            assertSame(before.index["b"]!!.summary, after.index["b"]!!.summary)
            assertEquals("42", after.index["b"]!!.mod.viewCount)
            assertEquals(if (sort == MarketSort.Views) "b" else "a", after.rows.first().id)
        }
    }

    @Test fun authorsTagsAndLocalizedSearchKeepTheOriginalFilters() = runBlocking {
        val source = listOf(sample("a"), sample("b").copy(authorName = "", isFeatured = true))
        val query = MarketQuery(text = "eXaMpLeA", tag = "Tools")
        val result = marketListing(source, query, null)
        assertEquals("a", result.rows.single().id)
        assertTrue(result.authors.isEmpty())
        val directory = marketListing(source, MarketQuery(text = "unknown", filter = MarketFilter.Author,
            unknownAuthor = "Unknown"), result)
        assertEquals(listOf("" to 1), directory.authors)
        assertTrue(directory.rows.isEmpty())
        assertSame(result.index, directory.index)
        val selected = marketListing(source, MarketQuery(filter = MarketFilter.Author, author = "", tag = "not-used"), directory)
        assertEquals("b", selected.rows.single().id)
    }

    @Test fun repeatedIdInARefreshCannotReuseAnAbsentRow() = runBlocking {
        val first = sample("a")
        val current = marketListing(listOf(first, sample("b")), MarketQuery(), null)
        val next = marketListing(listOf(first, first), MarketQuery(), current)
        assertEquals(listOf("a"), next.rows.map { it.id })
    }

    @Test fun parsedLongDescriptionIsReusable() {
        val input = ("## Heading\n\nParagraph [link](https://example.org)\n\n").repeat(12)
        val doc = MarkdownDocument.parse(input)
        assertEquals(24, doc.size)
        assertSame(doc, MarkdownDocument.parse(input))
    }
}
