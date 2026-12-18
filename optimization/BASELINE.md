# BASELINE - Rocket AndroidIDE

Referencia inicial del plan de optimización.

- Repositorio: `Rocket-Space/AndroidIDE`
- Rama: `main`
- Commit inicial: `71a09b27d5a35459d53733a40c8be7bc77c80b72`
- Etiqueta de referencia: `pre-optimization-baseline`

## Configuración de compilación

| Componente | Versión |
| --- | --- |
| Gradle | 9.9.4 |
| Android Gradle Plugin | 9.5.3 |
| Kotlin | 2.5.0 |
| KSP | 2.3.16 |
| NDK | 26.1.10909125 |
| compileSdk / build-tools | 36 / 36.0.0 |
| minSdk / targetSdk | 26 / 28 |
| Rust (entorno local) | 1.100.1 |
| JDK del CI | 21 (tooling API en 17) |

## APK release arm64-v8a medido

`v2.7.4-beta`: **83.042.086 bytes (79,2 MiB)**.

Componentes más grandes (real, `unzip -l`):

| Componente | Bytes |
| --- | --- |
| assets/data/common/android.jar | 27.768.026 |
| lib/arm64-v8a/libtermux-bootstrap.so | 27.301.024 |
| assets/data/common/tooling-api-all.jar | 18.896.622 |
| classes.dex + classes2.dex | 16.903.444 |
| lib/arm64-v8a/libaapt2.so | 4.588.600 |
| lib/arm64-v8a/libtree-sitter-kotlin.so | 4.178.056 |

## Alineación ELF (APK v2.7.4-beta)

Todas las librerías nativas tienen segmentos `LOAD` con `Align 0x1000` (4 KB):

| Librería | Alineación |
| --- | --- |
| libaapt2.so | 0x1000 |
| libandroid-tree-sitter.so | 0x1000 |
| libandroidide_search.so | 0x1000 |
| liblocal-socket.so | 0x1000 |
| libtermux-bootstrap.so | 0x1000 |
| libtermux.so | 0x1000 |
| libtree-sitter-{java,json,kotlin,log,xml}.so | 0x1000 |

Alineación ZIP: las entradas `lib/**/*.so` están **comprimidas** (`useLegacyPackaging = true`), por lo que la alineación ZIP de 16 KB no aplica a este artefacto; se documenta como decisión de empaquetado.

## Rendimiento Rust inicial (`native/search`)

Medido en el dispositivo (release) con `native/search/examples/bench.rs`:

| Escenario | Tiempo |
| --- | --- |
| 1.000 archivos | 24,27 ms |
| 10.000 archivos | 212,20 ms |
| 10.000 archivos + 10.000 excluibles | 1.660,34 ms |

## Tests

- Rust: pendiente de registro en este informe.
- Kotlin/Android: se ejecutan en GitHub Actions (el entorno local no compila el APK).

## Problemas encontrados

1. Librerías nativas con alineación ELF de 4 KB (requisito 16 KB para Android 2026/2027).
2. `TerminalBootstrapPackagesPlugin` descarga las 3 ABIs durante la configuración.
3. `SetupAapt2Task` descarga las 3 ABIs aunque el release sea arm64.
4. `AddAndroidJarToAssetsTask` declara el android.jar como `@Internal`.
5. `MemoryUsageWatcher` ignora `updateInterval` y muestrea siempre.
6. `CodeEditorView` crea un hilo dedicado por editor.
7. `IDEApplication` usa `GlobalScope` e inicializa Tree-sitter en el constructor.
8. `.gitignore`/submódulo `logback-android` aparece sucio por artefactos de build.
9. Reglas ProGuard amplias (`-dontobfuscate`, `-dontwarn **`, keeps globales).

## Limitaciones del entorno

- No se puede compilar el APK Android en el dispositivo: el NDK oficial es solo para hosts x86_64. Las compilaciones Android se hacen en GitHub Actions.
- No hay dispositivo Android 16 con páginas de 16 KB conectado: la validación es estática (ELF/ZIP) y queda pendiente la prueba física.
- AAPT2 y Termux Bootstrap dependen de repositorios externos (`AndroidIDEOfficial/platform-tools`, `AndroidIDEOfficial/terminal-packages`); no se modifican desde este fork.
