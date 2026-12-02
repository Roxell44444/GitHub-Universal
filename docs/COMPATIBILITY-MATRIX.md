# Matriz de compatibilidad actual

La compatibilidad tiene tres niveles distintos: detectar un lenguaje, disponer de su runtime y poder ejecutar el proyecto completo con sus dependencias y servicios. Una detección no significa que el proyecto esté listo para ejecutarse.

| Tecnología o familia | Android / Termux | PC agent Docker | Límite importante |
|---|---|---|---|
| Python | Sí, si se instala el paquete Termux y las bibliotecas son compatibles | Sí | Wheels nativas pueden no existir; paquetes no se instalan automáticamente |
| Node.js / JavaScript | Sí, Termux | Sí | Addons nativos y APIs del sistema pueden requerir PC |
| Java / JVM | Parcial, JDK Termux | Sí | El CLI no equivale a Android SDK/Gradle ni a apps GUI |
| Kotlin/JVM | Parcial según build/runtime | Puede usar JDK | Kotlin/Android necesita SDK, Gradle y toolchain Android |
| Go | Sí, Termux | Sí | Targets nativos, CGO y dependencias de red requieren revisar |
| Rust / Cargo | Sí, Termux | Sí | Cargo/dependencias pueden necesitar red; el contenedor ejecuta offline por defecto |
| C / C++ | Sí para casos simples con Clang | Sí para CLI simple | GUI, ABI/NDK, librerías del sistema o toolchains especiales requieren adaptación |
| PHP, Ruby, Perl, Lua, Shell | Ejecución automática para proyectos/paquetes comunes | Sí | Los gestores locales pueden ejecutar scripts de build; requiere confirmación |
| R | Requiere paquete/runtime disponible en Termux | Sí | Paquetes R pueden depender de compiladores, sistema o red |
| Julia | No se ofrece como runtime Termux integrado | Sí | Paquetes Julia deben estar disponibles; red remota desactivada por defecto |
| Dart | No se ofrece como runtime Termux integrado | Sí | Flutter/Android/iOS requiere toolchain adicional; GUI no se ejecuta en el agente |
| Swift | No se ofrece como runtime Termux integrado | Sí, para CLI compatible en Linux | Apple frameworks, Xcode, apps iOS/macOS y destinos Apple requieren macOS |
| .NET | No se ofrece como runtime Termux integrado | Sí | WPF/WinForms o APIs Windows requieren Windows real |
| WebAssembly / WASI | Motor aún por integrar | Runtime Wasmtime con límites de fuel, memoria y filesystem | No todos los módulos WASI ni APIs de host están disponibles |
| Linux CLI / PRoot | Termux/PRoot opcional | Docker Linux CLI | PRoot comparte el kernel Android; no proporciona root/kernel completo |
| Make / CMake / Meson / scripts CLI | Adaptadores locales según paquetes instalados | Imagen Linux general de herramientas | No es una GUI; los proyectos pueden requerir librerías o servicios específicos |
| GitHub Releases binarios | No se instala un binario Linux automáticamente | Se intenta último Release Linux para la arquitectura del contenedor si falla detección | Solo archivos Linux compatibles; verificación SHA-256 cuando GitHub publica digest |
| Dockerfile / Compose de un repositorio | No como daemon Docker estándar | No se ejecuta el Dockerfile recibido | Solo se usan imágenes de runtime aprobadas; no se ejecutan hooks de terceros |
| Windows/macOS GUI | No | No por el agente CLI actual | Requiere un PC con SO y GUI adecuados y un adaptador de escritorio futuro |
| CUDA / GPU | No en un Android normal | No configurado en la versión actual | Necesita GPU y drivers compatibles y un runner especializado |
| Módulos de kernel / privilegios | No en Android estándar | No mediante el contenedor endurecido | Requiere equipo y permisos del sistema específicos |

## Reglas del clasificador

- Un proyecto sin runtime instalado se envía a revisión manual, no se etiqueta como listo para Android.
- Los binarios Windows/macOS/Linux de escritorio no se tratan como APK.
- Docker, CUDA, módulos de kernel y GUI son bloqueos específicos; un PC remoto solo ayuda si existe un adaptador compatible.
- La lista de runtimes cambia por versión; consultar el catálogo del PC agent y el estado del motor Termux en la aplicación.
