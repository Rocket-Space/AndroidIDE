# Fase 2C - Etapa 0: auditoría

Fecha: 2026-12-18. Rama: `poc/phase2c-provider` (sin merge a main).

## Estado del repositorio

- `main` en `771d15b` (documentación de Fase 2A).
- `poc/phase2b-client-minimal` en `20b1631` con el APK auxiliar y el cliente Python.
- `poc/phase2c-provider` contiene solo el diseño (`PHASE2C-DESIGN.md`).
- Bridge de producción de Fase 1 (`864e924`) intacto en main.

## Archivos inspeccionados

| Archivo | Estado real |
| --- | --- |
| `IdeBridgeProtocol.kt` | JSON-RPC por líneas, límite 1 MiB, errores -32700..-32603 |
| `IdeBridgeDispatcher.kt` | Allowlist: `ide.status`, `ide.project.info`, `ide.runtime.status`, `ide.logs.read`, `ide.logs.clear`; valida `limit` 1..200 |
| `IdeBridgeServer.kt` | `LocalServerSocket`, UID del peer, máximo 4 clientes, lectura acotada |
| `IDEApplication.kt` | Arranca el servidor en `onCreate` y lo cierra en `onTerminate` |
| Manifest de core/app | 2 providers existentes (DocumentsProvider y FileProvider); no hay provider del bridge |
| `poc/bridge-client` + `scripts/rocket_bridge_client.py` | Solo existen en la rama 2B; el APK con nonce está instalado en el dispositivo |

## Comprobación del cliente 2B-2

Ejecutado desde `poc/phase2b-client-minimal`:

```
$ python scripts/rocket_bridge_client.py --json status
{"protocol_version":"1.0","request_id":"6b162abd-...","nonce":"7d477041-...",
 "status":"success","result":{"message":"Rocket Bridge Client recibio la solicitud",
 "method":"status","payload_echo":null},"error":null}
```

Funciona (~2,9 s).

## Método de registro del Provider

`ContentProvider` se declara en `core/app/src/main/AndroidManifest.xml`:

```xml
<provider
  android:name=".bridge.poc.BridgePocProvider"
  android:authorities="com.itsaky.androidide.bridge.poc"
  android:exported="true"
  android:grantUriPermissions="true" />
```

No requiere registro en el ciclo de vida: el sistema instancia los providers
antes de `Application.onCreate()`.

## Inconsistencias detectadas

1. Los informes 2B-1, 2B-2 y el diseño 2C viven en ramas, no en main; hay que
   leerlos desde su rama.
2. Los providers se crean **antes** de `IDEApplication.onCreate`. Cualquier
   método que dependa de `IDEApplication.instance` (p. ej. `GeneralPreferences`
   vía `BaseApplication`) puede fallar si llega una llamada durante el arranque.
   El provider debe devolver "not ready" hasta que el dispatcher esté
   inicializado, o resolver sus dependencias sin el singleton.
3. `ContentProvider.call()` no aplica permisos de lectura/escritura: la
   autorización debe hacerse por método dentro del provider.
4. La Activity del APK auxiliar está exportada sin autorización; el nonce
   correlaciona, no autentica.

## Conclusión

No hay contradicciones de fondo con el diseño. Las dos decisiones a tomar en la
Etapa 1 son: inicialización segura del dispatcher respecto a
`IDEApplication.onCreate` y autorización por método dentro de `call()`.
