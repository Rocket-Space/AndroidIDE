# Fase 2A - Viabilidad IPC Termux → AndroidIDE

Fecha: 2026-12-18. Sin cambios en el Bridge de producción.

## Entorno observado

| Dato | Valor |
| --- | --- |
| Android | 15 (HONOR NLA-LX3) |
| app_process | `/system/bin/app_process` |
| UID Termux | 10278 |
| UID AndroidIDE | 10322/10323 (cambia al reinstalar) |
| SELinux de Termux | dominio de app no privilegiada (`untrusted_app`) |
| Root / Shizuku | no usados |

## Experimentos

Archivos experimentales fuera del repo:
`$TMPDIR/bridge-probe/{src,classes,dex}`.

Cliente Java compilado con `javac --release 17` contra
`android-sdk/platforms/android-34/android.jar` y convertido a DEX con
`build-tools/34.0.0/d8`.

### 1. Cliente DEX con app_process

```
$ app_process -Djava.class.path=dex/classes.dex /system/bin com.itsaky.bridge.Probe
Native registration unable to find class 'com/android/internal/os/RuntimeInit'; aborting...

$ env BOOTCLASSPATH=<core-oj:core-libart:framework> ANDROID_DATA=/data app_process ...
Native registration unable to find class 'com/android/icu/text/TimeZoneNamesNative'; aborting...

$ env BOOTCLASSPATH=<core-oj:core-libart:framework:core-icu4j> app_process ...
Native registration unable to find class 'com/android/internal/os/RuntimeInit'; aborting...
```

Con `LD_PRELOAD` eliminado o con `CLASSPATH` en lugar de `-Djava.class.path`
se obtiene el mismo resultado. La runtime de ART no llega a inicializar, así que
el `main` del cliente nunca se ejecuta: no hay `Context`, no hay
`ContentResolver` y no se imprime ningún JSON.

`/system/bin/am` en este dispositivo no usa `app_process` (delega en
`cmd activity`), por lo que no sirve como referencia de una invocación
funcional desde Termux.

### 2. Prueba del provider

No ejecutada: depende de que el cliente DEX funcione. No se creó el provider
experimental para no tocar AndroidIDE sin un cliente capaz de invocarlo.

## Resultado

La hipótesis "cliente DEX con app_process desde Termux" **no queda demostrada**
en este entorno; la evidencia es negativa (la runtime aborta antes de ejecutar
código propio). No se puede afirmar que sea imposible en todos los dispositivos:
depende de la versión de Android y del dominio SELinux.

## Alternativas comparadas (sin implementar)

| Alternativa | Tamaño | Complejidad | Seguridad | Invocación desde Termux |
| --- | --- | --- | --- | --- |
| DEX + app_process | ~10 KB | Media | Alta | Requiere runtime Android en Termux (no demostrado) |
| APK cliente auxiliar + provider | ~50-100 KB | Media-alta | Alta (UID + URI grant) | `am start` / intents; resultados por canal autorizado |
| Bound Service/AIDL | ~30 KB | Alta | Alta | Igual problema de cliente Android |
| Cliente en la terminal integrada de AndroidIDE | ~5 KB (Java/JDK) | Baja | Alta (mismo UID) | No cruza UID; lo maneja OpenCode por la UI del terminal |

## Recomendación

1. No invertir más en `app_process` sobre este dispositivo.
2. Si se necesita control desde Termux, la vía realista es un **APK cliente auxiliar mínimo** que hable con AndroidIDE por ContentProvider/Binder con autorización explícita; Termux lo invoca con `am start` y recoge resultados por un canal autorizado.
3. Para operaciones internas, usar un cliente Java en la terminal integrada (mismo UID), que es el camino con menos piezas nuevas.
4. Antes de implementar: verificar que Termux puede lanzar el APK auxiliar y recibir resultados sin Shizuku ni root.

## Limitaciones

- No se pudo verificar el acceso al provider por el fallo del cliente.
- La prueba no cubre revocación ni concesión de URI (no hay cliente).
- Cada iteración de build de AndroidIDE tarda ~20 min en CI.
