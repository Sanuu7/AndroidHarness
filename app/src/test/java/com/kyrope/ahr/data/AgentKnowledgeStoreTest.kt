package com.kyrope.ahr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Names copied into the chat workspace's `knowledge` folder must be safe and unique. */
class AgentKnowledgeStoreTest {
    @Test fun workspaceNamesAreFilesystemSafeAndUnique() {
        val files = listOf(
            AgentKnowledge(id = "a", name = "notes.txt"),
            AgentKnowledge(id = "b", name = "notes.txt"),
            AgentKnowledge(id = "c", name = "  ../escape/name.txt  "),
            AgentKnowledge(id = "d", name = ""),
        )
        val names = AgentKnowledgeStore.workspaceNames(files)
        assertEquals("notes.txt", names.getValue("a"))
        assertEquals("notes.txt (2)", names.getValue("b"))
        assertEquals("_escape_name.txt", names.getValue("c"))
        assertEquals("knowledge-file", names.getValue("d"))
        assertTrue(names.values.none { it.contains('/') || it.contains("..") })
    }
}
