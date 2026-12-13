package com.kyrope.ahr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchDepthTest {
    @Test fun autoIsTheDefaultAndHasNoLimit() {
        assertEquals(SearchDepth.AUTO, SearchDepth.fromStored(null))
        assertEquals(SearchDepth.AUTO, SearchDepth.fromStored("unknown"))
        assertNull(SearchDepth.AUTO.maxSources)
    }

    @Test fun everyNamedLevelKeepsItsSourceCap() {
        assertEquals(0, SearchDepth.OFF.maxSources)
        assertEquals(5, SearchDepth.INSTANT.maxSources)
        assertEquals(20, SearchDepth.DEEP.maxSources)
        assertEquals(50, SearchDepth.DEEP_RESEARCH.maxSources)
        assertEquals(100, SearchDepth.MAX_RESEARCH.maxSources)
    }

    @Test fun storedNamesRoundTrip() {
        for (depth in SearchDepth.entries) {
            assertEquals(depth, SearchDepth.fromStored(depth.name))
        }
    }

    @Test fun customCountIsClampedAndRequiresExactlyEightyPercentAsAWholeNumber() {
        assertEquals(5, SearchDepth.clampCustomCount(1))
        assertEquals(300, SearchDepth.clampCustomCount(999))
        assertEquals(25, SearchDepth.clampCustomCount(25))
        assertEquals(4, SearchDepth.requiredCustomSearches(5))
        assertEquals(20, SearchDepth.requiredCustomSearches(25))
        assertEquals(240, SearchDepth.requiredCustomSearches(300))
    }

    @Test fun settingsDefaultToAutoAndKeepCustomCountSeparate() {
        assertEquals(SearchDepth.AUTO, AppSettings().searchDepth)
        assertEquals(SearchDepth.CUSTOM_SEARCH_DEFAULT, AppSettings().customSearchCount)
        assertTrue(AppSettings().memoryEnabled)
    }
}
