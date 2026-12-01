# Matriz inicial de compatibilidad

| Familia | Android local | Ruta alternativa | Límite principal |
|---|---|---|---|
| Python puro | Sí, con runtime integrado | PC/servidor | Paquetes nativos necesitan wheels Android compatibles |
| Python científico | Parcial | Servidor Linux | NumPy/Pandas/ML dependen de wheels y ABI |
| Node.js CLI | Posible con runtime compatible | PC/servidor | Addons nativos, procesos y APIs del SO |
| Java/JVM CLI | Parcial | PC/servidor | Memoria, JDK y librerías nativas |
| Kotlin/Android | Build en Android Studio/CI | CI remoto | Requiere SDK, Gradle y toolchain |
| WebAssembly | Sí, con runtime WASM | Cualquier host WASI compatible | WASI/ABI y syscalls soportadas |
| Linux CLI | Parcial en userland | Linux remoto | PRoot comparte kernel; no da root real |
| Docker/Compose | No como daemon Docker normal | Linux remoto | Requiere daemon/VM/host |
| Windows .exe / PowerShell | No nativo | Windows remoto | APIs y formato de ejecutables |
| macOS .app/.dmg | No | macOS remoto | Sistema operativo propietario y APIs |
| CUDA/NVIDIA | No en la mayoría de móviles | Servidor GPU | Drivers y GPU compatibles |
| Kernel modules/root | No en Android estándar | Host dedicado | Privilegios de kernel |

La matriz es orientativa. La decisión final debe usar manifiestos, arquitectura, versión Android, ABI, capacidades reales y pruebas de ejecución.
