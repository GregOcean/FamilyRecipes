package com.familyrecipes.android.ui.update

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun resolvesProductionAndDebugOriginsCleanly() {
        assertEquals("https://familyrecipes.live", UpdateChecker.downloadOrigin("https://api.familyrecipes.live"))
        assertEquals("https://familyrecipes.live", UpdateChecker.downloadOrigin("https://api.familyrecipes.live/"))
        assertEquals("https://familyrecipes.live", UpdateChecker.downloadOrigin("https://api.familyrecipes.live/api"))
        assertEquals("https://familyrecipes.live/apk/release.json", UpdateChecker.releaseJsonUrl("https://api.familyrecipes.live"))
        assertEquals("http://10.0.2.2:8080", UpdateChecker.downloadOrigin("http://10.0.2.2:8080"))
    }
}
