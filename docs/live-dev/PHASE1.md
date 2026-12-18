# Fase 1 - IDE Bridge

## Archivos

- `core/app/src/main/java/com/itsaky/androidide/bridge/IdeBridgeProtocol.kt`
- `core/app/src/main/java/com/itsaky/androidide/bridge/IdeBridgeDispatcher.kt`
- `core/app/src/main/java/com/itsaky/androidide/bridge/IdeBridgeServer.kt`
- `core/app/src/main/java/com/itsaky/androidide/app/IDEApplication.kt` (arranque y cierre)
- `core/app/src/test/java/com/itsaky/androidide/bridge/IdeBridgeProtocolTest.kt`
- `core/app/src/test/java/com/itsaky/androidide/bridge/IdeBridgeDispatcherTest.kt`
- `scripts/ide-bridge.py`

## Arquitectura

`LocalServerSocket` sobre el socket abstracto `rocket.androidide.bridge.v1`,
JSON-RPC 2.0 por líneas UTF-8, máximo 1 MiB por mensaje, 4 clientes como máximo,
lectura acotada, hilos fuera del hilo principal y `close()` que libera socket,
clientes y ejecutores. El servidor arranca en `IDEApplication.onCreate()` y se
cierra en `onTerminate()`.

## UID y autenticación

| Proceso | UID verificado |
| --- | --- |
| AndroidIDE | 10322/10323 (cambia al reinstalar) |
| Termux | 10278 |

El servidor obtiene el UID del peer con `LocalSocket.getPeerCredentials()`
(API 28+) y lo compara con `Process.myUid()`. En API < 28 rechaza. Nunca se
confía en datos enviados por el cliente.

## Métodos

`ide.status`, `ide.project.info`, `ide.logs.read`, `ide.logs.clear`,
`ide.runtime.status`. Datos reales de AndroidIDE (paquete, versión, PID/UID,
proyecto abierto, ABI, SDK, logs del propio proceso).

## Tests

CI `50338684819` sobre el commit `864e924`: **success**. Compilan el bridge y
pasan los tests unitarios (protocolo, dispatcher, límites, UID autorizado y
rechazado) junto con el resto de la suite.

## Prueba en dispositivo

- APK release instalado y app en ejecución.
- `/proc/net/unix` muestra `@rocket.androidide.bridge.v1` mientras AndroidIDE corre.
- Cliente desde Termux (UID ajeno): `Cannot connect to AndroidIDE bridge:
  [Errno 13] Permission denied`. Rechazado por el sistema (SELinux/UID).

## Pendiente

- Prueba desde la terminal integrada con un cliente ejecutable como el UID de
  AndroidIDE. `scripts/ide-bridge.py` necesita Python, que puede no estar en el
  rootfs de AndroidIDE: si no está, hay que instalarlo (repo Termux) o añadir un
  cliente alternativo.
- Pruebas de desconexión/reconexión sobre el socket real.
