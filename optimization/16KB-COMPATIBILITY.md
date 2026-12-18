# Compatibilidad con páginas de memoria de 16 KB

Android 15+ puede ejecutarse con páginas de memoria de 16 KB. Todas las
bibliotecas nativas que se cargan en esos dispositivos deben tener sus segmentos
`PT_LOAD` alineados a 16384 bytes (`0x4000`). La alineación ELF es independiente
de la alineación ZIP: la primera es la que exige el cargador; la segunda solo
importa si las bibliotecas se empaquetan sin comprimir.

## Cambios aplicados

| Área | Cambio |
| --- | --- |
| NDK | `26.1.10909125` → `28.2.13676358` (r28c) en `BuildConfig` y en todos los workflows |
| Rust | `native/.cargo/config.toml` con `-C link-arg=-Wl,-z,max-page-size=16384` para `aarch64-linux-android` y `armv7-linux-androideabi` |
| Rust (Gradle) | `cargoBuildAndroid` añade la bandera a `RUSTFLAGS` (tiene prioridad sobre la configuración de Cargo) |
| ndkBuild | `APP_SUPPORT_FLEXIBLE_PAGE_SIZES := true` en los tres módulos con código C/C++ (`termux/application`, `termux/emulator`, `termux/shared`) |
| CI | `scripts/check_native_libs.py` + paso "Verify native libraries (16 KB pages)" en `build.yml` |

La versión de NDK se eligió comprobando el repositorio oficial de Google
(`https://dl.google.com/android/repository/repository2-3.xml`): r28c existe y es
la última r28 estable. Se prefiere r28 a r29/r30 para no forzar la migración de
los `Android.mk` de Termux, que siguen usando ndk-build.

## Verificación local (Rust)

Compilado con el clang de Termux para `aarch64-linux-android` y la configuración
del repositorio:

```
$ llvm-readelf -l target/aarch64-linux-android/release/libandroidide_search.so
  LOAD 0x000000 ... R E 0x4000
  LOAD 0x068d40 ... RW  0x4000
  LOAD 0x06b2a0 ... RW  0x4000
```

Antes del cambio, el APK publicado tenía `Align 0x1000` en todas las bibliotecas
(ver `BASELINE.md`). El verificador también se probó contra una biblioteca
compilada con `-Wl,-z,max-page-size=4096`: el script falla como se espera.

## Verificación sobre el APK de CI (2026-12-18)

APK release arm64-v8a generado por GitHub Actions (run 50244340447):
**82.895.306 bytes**. Salida de `scripts/check_native_libs.py`:

| Biblioteca | Segmentos LOAD | Estado |
| --- | --- | --- |
| libandroidide_search.so | 0x4000 (×4) | 16 KB OK |
| liblocal-socket.so | 0x4000 (×3) | 16 KB OK |
| libtermux-bootstrap.so | 0x4000 (×2) | 16 KB OK |
| libtermux.so | 0x4000 (×2) | 16 KB OK |
| libaapt2.so | 0x1000 (×4) | Externo, pendiente |
| libandroid-tree-sitter.so | 0x1000 (×3) | Externo, pendiente |
| libtree-sitter-*.so | 0x1000 (×2) | Externo, pendiente |

Todas las bibliotecas compiladas en este repositorio están alineadas a 16 KB en
el APK real. Las externas siguen a 4 KB y quedan documentadas como bloqueos.

## Clasificación de las bibliotecas del APK

| Biblioteca | Origen | Clasificación | Estado |
| --- | --- | --- | --- |
| libandroidide_search.so | `native/` (Rust) | Recompilable en este repo | Corregida (`0x4000` verificado localmente) |
| libtermux-bootstrap.so | `termux/application` (ndkBuild) + blob descargado | Recompilable en este repo | Corregida vía NDK r28 + `APP_SUPPORT_FLEXIBLE_PAGE_SIZES` (pendiente de verificar en CI: el NDK 28 no está instalado localmente) |
| libtermux.so | `termux/emulator` (ndkBuild) | Recompilable en este repo | Igual que la anterior |
| liblocal-socket.so | `termux/shared` (ndkBuild) | Recompilable en este repo | Igual que la anterior |
| libaapt2.so | Descarga de `AndroidIDEOfficial/platform-tools` | Dependencia externa | Bloqueada: requiere publicar un AAPT2 alineado en el repositorio externo (no se modifica desde este fork) |
| libandroid-tree-sitter.so y libtree-sitter-*.so | Artefactos Maven `com.itsaky.androidide.treesitter` | Actualizable mediante versión oficial | Bloqueadas: requieren una nueva publicación de Tree-sitter con alineación de 16 KB |

El verificador exige `>= 0x4000` para las bibliotecas propias y avisa (sin
fallar) de las externas conocidas. Cuando las externas se actualicen, deben
moverse a la lista `DEFAULT_REQUIRED`.

## Alineación ZIP

La aplicación usa `useLegacyPackaging = true` y `android:extractNativeLibs="true"`
en el manifiesto. Las entradas `lib/**/*.so` van comprimidas y se extraen durante
la instalación, por lo que la alineación ZIP no aplica a este artefacto: el
requisito real es la alineación ELF verificada arriba. Si el empaquetado cambia a
entradas sin comprimir, el script comprueba además que el offset de datos de la
entrada esté alineado a 16 KB y falla si no lo está.

## Pendiente

- Verificación física en un dispositivo/emulador con páginas de 16 KB.
- Confirmar en CI que las bibliotecas ndkBuild salen con `0x4000` usando NDK r28.
- Actualizar AAPT2 y Tree-sitter cuando sus repositorios publiquen artefactos
  alineados.
