# AndroidIDE Live Development Engine

## Fase 0 - Auditoría y plan técnico real

Fecha: 2026-12-18. Repositorio: `Rocket-Space/AndroidIDE` (GPL-3.0).

## 1. Arquitectura verificada del repositorio

| Área | Estado comprobado |
| --- | --- |
| Build | Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, KSP 2.3.16, JDK 17 (CI usa 21 para algunos jobs) |
| SDK | compileSdk 36, minSdk 26, targetSdk 28 |
| UI | **Android Views + ViewBinding**. No hay Compose en el proyecto (0 referencias en build files y código) |
| App | `core/app`: `IDEApplication`, actividades del IDE, editor Sora (Views), LSP Java/XML, Tooling API |
| Terminal | Fork de Termux (`termux/*`): `libtermux.so`, `liblocal-socket.so`, API `LocalSocket`/`LocalServerSocket` en `termux/shared` |
| Nativos | Rust (`native/search`), C/C++ de Termux (ndkBuild), bibliotecas externas (Tree-sitter, AAPT2) |
| Tests | JUnit 4, Robolectric 4.18.1, Roborazzi 1.82.0 (integrado en este ciclo), Espresso en CI |
| CI | GitHub Actions: build debug/release, tests unitarios, Tooling API, Rust, emulador opcional |
| Permisos | `MANAGE_EXTERNAL_STORAGE`, `FOREGROUND_SERVICE`, `REQUEST_INSTALL_PACKAGES`, `POST_NOTIFICATIONS`, servicio de build y de logs |
| Scripts | `scripts/download_key.sh`, `scripts/run_instrumentation_tests.sh`, `scripts/device_preview.py` (nuevo) |

`device_preview.py` (ya en el repo) controla el dispositivo real vía Shizuku:
capturas, toques, swipe, texto, teclas, dump de UI, lanzar/parar apps, instalar
APKs y listar apps. Está probado en el dispositivo. Es la base de la Fase 8.

## 2. Proyectos externos investigados

| Proyecto | Licencia | Lenguaje | Estado | Conclusión preliminar |
| --- | --- | --- | --- | --- |
| CodeOnTheGo (`quickbuild/{core,daemon,protocol,runtime}`) | GPL-3.0 | Java | Activo (2026) | Licencia compatible con AndroidIDE. Es la referencia más seria para compilación incremental y hot reload. Requiere estudiar el daemon y el protocolo en detalle antes de reutilizar código. |
| A2UI | Apache-2.0 | TypeScript | Activo (2026) | La especificación es JSON; el renderizador oficial es para Compose. AndroidIDE usa Views, así que se puede adoptar el **protocolo** con un renderer de Views propio, o empezar con un DSL JSON compatible. No implica migrar el IDE a Compose. |
| quickjs-android | Apache-2.0 | C | Sin mantenimiento desde 2021 | Integrable, pero desactualizado y con riesgo de seguridad. Se evalúa como opcional detrás de una abstracción; el Action Registry en Kotlin es la base. |
| Roborazzi | Apache-2.0 | Kotlin | Activo | Ya integrado (1.82.0) con Robolectric para capturas JVM. |

Ninguno se ha copiado: solo se han consultado metadatos y estructura.

## 3. Matriz de viabilidad

| Fase | Viabilidad | Motivo |
| --- | --- | --- |
| 1. IDE Bridge | **Alta** | Ya existe IPC Unix (`LocalSocket`) en Termux; el protocolo JSON-RPC y el CLI son trabajo propio y testeable. |
| 2. Live UI Runtime | **Media** | Paneles dinámicos con Views y DSL JSON son factibles dentro del proceso. A2UI nativo no está disponible para Views; se haría un renderer propio compatible. |
| 3. Dynamic Action Runtime | **Media-alta** | Un registry Kotlin con permisos y timeouts es directo. QuickJS es opcional y no mantenido. |
| 4. Testing Engine | **Alta** | Robolectric + Roborazzi ya funcionan en JVM; Espresso existe en CI. |
| 5. Hot Reload Kotlin/Java | **Baja-media** | ART no permite reemplazar clases ya cargadas. `DexClassLoader` solo carga módulos nuevos, no sustituye clases existentes. Quick Build de CodeOnTheGo es la vía a estudiar. JVMTI solo en debug. |
| 6. Native Runtime | **Baja** | Una `.so` cargada no se puede sustituir; como mucho se puede reiniciar el módulo/proceso de forma selectiva. |

No se promete sustitución de clases ni de bibliotecas nativas cargadas sin demostrarlo.

## 4. Plan por fases

### Fase 1 - IDE Bridge

Entregables:

- Protocolo JSON-RPC 2.0 propio sobre `LocalSocket` (nombre `androidide-ide-bridge`).
- Servidor en la app (proceso principal), con autorización local y validación de argumentos.
- CLI `scripts/ide-bridge.py` para usar desde el terminal.
- Operaciones: `ide.panel.*`, `ide.preview.*`, `ide.action.execute`, `ide.test.*`, `ide.logs.*`, `ide.build.*`, `ide.runtime.status`.
- Pruebas unitarias del protocolo/validación y prueba de integración en dispositivo.

### Fase 2 - Live UI Runtime

- DSL JSON propio (`{"type":"column","children":[{"type":"button","id":"run",...}]}`).
- Renderer a Views con IDs estables, estado y actualizaciones incrementales.
- Paneles creados/editados/eliminados en caliente desde el bridge.
- Catálogo extensible: texto, botón, input, lista, selector, menú.
- Evaluar la adopción posterior del protocolo A2UI.

### Fase 3 - Dynamic Action Runtime

- `ActionRegistry` Kotlin con `context.ide.*` controlado.
- Registro, modificación, borrado, ejecución, resultados, errores, cancelación y reinicio.
- Límites de tiempo y permisos; sin acceso arbitrario a archivos, reflexión, comandos ni `Context`.
- QuickJS detrás de una interfaz, solo si aporta valor medido.

### Fase 4 - Testing Engine

- Ejecución de un test individual desde el bridge.
- Clics simulados, navegación, estados y aserciones con Robolectric.
- Capturas y comparación con Roborazzi.
- Espresso en dispositivo para integración.

### Fase 5 - Quick Build y módulos dinámicos

- Estudiar el daemon de CodeOnTheGo.
- Compilación incremental persistente cuando sea compatible.
- `DexClassLoader` solo para módulos independientes.
- JVMTI como experimento exclusivo de debug.

### Fase 6 - Native Runtime

- Compilación incremental de Rust/JNI/C/C++.
- Módulos reiniciables y reinicio selectivo.
- Documentar lo que no se puede sustituir en caliente.

## 5. Limitaciones del entorno

- El APK completo solo se compila en GitHub Actions (~15-20 min por iteración).
- Hay dispositivo real con Shizuku para pruebas de runtime y logs.
- No hay dispositivo con páginas de 16 KB.
- Cada fase se valida con tests ejecutados, no por inspección.

## 6. Próximo paso

Implementar la Fase 1 (IDE Bridge): protocolo, servidor, cliente y pruebas.
