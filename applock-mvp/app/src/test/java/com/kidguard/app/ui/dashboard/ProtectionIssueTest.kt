package com.kidguard.app.ui.dashboard

import org.junit.Assert.assertEquals
import org.junit.Test

class ProtectionIssueTest {
    @Test fun connectionAndPermissionsTakePriorityOverBatteryAdvice() {
        assertEquals(HealthIssueType.MASTER_PAUSED, protectionIssue(false, false, false, false, false))
        assertEquals(HealthIssueType.MISSING_OVERLAY, protectionIssue(true, false, false, false, false))
        assertEquals(HealthIssueType.MISSING_ACCESSIBILITY, protectionIssue(true, true, false, false, false))
        assertEquals(HealthIssueType.SERVICE_DISCONNECTED, protectionIssue(true, true, true, false, false))
        assertEquals(HealthIssueType.OEM_BATTERY_OPTIMIZED, protectionIssue(true, true, true, true, false))
        assertEquals(HealthIssueType.NONE, protectionIssue(true, true, true, true, true))
    }
}
