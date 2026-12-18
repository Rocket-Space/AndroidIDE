# Informe final de optimización

Fecha: 2026-12-18.
Repositorio: `Rocket-Space/AndroidIDE`, rama `main`.
Punto de partida: `71a09b2` (tag `pre-optimization-baseline`).

## 1. Resumen

Se optimizó el motor Rust de búsqueda (con benchmarks), se corrigió la
compatibilidad con páginas de 16 KB en las bibliotecas compiladas en este
repositorio (verificado sobre el APK real de CI), se redujeron descargas y se
mejoró la cacheabilidad de las tareas de Gradle, se corrigieron ciclos de vida
de Kotlin (editor y watcher de memoria), se propagó la cancelación de búsqueda
de Kotlin a Rust, y se documentaron las estrategias de R8, tamaño de APK y
compatibilidad de Android sin aplicar cambios que no se puedan validar.

Además se diagnosticó y corrigió un crash de arranque preexistente (no causado
por estos cambios): la app no abría en ninguna versión desde al menos v2.7.1.

## 2. Commits

```
1b53b9e perf(rust): optimize filesystem search
61b27b9 perf(gradle): defer downloads and improve task caching
a97f932 fix(android): support 16 kb page sizes
a24d90f ci: require persistent signing key on main and speed up test jobs
7a82f8e perf(android): improve editor and memory lifecycle
2d0b62d perf(rust): propagate search cancellation through jni
6ca25d5 chore(optimization): add native alignment checker and reports
ec41b51 ci: keep only the two most recent workflow runs
bdf4177 docs(optimization): record ci verification results
6a068f1 fix(tools): validate native checker arguments
0e723ac fix(rust): compare walk order against the filesystem traversal
040e2dc fix(android): package autoservice registrations for legacy kapt
531b9be fix(android): keep room database constructors for r8
```

## 3. Archivos modificados

- Rust: `native/search/src/lib.rs`, `native/search-jni/src/lib.rs`,
  `native/search/examples/bench.rs`, `native/search/examples/bench_ext.rs`,
  `native/.cargo/config.toml`.
- Kotlin/Java: `CodeEditorView.kt`, `MemoryUsageWatcher.kt`, `IDEApplication.kt`,
  `NativeSearch.java`, `RecursiveFileSearcher.java`, `ProjectHandlerActivity.kt`.
- Gradle: `TerminalBootstrapPackagesPlugin.kt`, `SetupAapt2Task.kt`,
  `AddAndroidJarToAssetsTask.kt`, `GradleWrapperGeneratorTask.kt`,
  `AndroidIDEAssetsPlugin.kt`, `DownloadUtils.kt`, `BuildConfig.kt`,
  `core/app/build.gradle.kts`, `Application.mk` (3 módulos).
- CI: `.github/workflows/build.yml`, `.github/workflows/delete_workflows.yml`.
- Herramientas y documentación: `scripts/check_native_libs.py`, `optimization/*.md`.

## 4. Tests ejecutados

| Test | Dónde | Resultado |
| --- | --- | --- |
| Rust workspace (21 tests) | local + CI | Pasan |
| Build-logic `:plugins:compileKotlin` | local | Pasa |
| APK debug y release | CI | Pasan |
| Verificación ELF/ZIP del APK | CI | Pasa |
| Tooling API | CI | Pasa |
| Unit tests | CI | Pasan (run 50264893467) tras revertir `--parallel` |
| Prune old CI runs | CI | Pasa; deja 2 runs por workflow |
| Arranque en dispositivo (debug) | Dispositivo real | Abre en `OnboardingActivity` tras el fix de servicios |
| Arranque en dispositivo (release) | Dispositivo real | Abre en `OnboardingActivity` tras el keep de Room |

## 5. Tests fallidos

- `ApplicationIDComputationTest` (2 casos, `:tooling:impl:test`) falló en el job
  de unit tests del run 50244340447: esperaba 4 variantes y recibió 2. El job
  equivalente de Tooling API, sin `--parallel`, pasó. Se eliminó `--parallel`
  del comando de tests y los unit tests pasaron en el run 50264893467.
- `keeps_walk_order` (`native/search`) falló en el run 50246928672 porque
  asumía el orden de `readdir`, que no está garantizado. Ahora el test compara
  contra el orden real de `WalkDir`; pasó en el run 50264893467.

El run final 50264893467 terminó en verde: prepare version, prune, Rust tests,
unit tests, APK debug y release, Tooling API, publish y GitHub release.

## 6. Benchmarks Rust (antes → después)

| Escenario | Antes | Después |
| --- | --- | --- |
| 1.000 archivos | 22,8 ms | 19,1 ms |
| 10.000 archivos | 233,9 ms | 165,3 ms |
| 10k + 10k excluibles | 728,1 ms / 47,6 MB | 196,3 ms / 3,68 MB |
| 50.000 archivos | 1045,8 ms / 47,5 MB | 898,6 ms / 10,5 MB |
| 100 archivos de 2 MB | no soportado | 964 ms / 6,56 MB |
| Límite de 1.000 resultados | no soportado | 19,3 ms |
| Cancelación a los 20 ms | no soportado | 26,9 ms |

