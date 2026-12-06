package app.tela

import app.tela.ui.RootNavigationState
import app.tela.ui.RootPage
import org.junit.Assert.*
import org.junit.Test

class RootNavigationTest {
    private val defaults = RootNavigationState()

    @Test fun `only remote apps and devices are main destinations`() {
        assertEquals(setOf(RootPage.REMOTE, RootPage.APPS, RootPage.DEVICES), RootPage.entries.filter { it.isMain }.toSet())
        assertEquals(RootPage.REMOTE, defaults.page)
        assertEquals(RootPage.REMOTE, defaults.mainTab)
        assertTrue(defaults.history.isEmpty())
        assertNull(defaults.connectionTarget)
    }

    @Test fun `main tabs remain independent without any connection state`() {
        val apps = defaults.selectTab(RootPage.APPS)
        val devices = apps.selectTab(RootPage.DEVICES)
        val remote = devices.selectTab(RootPage.REMOTE)
        assertEquals(RootPage.APPS, apps.page)
        assertEquals(RootPage.APPS, apps.mainTab)
        assertEquals(RootPage.DEVICES, devices.page)
        assertEquals(RootPage.DEVICES, devices.mainTab)
        assertEquals(defaults, remote)
        assertTrue(apps.history.isEmpty())
    }

    @Test fun `opening settings after a slow connection request prevents a late navigation jump`() {
        val waiting = defaults.selectTab(RootPage.DEVICES).prepareConnection(RootPage.REMOTE)
        val settings = waiting.open(RootPage.SETTINGS)
        assertNull(settings.connectionTarget)
        assertEquals(settings, settings.connectionReady())
        assertEquals(RootPage.SETTINGS, settings.page)
        assertEquals(RootPage.DEVICES, settings.mainTab)
    }

    @Test fun `every main tab uses the same explicit connection destination and returns to its source`() {
        for (tab in listOf(RootPage.REMOTE, RootPage.APPS, RootPage.DEVICES)) {
            val source = defaults.selectTab(tab)
            val connecting = source.requestConnection(tab)
            val restored = RootNavigationState.restore(connecting.savedPages())
            assertEquals(RootPage.CONNECT, restored.page)
            assertEquals(source, restored.back())
            assertEquals(source, restored.connectionReady())
        }
    }

    @Test fun `settings opened from remote returns to remote`() {
        val settings = defaults.open(RootPage.SETTINGS)
        assertEquals(RootPage.SETTINGS, settings.page)
        assertEquals(RootPage.REMOTE, settings.mainTab)
        assertEquals(listOf(RootPage.REMOTE), settings.history)
        assertEquals(defaults, settings.back())
    }

    @Test fun `files opened from device info returns through the actual source pages`() {
        val devices = defaults.selectTab(RootPage.DEVICES)
        val files = devices.open(RootPage.INFO).open(RootPage.FILES)
        assertEquals(RootPage.FILES, files.page)
        assertEquals(RootPage.DEVICES, files.mainTab)
        assertEquals(listOf(RootPage.DEVICES, RootPage.INFO), files.history)
        val info = files.back()
        assertEquals(RootPage.INFO, info.page)
        assertEquals(RootPage.DEVICES, info.mainTab)
        assertEquals(listOf(RootPage.DEVICES), info.history)
        assertEquals(devices, info.back())
    }

    @Test fun `opening the current secondary page does not add history`() {
        val state = defaults.open(RootPage.SETTINGS)
        assertSame(state, state.open(RootPage.SETTINGS))
        assertEquals(listOf(RootPage.REMOTE), state.history)
    }

    @Test fun `selecting the highlighted tab exits a secondary page and clears history`() {
        val state = defaults.selectTab(RootPage.DEVICES).open(RootPage.INFO).open(RootPage.FILES)
        assertEquals(defaults.selectTab(RootPage.DEVICES), state.selectTab(RootPage.DEVICES))
        assertEquals(defaults.selectTab(RootPage.APPS), state.selectTab(RootPage.APPS))
    }

    @Test fun `requesting an apps connection returns to apps only after success`() {
        val apps = defaults.selectTab(RootPage.APPS)
        val connecting = apps.requestConnection(RootPage.APPS)
        assertEquals(RootPage.CONNECT, connecting.page)
        assertEquals(RootPage.APPS, connecting.mainTab)
        assertEquals(listOf(RootPage.APPS), connecting.history)
        assertEquals(RootPage.APPS, connecting.connectionTarget)
        assertEquals(apps, connecting.connectionReady())
    }

    @Test fun `repeated connection requests retarget without nesting another connect page`() {
        val connecting = defaults.selectTab(RootPage.APPS).requestConnection(RootPage.APPS)
        val retargeted = connecting.requestConnection(RootPage.DEVICES)
        assertEquals(connecting.page, retargeted.page)
        assertEquals(connecting.mainTab, retargeted.mainTab)
        assertEquals(connecting.history, retargeted.history)
        assertEquals(RootPage.DEVICES, retargeted.connectionTarget)
        assertEquals(defaults.selectTab(RootPage.DEVICES), retargeted.connectionReady())
    }

