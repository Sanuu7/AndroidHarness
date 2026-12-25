package com.androidharness.app.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class InstallApprovalTest {
    @Test
    fun `installs ask in every mode except full access`() {
        assertEquals(
            mapOf(
                PermissionMode.CONFIRM_ALL to true,
                PermissionMode.CONFIRM_RISKY to true,
                PermissionMode.FULL_AUTO to true,
                PermissionMode.FULL_ACCESS to false,
            ),
            PermissionMode.entries.associateWith { InstallApproval.required(it) },
        )
    }
}
