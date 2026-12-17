package ar.edu.dai.robotmonitor

import ar.edu.dai.robotmonitor.domain.Robot
import ar.edu.dai.robotmonitor.domain.FleetRules
import ar.edu.dai.robotmonitor.ui.MonitorState
import ar.edu.dai.robotmonitor.ui.Sync
import ar.edu.dai.robotmonitor.mock.FetchMode
import ar.edu.dai.robotmonitor.mock.Fixtures
import org.junit.Assert.*
import org.junit.Test

class MonitorTest {
    private fun fleet(mode: FetchMode) = Fixtures.robots(mode, 100000).map {
        Robot(it.id, it.name, it.sector, it.battery, it.status, it.updatedAt)
    }

    @Test fun criticalFilterTracksSnapshots() {
        val state = MonitorState(criticalOnly = true)
        fun ids(mode: FetchMode) = state.copy(fleet = fleet(mode)).visible.map { it.id }
        assertEquals(listOf("R02", "R03"), ids(FetchMode.NORMAL))
        assertEquals(listOf("R01", "R02", "R03"), ids(FetchMode.LOW_BATTERY))
        assertEquals(listOf("R01", "R02"), ids(FetchMode.RECOVERED))
        assertEquals(listOf("R03"), ids(FetchMode.THRESHOLD))
        assertTrue(ids(FetchMode.EMPTY).isEmpty())
    }

    @Test fun exactBoundaries() {
        val robot = fleet(FetchMode.THRESHOLD)[1]
        assertNull(FleetRules.blockReason(robot, robot.updatedAt + 30000))
        assertNotNull(FleetRules.blockReason(robot, 100000, requestInFlight = true))
        assertNotNull(FleetRules.blockReason(robot, robot.updatedAt + 30001))
        assertNotNull(FleetRules.blockReason(robot.copy(battery = 19), 100000))
        assertNotNull(FleetRules.blockReason(fleet(FetchMode.WORKING).first(), 100000))
        assertNotNull(FleetRules.blockReason(fleet(FetchMode.NORMAL).last(), 100000))
        assertTrue(fleet(FetchMode.STALE).all { FleetRules.blockReason(it, 100000) != null })
    }

    @Test fun searchAndFailure() {
        val cached = MonitorState(fleet(FetchMode.NORMAL), Sync.FAILED, "nEx", true)
        assertEquals("R02", cached.visible.single().id)
        assertEquals("Orion", cached.copy(query = "r03").visible.single().name)
        val empty = cached.copy(fleet = emptyList())
        assertNotEquals(cached.summary, empty.summary)
        assertNotEquals(empty.summary, empty.copy(lastSuccessAt = 100000L).summary)
        assertNotEquals(empty.summary, empty.copy(sync = Sync.SUCCESS).summary)
    }
}

