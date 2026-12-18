# CI y Gradle

## Cambios en GitHub Actions (`.github/workflows/build.yml`)

- NDK actualizado a `28.2.13676358` en todos los jobs que instalan paquetes del SDK.
- Nuevo paso **"Verify native libraries (16 KB pages)"** tras ensamblar cada APK:
  ejecuta `scripts/check_native_libs.py` sobre el APK arm64 y falla el job si una
  biblioteca propia no tiene los segmentos `LOAD` alineados a 16 KB.
- Firma:
  - En PR/ramas se permite una clave efímera para pruebas.
  - En `main`, si no existe `IDE_SIGNING_KEY_BIN`, el job falla antes de compilar
    y publicar ("Official builds on main require the persistent signing key").
  - Los secretos nunca se imprimen en los logs.
- Tests de unidad y de Tooling API pasan a usar `--parallel --build-cache`,
  igual que el ensamblado del APK.

## Cambios en Gradle

| Tarea/plugin | Antes | Después |
| --- | --- | --- |
| `TerminalBootstrapPackagesPlugin` | Descargaba las 3 ABIs en tiempo de configuración y escribía el `.S` al configurar | Tarea `prepareTermuxBootstrap` que descarga en ejecución solo las ABIs pedidas, verifica SHA-256 y genera el `.S` como output |
| `SetupAapt2Task` | Descargaba siempre las 3 ABIs | Descarga solo las ABIs incluidas en el build (`ide.build.abis`), con `@Input` y `@CacheableTask` |
| `AddAndroidJarToAssetsTask` | `androidJar` era `@Internal` | `@InputFile` con `RegularFileProperty` y `@CacheableTask` |
| `GradleWrapperGeneratorTask` | `projectDirectory` era `@Internal` | Los 4 archivos del wrapper son `@InputFiles`; tarea cacheable |
| `DownloadUtils` | Leía el archivo entero en memoria para verificar el hash y no tenía timeouts | Hash por streaming y timeouts de conexión/lectura |

Efecto esperado: menos descargas (1 ABI en lugar de 3 en CI, que compila
`arm64-v8a`), trabajo fuera de la fase de configuración y reutilización de la
caché de build para los artefactos descargados. No he podido medir tiempos de CI
desde este entorno.

## Gestión de tags

`prepare_version` crea y empuja un tag `vX.Y.Z-beta` antes de compilar. Si un job
posterior falla, el tag queda huérfano (apunta a un commit sin release). Se
mantiene el comportamiento porque los jobs necesitan el tag para coordinar la
versión, pero conviene limpiarlo a mano:

```
git push origin :refs/tags/vX.Y.Z-beta
```

Una mejora futura sería crear el tag dentro del job de release (después de
validar) o borrarlo automáticamente si algún job de validación falla.

## Retención de runs y artefactos

Regla impuesta: cada ejecución de `build.yml` incluye el job `prune_old_runs`,
que deja como máximo **2 runs** del workflow `Build and test` (el actual y el
anterior) y borra los runs ya terminados más antiguos junto con sus artefactos
(logs, APKs, mappings). El workflow manual `delete_workflows.yml` aplica la
misma regla a todos los workflows (`keep`, por defecto 2).

- Los runs en curso no se pueden borrar (la API solo permite borrar runs
  terminados), por eso el run actual cuenta como uno de los 2.
- Si el token no tiene permiso `actions: write` (por ejemplo un PR desde un
  fork), el borrado se omite con un warning y el CI no falla.
- Limpieza inicial realizada el 2026-12-18: 70 runs borrados; quedan 2 por
  workflow.

## Firma

- PR y ramas: clave efímera generada en el propio job (solo para pruebas).
- `main`: obligatorio `IDE_SIGNING_KEY_BIN`; el workflow falla si falta.
- La release de GitHub se publica únicamente si los jobs de build y publish
  terminaron correctamente.
