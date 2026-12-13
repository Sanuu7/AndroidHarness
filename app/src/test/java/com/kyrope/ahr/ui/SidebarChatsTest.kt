package com.kyrope.ahr.ui

import com.kyrope.ahr.agent.RunManager
import com.kyrope.ahr.data.db.SessionEntity
import org.junit.Assert.*
import org.junit.Test

class SidebarChatsTest {
    private fun chat(id: String, project: String? = null, plan: String? = null) = SessionEntity(id, id, 0, 0, projectId = project, pendingPlan = plan)

    @Test fun pinnedArchivedAndOtherChatsAreNeitherDuplicatedNorLost() {
        val sessions = listOf(chat("pinned", "a"), chat("active", "a"), chat("other-workspace", "b"),
            chat("archived-pin", "a"), chat("no-workspace"), chat("missing-workspace", "removed"))
        val result = SidebarChats.of(sessions, setOf("pinned", "archived-pin"), setOf("archived-pin"))
        assertEquals(listOf("pinned"), result.pinned.map { it.id })
        assertEquals(listOf("active", "other-workspace", "no-workspace", "missing-workspace"), result.other.map { it.id })
        assertEquals(listOf("archived-pin"), result.archived.map { it.id })
        val flattened = result.pinned + result.other + result.archived
        assertEquals(sessions.map { it.id }.toSet(), flattened.map { it.id }.toSet())
        assertEquals(sessions.size, flattened.size)
    }

    @Test fun flatChatListPreservesInputOrderWithoutWorkspaceGrouping() {
        val sessions = listOf(chat("new", "b"), chat("old", "b"), chat("private"))
        val result = SidebarChats.of(sessions, emptySet(), emptySet())
        assertEquals(listOf("new", "old", "private"), result.other.map { it.id })
        assertTrue(result.pinned.isEmpty())
        assertTrue(result.archived.isEmpty())
    }

    @Test fun onlyLiveWorkOrAnActualPendingPlanGetsAStatus() {
        assertNull(sidebarActivity(false, null))
        assertNull(sidebarActivity(false, " "))
        assertEquals(SidebarActivity.WORKING, sidebarActivity(true, null))
        assertEquals(SidebarActivity.NEEDS_YOU, sidebarActivity(true, "Review this plan"))
        assertEquals(SidebarActivity.NEEDS_YOU, sidebarActivity(false, "Review this plan"))
        assertEquals(SidebarActivity.NEEDS_YOU, sidebarActivity(true, null, RunManager.LiveRunState("a", running = true, pendingPlan = "A plan")))
        assertNull(sidebarActivity(false, null, RunManager.LiveRunState("a", error = "Old error")))
    }
}
