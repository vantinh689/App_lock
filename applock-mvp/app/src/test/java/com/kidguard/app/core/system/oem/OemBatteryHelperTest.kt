package com.kidguard.app.core.system.oem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OemBatteryHelperTest {

    @Test
    fun `classifies major OEM manufacturers and sub-brands accurately`() {
        assertEquals(OemVendor.SAMSUNG, OemBatteryHelper.classifyManufacturer("samsung", "samsung"))
        assertEquals(OemVendor.XIAOMI, OemBatteryHelper.classifyManufacturer("Xiaomi", "POCO"))
        assertEquals(OemVendor.XIAOMI, OemBatteryHelper.classifyManufacturer("Xiaomi", "Redmi"))
        assertEquals(OemVendor.OPPO, OemBatteryHelper.classifyManufacturer("OPPO", "realme"))
        assertEquals(OemVendor.VIVO, OemBatteryHelper.classifyManufacturer("vivo", "iQOO"))
        assertEquals(OemVendor.ONEPLUS, OemBatteryHelper.classifyManufacturer("OnePlus", "OnePlus"))
        assertEquals(OemVendor.GENERIC, OemBatteryHelper.classifyManufacturer("Google", "Pixel"))
    }

    @Test
    fun `provides actionable guidance steps for every vendor`() {
        for (vendor in OemVendor.entries) {
            val steps = OemBatteryHelper.guidanceStepsFor(vendor)
            assertTrue("Expected guidance for $vendor", steps.isNotEmpty())
        }
    }
}