    @Test fun `preparing a picker connection leaves the apps page visible`() {
        val apps = defaults.selectTab(RootPage.APPS)
        val prepared = apps.prepareConnection(RootPage.APPS)
        assertEquals(apps.page, prepared.page)
        assertEquals(apps.mainTab, prepared.mainTab)
        assertEquals(apps.history, prepared.history)
        assertEquals(RootPage.APPS, prepared.connectionTarget)
        assertEquals(apps, prepared.connectionReady())
    }

    @Test fun `preparing from a secondary page preserves that navigation until connection succeeds`() {
        val settings = defaults.open(RootPage.SETTINGS)
        val prepared = settings.prepareConnection(RootPage.APPS)
        assertEquals(settings.page, prepared.page)
        assertEquals(settings.mainTab, prepared.mainTab)
        assertEquals(settings.history, prepared.history)
        assertEquals(defaults.selectTab(RootPage.APPS), prepared.connectionReady())
    }

    @Test fun `later user tab selection defeats an old connection ready callback`() {
        val connecting = defaults.selectTab(RootPage.APPS).requestConnection(RootPage.APPS)
        val chosen = connecting.selectTab(RootPage.DEVICES)
        assertNull(chosen.connectionTarget)
        assertTrue(chosen.history.isEmpty())
        assertSame(chosen, chosen.connectionReady())
        assertEquals(RootPage.DEVICES, chosen.page)
    }

    @Test fun `cancel only removes the pending connection target`() {
        val connecting = defaults.selectTab(RootPage.APPS).requestConnection(RootPage.APPS)
        val canceled = connecting.cancelConnection()
        assertEquals(connecting.page, canceled.page)
        assertEquals(connecting.mainTab, canceled.mainTab)
        assertEquals(connecting.history, canceled.history)
        assertNull(canceled.connectionTarget)
        assertSame(canceled, canceled.connectionReady())
        assertSame(canceled, canceled.cancelConnection())
    }

    @Test fun `back from connect returns to apps and cancels the destination`() {
        val apps = defaults.selectTab(RootPage.APPS)
        val returned = apps.requestConnection(RootPage.APPS).back()
        assertEquals(apps, returned)
        assertSame(returned, returned.connectionReady())
    }

    @Test fun `back restores the previous main page as the selected tab`() {
        val apps = defaults.selectTab(RootPage.APPS)
        val returned = apps.open(RootPage.DIAGNOSTICS).prepareConnection(RootPage.DEVICES).back()
        assertEquals(apps, returned)
        assertEquals(returned.page, returned.mainTab)
        assertNull(returned.connectionTarget)
    }

    @Test fun `secondary page without history falls back to its source tab`() {
        val orphan = RootNavigationState(page = RootPage.FILES, mainTab = RootPage.DEVICES, connectionTarget = RootPage.APPS)
        assertEquals(defaults.selectTab(RootPage.DEVICES), orphan.back())
    }

    @Test fun `back from apps and devices reaches remote while remote stays put`() {
        assertEquals(defaults, defaults.selectTab(RootPage.APPS).back())
        assertEquals(defaults, defaults.selectTab(RootPage.DEVICES).back())
        assertSame(defaults, defaults.back())
        assertEquals(defaults, defaults.prepareConnection(RootPage.APPS).back())
    }

    @Test fun `history is bounded and still falls back to the owning tab`() {
        var state = defaults.selectTab(RootPage.DEVICES)
        repeat(40) {
            state = state.open(if (state.page == RootPage.INFO) RootPage.FILES else RootPage.INFO)
            assertTrue(state.history.size <= 16)
            assertEquals(RootPage.DEVICES, state.mainTab)
        }
        assertEquals(16, state.history.size)
        repeat(16) { state = state.back() }
        assertTrue(state.history.isEmpty())
        assertFalse(state.page.isMain)
        assertEquals(defaults.selectTab(RootPage.DEVICES), state.back())
    }

    @Test fun `navigation does not mutate a previous state history`() {
        val info = defaults.selectTab(RootPage.DEVICES).open(RootPage.INFO)
        val history = info.history.toList()
        info.open(RootPage.FILES).back().selectTab(RootPage.REMOTE)
        assertEquals(listOf(RootPage.DEVICES), history)
        assertEquals(history, info.history)
        assertEquals(RootPage.INFO, info.page)
    }

    @Test fun `invalid action targets are rejected`() {
        for (page in RootPage.entries) {
            if (page.isMain) {
                assertTrue(runCatching { defaults.open(page) }.isFailure)
            } else {
                assertTrue(runCatching { defaults.selectTab(page) }.isFailure)
                if (!page.canReturnFromConnection) {
                    assertTrue(runCatching { defaults.requestConnection(page) }.isFailure)
                    assertTrue(runCatching { defaults.prepareConnection(page) }.isFailure)
                }
            }
        }
        assertTrue(runCatching { defaults.open(RootPage.CONNECT) }.isFailure)
    }

