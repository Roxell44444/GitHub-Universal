package com.githubuniversal.app.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallationPlannerTest {
    @Test fun pythonProjectGetsSimpleLocalPreparationPlan() {
        val plan = InstallationPlanner.create(report("Motor local", listOf("Python")))
        assertTrue(plan.canPrepareLocally)
        assertFalse(plan.requiresRemoteEngine)
        assertTrue(plan.steps.any { it.contains("acceso directo") })
    }

    @Test fun gpuProjectIsRoutedToRemoteEnvironment() {
        val plan = InstallationPlanner.create(report("Nube / equipo compatible", listOf("CUDA")))
        assertTrue(plan.requiresRemoteEngine)
        assertFalse(plan.canPrepareLocally)
    }

    @Test fun dockerProjectExplainsAndroidLimitation() {
        val plan = InstallationPlanner.create(report("Linux / nube", listOf("Docker")))
        assertTrue(plan.destination.contains("Linux"))
        assertTrue(plan.explanation.contains("Docker"))
    }

    @Test fun androidProjectIsTreatedAsBuildNotLinuxRun() {
        val plan = InstallationPlanner.create(report("Compilación Android", listOf("Proyecto Android")))
        assertEquals("Compilador Android", plan.destination)
    }

    @Test fun unknownProjectDoesNotPromiseAutomaticInstall() {
        val plan = InstallationPlanner.create(report("Sin determinar", emptyList()))
        assertFalse(plan.canPrepareLocally)
        assertTrue(plan.requiresReview)
    }

    private fun report(route: String, detected: List<String>) = CompatibilityReport(
        title = "Test", route = route, summary = "Test", detected = detected,
        nextStep = "Test", confidence = "Orientativo"
    )
}
