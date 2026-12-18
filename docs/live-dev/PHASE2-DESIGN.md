# Fase 2 - Acceso seguro entre UIDs

Estado: diseño. No se ha modificado código de Fase 2.

## Integración existente (Fase 1)

- `IdeBridgeServer` escucha en el socket abstracto `rocket.androidide.bridge.v1`.
- Valida `LocalSocket.getPeerCredentials().uid == Process.myUid()` (API 28+).
- En el dispositivo, Termux (`10278`) recibe `EACCES` al conectar; AndroidIDE
  (`10322/10323`) es el único autorizado.
- El socket privado se conserva para la terminal integrada de AndroidIDE.

## Problema

OpenCode corre en Termux, con otro UID y otro dominio SELinux. No puede usar el
socket privado, y no debe abrirse a otros UID.

## Opciones IPC evaluadas

| Mecanismo | Autorización | Cliente desde Termux | Valoración |
| --- | --- | --- | --- |
| ContentProvider + URI grant | `Binder.getCallingUid()` + concesión explícita revocable | Requiere ejecutar código Android (`app_process` + DEX) | **Preferida** |
| Bound Service (AIDL) | UID del caller + permiso/concesión | Igual problema de cliente | Viable pero más complejo |
| Intent explícito | UID del caller + token | `am start` sí funciona desde Termux | Unidireccional; difícil devolver resultados |
| Socket entre apps | Credenciales del peer | Ya es posible técnicamente | Bloqueado por SELinux (EACCES demostrado) |
| Archivo/socket en /sdcard | Ninguna | Cualquiera | Rechazado: sin credenciales de peer, FUSE no soporta sockets |

## Diseño recomendado

### Puerta de enlace: ContentProvider

`content://com.itsaky.androidide.bridge/rpc`

- `android:exported="true"`, `android:grantUriPermissions="true"`.
- Sin `android:permission` estático: Termux no comparte firma con AndroidIDE.
- Autorización en código, por este orden:
  1. `Binder.getCallingUid()` debe estar en la allowlist persistida (vacía por
     defecto).
  2. Debe existir una concesión URI explícita para ese UID.
  3. Método en allowlist y parámetros validados por `IdeBridgeDispatcher`.
- Concesión y revocación desde una pantalla de AndroidIDE
  (`grantUriPermission` / `revokeUriPermission` + alta/baja del UID).
- `call(method, arg, extras)` con JSON en `Bundle`; respuesta `Bundle`.
- Límites: 1 MiB, timeout por petición, ejecución fuera del hilo del Binder,
  registro de operaciones en un buffer consultable.
- Sin shell, sin acceso arbitrario a archivos, sin TCP/HTTP.

### Cliente desde Termux

Termux ejecuta binarios Linux nativos; no tiene las APIs Android. Para usar
`ContentResolver` hace falta código ejecutándose en una runtime Android dentro
de Termux:

- Opción A: cliente DEX ejecutado con `app_process` (mismo patrón que usa rish
  de Shizuku). Se compila con `d8` como parte del repo y el CLI lo invoca.
- Opción B (interna): desde la terminal integrada de AndroidIDE, Python habla
  por el socket privado del mismo UID.

La Opción A debe verificarse empíricamente antes de implementar nada:
`app_process` desde Termux con un DEX mínimo. Es el bloqueante principal.

## Archivos previstos

- `core/app/.../bridge/IdeBridgeProvider.kt`
- `core/app/src/main/AndroidManifest.xml` (provider)
- pantalla de concesión de acceso (Settings)
- `scripts/ide-bridge-client/` (fuente Java/Kotlin + tarea d8)
- `scripts/ide-bridge.py` (modo interno por socket)
- tests Robolectric del provider y del dispatcher

## Riesgos y mitigaciones

| Riesgo | Mitigación |
| --- | --- |
| Otro UID invoca el provider | Allowlist de UID + concesión URI obligatoria |
| Concesión persistente olvidada | Revocación explícita y visible |
| Cliente Termux incapaz de usar Binder | Verificar `app_process` + DEX antes de diseñar más |
| Timeout o clientes maliciosos | Límites, timeout, hilos acotados |
| Confundir el socket interno con la puerta externa | Canales separados y documentados |

## Criterios para empezar a implementar

1. `app_process` + DEX funciona desde Termux en este dispositivo.
2. El grant URI se puede conceder y revocar desde AndroidIDE.
3. Un UID no autorizado recibe error, no datos.
