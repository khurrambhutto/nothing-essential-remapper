// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.nothingessential.detector.EssentialApp.Recorder
import org.nothingessential.detector.EssentialApp.Space

class EssentialAppsTest {
    @Test fun `setup and restore require both packages and tolerate a partial return`() {
        val stock = EssentialApps(mapOf(Space to true, Recorder to true))
        val partial = EssentialApps(mapOf(Space to true, Recorder to false))
        val ready = EssentialApps(mapOf(Space to false, Recorder to false))
        assertEquals(Recorder, stock.toDisable)
        assertEquals(Space, partial.toDisable)
        assertNull(ready.toDisable)
        assertEquals(Space, ready.toRestore)
        assertEquals(Recorder, partial.toRestore)
        assertNull(stock.toRestore)
    }

    @Test fun `previous Space only setup requires recorder and offers Space restoration`() {
        val legacy = EssentialApps(mapOf(Space to false, Recorder to true))
        assertEquals(Recorder, legacy.toDisable)
        assertEquals(Space, legacy.toRestore)
    }

    @Test fun `missing packages are skipped`() {
        assertNull(EssentialApps(emptyMap()).toDisable)
        assertNull(EssentialApps(emptyMap()).toRestore)
        for (app in EssentialApp.entries) {
            assertEquals(app, EssentialApps(mapOf(app to true)).toDisable)
            assertEquals(app, EssentialApps(mapOf(app to false)).toRestore)
        }
    }

    @Test fun `local commands only target the selected package for the current user`() {
        assertEquals("shell:pm disable-user --user current com.nothing.ntessentialrecorder", Recorder.command(false))
        assertEquals("shell:pm default-state --user current com.nothing.ntessentialrecorder", Recorder.command(true))
        assertEquals("shell:pm default-state --user current com.nothing.ntessentialspace", Space.command(true))
    }

    @Test fun `only six ASCII digits can reach pairing`() {
        assertEquals(true, validCode("012345"))
        for (input in listOf("", "12345", "1234567", "12345a", "１２３４５６", "123456\n")) {
            assertEquals(false, validCode(input))
        }
    }

    @Test fun `wireless operation changes only pending installed apps`() {
        val partial = EssentialApps(mapOf(Space to false, Recorder to true))
        assertEquals(listOf(Recorder), partial.targets(restore = false))
        assertEquals(listOf(Space), partial.targets(restore = true))
        assertEquals(listOf(Recorder, Space), EssentialApps(mapOf(Space to true, Recorder to true)).targets(false))
        assertEquals(emptyList<EssentialApp>(), EssentialApps(emptyMap()).targets(true))
        assertEquals("shell:pm enable --user current com.nothing.ntessentialrecorder",
            Recorder.command(restore = true, previouslyEnabled = true))
    }
}