Detalle y metodología en `RUST-BENCHMARKS.md`.

## 7. Tamaño del APK

| Versión | Bytes |
| --- | --- |
| v2.7.4-beta (línea base) | 83.042.086 |
| CI 2026-12-18 (run 50244340447) | 82.895.306 |
| CI 2026-12-18 (run 50302804024, con los fixes de arranque) | 83.087.623 |

Las diferencias (±0,2 %) están dentro de la variación normal entre builds y no
son una optimización de tamaño atribuible a estos cambios. La reducción real de
tamaño requiere la modularización diseñada en `APK-SIZE-STRATEGY.md`, que no se
implementó en el flujo estable por riesgo y falta de validación en dispositivo.

## 8. Memoria

- Rust: pico de 47,5 MB → 10,5 MB en 50k archivos; 47,6 MB → 3,68 MB con
  directorios excluibles.
- App Android: no medida en este entorno (sin dispositivo/emulador conectado).

## 9. Compatibilidad 16 KB (verificada en el APK de CI)

| Biblioteca | Antes | Después |
| --- | --- | --- |
| libandroidide_search.so | 0x1000 | 0x4000 |
| libtermux-bootstrap.so | 0x1000 | 0x4000 |
| libtermux.so | 0x1000 | 0x4000 |
| liblocal-socket.so | 0x1000 | 0x4000 |
| libaapt2.so (externo) | 0x1000 | 0x1000 (bloqueado) |
| libandroid-tree-sitter.so (externo) | 0x1000 | 0x1000 (bloqueado) |
| libtree-sitter-*.so (externo) | 0x1000 | 0x1000 (bloqueado) |

## 10. Gradle

- Las descargas del bootstrap del terminal y de AAPT2 se hacen en ejecución y
  solo para las ABIs pedidas (CI usa `arm64-v8a`: 1 ABI en lugar de 3).
- `androidJar` y los archivos del wrapper son inputs reales; las tareas de
  assets son cacheables.
- `DownloadUtils` verifica SHA-256 por streaming y tiene timeouts.

## 11. Kotlin

- `CodeEditorView`: se eliminó un hilo dedicado por editor; lectura/escritura
  usa un único dispatcher compartido de un carril.
- `MemoryUsageWatcher`: respeta `updateInterval`, cancela su job, usa un
  dispatcher compartido, no muestrea sin listener y deja de trabajar en
  segundo plano.
- `IDEApplication`: `GlobalScope` sustituido por un ámbito de aplicación;
  carga de Tree-sitter y de esquemas revisada.

## 12. R8

Se añadió una única regla (ninguna se eliminó):

```
-keep class * extends androidx.room.RoomDatabase { <init>(); }
```

R8 full mode eliminaba el constructor de `androidx.work.impl.WorkDatabase_Impl`,
que Room instancia por reflexión, y el APK release crasheaba en
`InitializationProvider`. Verificado en el dispositivo antes y después. El resto
de reglas siguen justificadas en `R8-ANALYSIS.md`.

## 12b. Crash de arranque preexistente

La app no abría (crash instantáneo) desde al menos v2.7.1. Causas encontradas y corregidas:

1. `com.android.legacy-kapt` no empaqueta los `META-INF/services` generados por
   `@AutoService` en los módulos que lo usan. `ToolsManager.init` fallaba con
   `ServiceNotFoundException: IDEBuildConfigProvider`. Se añadieron los 12
   archivos de servicio como recursos estáticos en `core/app`, `core/actions`,
   `core/projects`, `utilities/templates-impl` y `xml/utils`.
2. R8 full mode eliminaba el constructor de las bases de datos Room. Ver sección 12.

Ambos se reprodujeron y verificaron con el dispositivo real (Shizuku/rish
para logs, `dumpsys dropbox`, `idelog.txt`), instalando los APK debug y release
recién compilados por CI.

## 13. Problemas pendientes y dependencias externas

- AAPT2 (repo `AndroidIDEOfficial/platform-tools`) y Tree-sitter (Maven) siguen
  con alineación de 4 KB: requieren nuevas publicaciones externas.
- Falta la prueba física en un dispositivo con páginas de 16 KB.
- La modularización del APK queda como diseño documentado.
- `targetSdk` sigue en 28; `ANDROID-COMPATIBILITY.md` describe el impacto.
- El tag de versión lo crea `prepare_version` antes del build; si un job falla
  queda un tag huérfano. Ejemplos reales: `v2.7.5-beta` no tiene release y
  `v2.7.6-beta` se publicó desde un run con el job de Rust fallido (el APK era
  válido). Se añadió `rust_tests` a las dependencias de la release para que no
  vuelva a ocurrir.

## 14. Validación manual requerida

- Completar el onboarding y probar edición, terminal, búsqueda en proyecto y
  compilación de un proyecto (el arranque ya está verificado en dispositivo).
- Probar varias pestañas de editor y rotación.
- Probar en un dispositivo con páginas de 16 KB.