    @Test fun `share connection returns to the import page without retaining a duplicate history entry`() {
        val share = defaults.open(RootPage.SHARE)
        val connecting = share.requestConnection(RootPage.SHARE)
        assertEquals(RootPage.CONNECT, connecting.page)
        val restored = RootNavigationState.restore(connecting.savedPages())
        assertEquals(share, restored.connectionReady())
        assertEquals(defaults, restored.connectionReady().back())
        assertEquals(share, connecting.back())
    }

    @Test fun `share preserves its actual source tab through connection and file destination selection`() {
        val apps = defaults.selectTab(RootPage.APPS)
        val share = apps.open(RootPage.SHARE)
        val ready = share.requestConnection(RootPage.SHARE).connectionReady()
        assertEquals(RootPage.APPS, ready.mainTab)
        assertEquals(share, ready.open(RootPage.FILES).back())
        assertEquals(apps, ready.back())
    }

    @Test fun `leaving a pending share connection prevents a later completion from hijacking navigation`() {
        val connecting = defaults.open(RootPage.SHARE).requestConnection(RootPage.SHARE)
        val devices = connecting.selectTab(RootPage.DEVICES)
        assertEquals(devices, devices.connectionReady())
        assertNull(devices.connectionTarget)
    }

    @Test fun `constructor rejects secondary tabs pending targets and oversized history`() {
        assertTrue(runCatching { RootNavigationState(mainTab = RootPage.SETTINGS) }.isFailure)
        assertTrue(runCatching { RootNavigationState(connectionTarget = RootPage.INFO) }.isFailure)
        assertTrue(runCatching { RootNavigationState(history = List(17) { RootPage.INFO }) }.isFailure)
    }

    @Test fun `saved record roundtrips nested history and a picker destination`() {
        val state = defaults.selectTab(RootPage.APPS).open(RootPage.SETTINGS).open(RootPage.INFO).prepareConnection(RootPage.DEVICES)
        val saved = state.savedPages()
        assertEquals(state, RootNavigationState.restore(saved))
        assertEquals(listOf("APPS", "SETTINGS"), saved.drop(4))
        assertEquals("INFO", saved[1])
        assertEquals("APPS", saved[2])
        assertEquals("DEVICES", saved[3])
    }

    @Test fun `saved records preserve both pending and canceled connect pages`() {
        val connecting = defaults.selectTab(RootPage.APPS).requestConnection(RootPage.APPS)
        assertEquals(connecting, RootNavigationState.restore(connecting.savedPages()))
        val canceled = connecting.cancelConnection()
        assertEquals(canceled, RootNavigationState.restore(canceled.savedPages()))
        val devices = defaults.selectTab(RootPage.DEVICES)
        assertEquals(devices, RootNavigationState.restore(devices.savedPages()))
        assertEquals(defaults, RootNavigationState.restore(defaults.savedPages()))
    }

    @Test fun `saved version missing fields and unknown enum values restore defaults`() {
        val saved = defaults.selectTab(RootPage.DEVICES).open(RootPage.INFO).savedPages()
        val corrupt = listOf(
            emptyList(), saved.take(3),
            saved.toMutableList().also { it[0] = "future-navigation-v2" },
            saved.toMutableList().also { it[1] = "UNKNOWN" },
            saved.toMutableList().also { it[2] = "UNKNOWN" },
            saved.toMutableList().also { it[2] = "FILES" },
            saved.toMutableList().also { it[3] = "UNKNOWN" },
            saved.toMutableList().also { it[3] = "CONNECT" },
            saved + "UNKNOWN",
        )
        corrupt.forEach { assertEquals(defaults, RootNavigationState.restore(it)) }
    }

    @Test fun `oversized serialized history is rejected rather than silently truncated`() {
        val header = defaults.savedPages().take(4)
        assertEquals(defaults, RootNavigationState.restore(header + List(17) { "INFO" }))
        val boundary = RootNavigationState(page = RootPage.INFO, history = List(16) { RootPage.SETTINGS })
        assertEquals(boundary, RootNavigationState.restore(boundary.savedPages()))
    }

    @Suppress("UNCHECKED_CAST")
    @Test fun `unchecked platform record contents cannot throw through restore`() {
        val valid = defaults.selectTab(RootPage.APPS).savedPages()
        val integer = valid.mapIndexed { index, value -> if (index == 1) 42 else value } as List<String>
        val nullPending = valid.mapIndexed { index, value -> if (index == 3) null else value } as List<String>
        assertEquals(defaults, RootNavigationState.restore(integer))
        assertEquals(defaults, RootNavigationState.restore(nullPending))
    }
}
