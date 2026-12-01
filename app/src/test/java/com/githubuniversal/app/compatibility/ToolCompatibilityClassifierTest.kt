package com.githubuniversal.app.compatibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCompatibilityClassifierTest {
    @Test fun detectsWindowsExecutableAsDesktopOnly() {
        val result = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("release/tool.exe")))
        assertEquals(ExecutionRoute.DESKTOP_ONLY, result.route)
        assertTrue(Blocker.WINDOWS_BINARY in result.blockers)
    }

    @Test fun routesPythonToAndroidWhenRuntimeExists() {
        val result = ToolCompatibilityClassifier.assess(
            ToolEvidence(paths=setOf("main.py"), hasPythonRuntime=true)
        )
        assertEquals(ExecutionRoute.LOCAL_ANDROID, result.route)
    }

    @Test fun doesNotClaimPythonWorksWithoutRuntime() {
        val result = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("main.py")))
        assertEquals(ExecutionRoute.MANUAL_REVIEW, result.route)
        assertTrue(result.reasons.any { it.contains("motor") })
    }

    @Test fun recommendsRemoteForCudaWhenRemoteExists() {
        val result = ToolCompatibilityClassifier.assess(
            ToolEvidence(paths=setOf("train.py"), readme="Requires CUDA and NVIDIA GPU",
                hasPythonRuntime=true, hasRemoteBackend=true)
        )
        assertEquals(ExecutionRoute.REMOTE_COMPUTE, result.route)
        assertTrue(Blocker.CUDA_OR_NVIDIA_GPU in result.blockers)
    }

    @Test fun flagsDockerAsNotNativeAndroidExecution() {
        val result = ToolCompatibilityClassifier.assess(
            ToolEvidence(paths=setOf("Dockerfile", "docker-compose.yml"), hasLinuxUserland=true)
        )
        assertTrue(Blocker.DOCKER_DAEMON in result.blockers)
        assertEquals(ExecutionRoute.DESKTOP_ONLY, result.route)
    }

    @Test fun flagsMacAndLinuxPackages() {
        val mac = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("installer.dmg")))
        val linux = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("package.AppImage")))
        assertTrue(Blocker.MACOS_BINARY in mac.blockers)
        assertTrue(Blocker.LINUX_DESKTOP_BINARY in linux.blockers)
    }

    @Test fun recognizesRustButRequiresItsRuntime() {
        val missing = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("Cargo.toml", "src/main.rs")))
        assertEquals(ExecutionRoute.MANUAL_REVIEW, missing.route)
        assertTrue("Rust" in missing.detectedTechnologies)
        val available = ToolCompatibilityClassifier.assess(
            ToolEvidence(paths=setOf("Cargo.toml", "src/main.rs"), hasRustRuntime=true)
        )
        assertEquals(ExecutionRoute.LOCAL_ANDROID, available.route)
    }

    @Test fun recognizesWebAssemblyAndDoesNotAssumeRuntimeExists() {
        val missing = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("module.wasm")))
        assertEquals(ExecutionRoute.MANUAL_REVIEW, missing.route)
        assertTrue("WebAssembly" in missing.detectedTechnologies)
    }

    @Test fun flagsNativeLibrariesForAnUnsupportedDeviceAbi() {
        val result = ToolCompatibilityClassifier.assess(
            ToolEvidence(paths=setOf("libs/x86_64/libengine.so"), declaredLanguage="C++", deviceAbis=setOf("arm64-v8a"))
        )
        assertTrue(Blocker.UNSUPPORTED_NATIVE_ABI in result.blockers)
        assertEquals(ExecutionRoute.DESKTOP_ONLY, result.route)
    }

    @Test fun unknownRepositoryIsManualReviewNotDesktopOnly() {
        val result = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("README.md", "LICENSE")))
        assertTrue(Blocker.UNKNOWN_BUILD_SYSTEM in result.blockers)
        assertEquals(ExecutionRoute.MANUAL_REVIEW, result.route)
    }

    @Test fun recognizesPHPAndRubyWithTheirOwnRuntimes() {
        val php = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("index.php"), hasPhpRuntime=true))
        val ruby = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("main.rb"), hasRubyRuntime=true))
        assertEquals(ExecutionRoute.LOCAL_ANDROID, php.route)
        assertEquals(ExecutionRoute.LOCAL_ANDROID, ruby.route)
    }

    @Test fun recognizesShellButDoesNotAssumeItIsInstalled() {
        val missing = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("run.sh")))
        val available = ToolCompatibilityClassifier.assess(ToolEvidence(paths=setOf("run.sh"), hasShellRuntime=true))
        assertEquals(ExecutionRoute.MANUAL_REVIEW, missing.route)
        assertEquals(ExecutionRoute.LOCAL_ANDROID, available.route)
    }

    @Test fun recognizesJuliaDartSwiftAndDotNetButRequiresTheirRuntimes() {
        val missing = ToolCompatibilityClassifier.assess(
            ToolEvidence(paths=setOf("src/main.jl", "pubspec.yaml", "Sources/main.swift", "App.csproj"))
        )
        assertEquals(ExecutionRoute.MANUAL_REVIEW, missing.route)
        assertTrue("Julia" in missing.detectedTechnologies)
        assertTrue("Dart" in missing.detectedTechnologies)
        assertTrue("Swift" in missing.detectedTechnologies)
        assertTrue(".NET" in missing.detectedTechnologies)

        val available = ToolCompatibilityClassifier.assess(
            ToolEvidence(
                paths=setOf("src/main.jl"),
                hasJuliaRuntime=true
            )
        )
        assertEquals(ExecutionRoute.LOCAL_ANDROID, available.route)
    }

}
