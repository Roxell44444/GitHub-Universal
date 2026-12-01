package com.githubuniversal.app.device

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceProbeTest {
    @Test fun formatsMissingCapacityClearly() {
        assertEquals("No disponible", DeviceProbe.formatGb(null))
    }

    @Test fun formatsCapacityWithOneDecimal() {
        assertEquals("2.5 GB", DeviceProbe.formatGb(2.5))
    }
}
