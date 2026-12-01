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
        assertTrue(plan.steps.any { it.contains("punto de inicio") })
    }

    @Test fun missingPythonRuntimeDoesNotPromiseLocalPreparation() {
        val plan = InstallationPlanner.create(report("Revisión manual", listOf("Python"), "Orientativo · requiere revisión"))
        assertFalse(plan.canPrepareLocally)
        assertFalse(plan.requiresRemoteEngine)
        assertTrue(plan.requiresReview)
    }

    @Test fun gpuProjectIsRoutedToRemoteEnvironment() {
        val plan = InstallationPlanner.create(report("Equipo/servidor remoto", listOf("CUDA")))
        assertTrue(plan.requiresRemoteEngine)
        assertFalse(plan.canPrepareLocally)
        assertTrue(plan.availability.contains("todavía no está habilitada"))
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

    @Test fun kotlinJvmIsNotMisclassifiedAsUnknown() {
        val plan = InstallationPlanner.create(report("Android local", listOf("JVM")))
        assertTrue(plan.canPrepareLocally)
        assertTrue(plan.destination.contains("Java/Kotlin"))
    }

    @Test fun desktopOnlyToolsAreNotOfferedAsPhoneInstalls() {
        val plan = InstallationPlanner.create(report("Solo ordenador", listOf("Binario de Windows")))
        assertFalse(plan.canPrepareLocally)
        assertTrue(plan.requiresRemoteEngine)
    }

    @Test fun unknownProjectDoesNotPromiseAutomaticInstall() {
        val plan = InstallationPlanner.create(report("Revisión manual", emptyList()))
        assertFalse(plan.canPrepareLocally)
        assertTrue(plan.requiresReview)
    }

    private fun report(
        route: String,
        detected: List<String>,
        confidence: String = "Orientativo"
    ) = CompatibilityReport(
        title = "Test", route = route, summary = "Test", detected = detected,
        nextStep = "Test", confidence = confidence
    )
}
