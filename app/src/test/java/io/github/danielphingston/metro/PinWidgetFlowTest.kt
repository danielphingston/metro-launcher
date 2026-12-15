package io.github.danielphingston.metro

import io.github.danielphingston.metro.ui.tiles.PinWidgetFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Adding a widget an app asked to pin, as the Claude app does from its widget chooser. Before this
 * was fixed, the request was accepted with an id that was never bound, so every such widget came
 * up as "tap to set up again", and each try added another one.
 */
class PinWidgetFlowTest {
    private class FakeSystem(
        var allowed: Boolean = true,
        var bindDialogOpens: Boolean = true,
        var dialogBinds: Boolean = true,
        var requestValid: Boolean = true,
    ) : PinWidgetFlow.System {
        private var next = 7
        val log = mutableListOf<String>()
        val bound = mutableSetOf<Int>()
        val held = mutableSetOf<Int>()
        var result: Boolean? = null

        override fun allocate(): Int = next++.also { held += it; log += "allocate $it" }
        override fun bindIfAllowed(id: Int): Boolean = allowed.also { if (it) bound += id; log += "bind $id $it" }
        override fun askToBind(id: Int): Boolean = bindDialogOpens.also { log += "ask $id" }
        override fun isBound(id: Int) = id in bound
        override fun accept(id: Int): Boolean = requestValid.also { log += "accept $id ${id in bound}" }
        override fun addTile(id: Int) { log += "tile $id" }
        override fun release(id: Int) { held -= id; log += "release $id" }
        override fun finish(added: Boolean) { result = added }

        /** The system's dialog answering: when the user allows, it binds (unless [dialogBinds] is off). */
        fun dialogAnswers(flow: PinWidgetFlow, allow: Boolean) {
            val id = flow.pendingId!!
            if (allow && dialogBinds) bound += id
            flow.onBindResult(allow)
        }
    }

    @Test
    fun theWidgetIsBoundBeforeTheRequestIsAccepted() {
        val system = FakeSystem(allowed = true)
        PinWidgetFlow(system).add()
        assertEquals(listOf("allocate 7", "bind 7 true", "accept 7 true", "tile 7"), system.log)
        assertEquals(true, system.result)
        assertEquals(setOf(7), system.held)
    }

    @Test
    fun theAppGetsTheTilesOwnBoundIdSoItCanSetItUpAfterAdd() {
        // The order on Daniel's phone: the app pins first and opens its own chooser after add, for
        // the id it was handed. That id must be the tile's, and already bound when the app gets it.
        val system = FakeSystem(allowed = true)
        PinWidgetFlow(system).add()
        val accepted = system.log.single { it.startsWith("accept") }
        val tile = system.log.single { it.startsWith("tile") }
        assertEquals("accept 7 true", accepted)
        assertEquals("tile 7", tile)
        assertEquals(true, system.log.indexOf(accepted) < system.log.indexOf(tile))
        assertEquals(setOf(7), system.bound)
    }

    @Test
    fun whenMetroMayNotBindYetTheSystemAsksAndTheSameIdIsUsed() {
        // A phone where Metro never created this app's widget before: the case on the friend's phone.
        val system = FakeSystem(allowed = false)
        val flow = PinWidgetFlow(system)
        flow.add()
        assertEquals(listOf("allocate 7", "bind 7 false", "ask 7"), system.log)
        assertNull("nothing accepted or added while the system asks", system.result)

        system.dialogAnswers(flow, allow = true)
        assertEquals(listOf("allocate 7", "bind 7 false", "ask 7", "accept 7 true", "tile 7"), system.log)
        assertEquals(true, system.result)
    }

    @Test
    fun saidNoToTheSystemDialogAddsNothingAndFreesTheId() {
        val system = FakeSystem(allowed = false)
        val flow = PinWidgetFlow(system)
        flow.add()
        system.dialogAnswers(flow, allow = false)
        assertEquals(false, system.result)
        assertEquals(emptySet<Int>(), system.held)
        assertEquals(false, system.log.any { it.startsWith("accept") || it.startsWith("tile") })
    }

    @Test
    fun anOkFromTheDialogWithoutABindAddsNoBrokenTile() {
        val system = FakeSystem(allowed = false, dialogBinds = false)
        val flow = PinWidgetFlow(system)
        flow.add()
        system.dialogAnswers(flow, allow = true)
        assertEquals(false, system.result)
        assertEquals(emptySet<Int>(), system.held)
        assertEquals(false, system.log.any { it.startsWith("tile") })
    }

    @Test
    fun aDialogThatCannotOpenFreesTheId() {
        val system = FakeSystem(allowed = false, bindDialogOpens = false)
        PinWidgetFlow(system).add()
        assertEquals(false, system.result)
        assertEquals(emptySet<Int>(), system.held)
    }

    @Test
    fun aRequestGoneByThenAddsNoTile() {
        val system = FakeSystem(allowed = true, requestValid = false)
        PinWidgetFlow(system).add()
        assertEquals(false, system.result)
        assertEquals(emptySet<Int>(), system.held)
        assertEquals(false, system.log.any { it.startsWith("tile") })
    }

    @Test
    fun aSecondTapWhileTheSystemAsksAllocatesNothing() {
        val system = FakeSystem(allowed = false)
        val flow = PinWidgetFlow(system)
        flow.add()
        flow.add()
        assertEquals(1, system.log.count { it.startsWith("allocate") })
    }

    @Test
    fun theAnswerStillLandsAfterTheDialogWasRecreated() {
        val system = FakeSystem(allowed = false)
        PinWidgetFlow(system).add()
        val recreated = PinWidgetFlow(system).apply { restore(7) }
        system.dialogAnswers(recreated, allow = true)
        assertEquals(true, system.result)
        assertEquals(true, "tile 7" in system.log)
    }

    @Test
    fun closedForGoodWhileTheSystemAsksFreesTheId() {
        val system = FakeSystem(allowed = false)
        val flow = PinWidgetFlow(system)
        flow.add()
        flow.abandon()
        assertEquals(emptySet<Int>(), system.held)
        flow.onBindResult(true) // A late answer does nothing.
        assertEquals(false, system.log.any { it.startsWith("accept") })
    }
}
