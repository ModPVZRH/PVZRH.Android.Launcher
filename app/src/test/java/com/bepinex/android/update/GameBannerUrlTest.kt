package com.bepinex.android.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameBannerUrlTest {
    @Test
    fun acceptsHttpsImageLinksWithoutRewritingSignedQueries() {
        val url = "https://cdn.example.org:8443/a%20b/banner.webp?version=2&token=a%2Bb%3D"
        assertEquals(url, UpdateChecker.parseGameBannerUrl(JSONObject().put("urlGameBanner", " $url ")))
    }

    @Test
    fun missingOrEmptyFieldKeepsTheBuiltInImage() {
        assertNull(UpdateChecker.parseGameBannerUrl(JSONObject()))
        for (value in listOf("", "  ", "null", JSONObject.NULL, false, 42, JSONObject())) {
            assertNull(UpdateChecker.parseGameBannerUrl(JSONObject().put("urlGameBanner", value)))
        }
    }

    @Test
    fun malformedOrNonHttpsLinksAreIgnored() {
        for (value in listOf(
            "banner.png", "https:///banner.png", "https://example.org/bad path",
            "file:///banner.png", "content://app/image", "http://example.org/banner.png",
            "https://user:password@example.org/banner.png", "https://example.org:80000/banner.png"
        )) {
            assertNull(value, UpdateChecker.parseGameBannerUrl(JSONObject().put("urlGameBanner", value)))
        }
    }
}
