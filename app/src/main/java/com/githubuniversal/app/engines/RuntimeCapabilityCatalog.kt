package com.githubuniversal.app.engines

enum class RuntimeFamily {
    PYTHON, NODE, JVM, RUST, GO, C_CPP, PHP, RUBY, PERL, LUA, SHELL, R,
    JULIA, DART, SWIFT, DOTNET, WEBASSEMBLY, LINUX_USERLAND, DOCKER_OCI, DESKTOP_GUI, CUDA, KERNEL
}

data class RuntimeCapability(
    val family: RuntimeFamily,
    val displayName: String,
    val localTermux: Boolean,
    val requiresComputer: Boolean,
    val notes: String
)

object RuntimeCapabilityCatalog {
    val all: List<RuntimeCapability> = listOf(
        RuntimeCapability(RuntimeFamily.PYTHON, "Python", true, false, "Scripts y paquetes compatibles con Android/Termux."),
        RuntimeCapability(RuntimeFamily.NODE, "Node.js", true, false, "CLI y servicios Node.js; revisar módulos nativos."),
        RuntimeCapability(RuntimeFamily.JVM, "Java / Kotlin", true, false, "CLI JVM; las compilaciones Android necesitan SDK."),
        RuntimeCapability(RuntimeFamily.RUST, "Rust", true, false, "Cargo y compilación nativa, sujetos a RAM y ABI."),
        RuntimeCapability(RuntimeFamily.GO, "Go", true, false, "CLI Go y compilaciones compatibles con Android."),
        RuntimeCapability(RuntimeFamily.C_CPP, "C / C++", true, false, "Clang, Make y CMake para targets compatibles."),
        RuntimeCapability(RuntimeFamily.PHP, "PHP", true, false, "CLI y herramientas PHP."),
        RuntimeCapability(RuntimeFamily.RUBY, "Ruby", true, false, "CLI y herramientas Ruby."),
        RuntimeCapability(RuntimeFamily.PERL, "Perl", true, false, "Scripts y herramientas Perl."),
        RuntimeCapability(RuntimeFamily.LUA, "Lua", true, false, "Scripts Lua."),
        RuntimeCapability(RuntimeFamily.SHELL, "Shell / Bash", true, false, "Automatización CLI y scripts de terminal."),
        RuntimeCapability(RuntimeFamily.R, "R", true, false, "Análisis estadístico; requiere comprobar paquetes y RAM."),
        RuntimeCapability(RuntimeFamily.JULIA, "Julia", false, true, "CLI remoto; descarga de paquetes desactivada hasta autorizar red."),
        RuntimeCapability(RuntimeFamily.DART, "Dart", false, true, "Dart CLI y scripts; proyectos Flutter necesitan adaptador Android/GUI."),
        RuntimeCapability(RuntimeFamily.SWIFT, "Swift", false, true, "Compilación Swift para destinos Linux compatibles; apps iOS requieren macOS/Xcode."),
        RuntimeCapability(RuntimeFamily.DOTNET, ".NET", false, true, "SDK .NET CLI; WPF/WinForms/desktop GUI requieren Windows."),
        RuntimeCapability(RuntimeFamily.WEBASSEMBLY, "WebAssembly", false, false, "Necesita un runtime WASM compatible que aún no está integrado."),
        RuntimeCapability(RuntimeFamily.LINUX_USERLAND, "Linux userland", true, false, "PRoot puede proporcionar una distribución Linux sin root, con limitaciones de kernel."),
        RuntimeCapability(RuntimeFamily.DOCKER_OCI, "Docker / OCI", false, true, "Necesita un motor remoto o funciones OCI sin daemon que no requieran kernel real."),
        RuntimeCapability(RuntimeFamily.DESKTOP_GUI, "Aplicaciones de escritorio", false, true, "Requiere PC con Windows, macOS o Linux y una interfaz gráfica."),
        RuntimeCapability(RuntimeFamily.CUDA, "CUDA / GPU NVIDIA", false, true, "Requiere ordenador/servidor con GPU y controladores compatibles."),
        RuntimeCapability(RuntimeFamily.KERNEL, "Módulos de kernel / privilegios", false, true, "No disponible para una app Android normal; requiere equipo y permisos del sistema.")
    )
}
