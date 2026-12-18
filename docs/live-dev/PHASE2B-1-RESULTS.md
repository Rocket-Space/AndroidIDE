# Fase 2B-1 - APK auxiliar mínimo

Fecha: 2026-12-18. Rama: `poc/phase2b-client-minimal`. Sin cambios en `main` ni en
el Bridge de producción.

## Arquitectura realmente implementada

```
Termux (UID 10278)
  am start -n org.rocket.bridgeclient/.BridgeActivity --es request_id ...
        │
        ▼
APK auxiliar "Rocket Bridge Client" (UID propio, sin permisos)
  BridgeActivity valida extras y escribe la respuesta JSON en
  MediaStore.Downloads con IS_PENDING
        │
        ▼
Termux lee /storage/emulated/0/Download/bridge-response-<request_id>.json
```

No interviene AndroidIDE en esta fase.

## Entorno verificado en el HONOR X5c Plus

| Dato | Valor |
| --- | --- |
| Android | 15 (API 35) |
| Arquitectura | aarch64 |
| `am`, `pm` | disponibles en Termux |
| `dumpsys`, `content`, `app_process`, `d8`, `zipalign` | no disponibles en el PATH de Termux |
| `aapt2`, `apksigner`, `java`, `javac` | disponibles |
| SDK local | platform android-34, build-tools 34.0.0 |
| Gradle | 9.9.4 (wrapper de AndroidIDE) |
| Almacenamiento | Termux puede leer y escribir en `~/storage/shared/Download` |

## Documentación

Referencias del enunciado: Intents y filtros, almacenamiento en MediaStore,
SAF y `MediaStore.Downloads`. No se descargaron en esta sesión; el
comportamiento se verificó empíricamente en el dispositivo.

## Compilación

`aapt2 link` + `javac --release 17` + `d8` + empaquetado del `classes.dex` +
`apksigner` con un keystore de depuración. No se usó Gradle.

| Métrica | Valor |
| --- | --- |
| Tamaño del APK firmado | 12.691 bytes |
| Tiempo de compilación | ~1 minuto |

## Comandos clave

```
aapt2 link -o base.apk -I android.jar --manifest AndroidManifest.xml
javac --release 17 -cp android.jar -d classes BridgeActivity.java
d8 --lib android.jar --output dex classes/org/rocket/bridgeclient/BridgeActivity.class
apksigner sign --ks debug.keystore --out signed.apk unsigned.apk
am start -W -n org.rocket.bridgeclient/.BridgeActivity \
  --es request_id req-1 --es protocol_version 1.0 --es method echo \
  --es payload '{"hello":"world"}'
```

## Evidencias de ida y vuelta

Solicitud válida:

```
{"protocol_version":"1.0","request_id":"req-1","status":"success",
 "result":{"message":"Rocket Bridge Client recibio la solicitud",
           "method":"echo","payload_echo":"{\"hello\":\"world\"}"},
 "error":null}
```

| Prueba | Resultado |
| --- | --- |
| Solicitud válida | Pasa; `request_id` idéntico |
| Sin `request_id` | Pasa; `INVALID_REQUEST`, `request_id: null` |
| Payload de 70 KiB | Pasa; `INVALID_REQUEST`, "payload too large" |
| APK detenido (`force-stop`) | Pasa |
| Dos solicitudes consecutivas | Pasa; respuestas correlacionadas |
| Solicitud repetida con el mismo id | **Limitación**: MediaStore crea `... (1).json`; el cliente que lea el nombre exacto puede obtener una respuesta antigua |
| Respuesta inexistente / corrupta | No probado (no hay cliente con polling todavía) |
| Timeout | No probado |
| Permiso de almacenamiento denegado | No probado (revocar el permiso de Termux afectaría al entorno del usuario) |

## Limitaciones de Android 15

- MediaStore deduplica por `DISPLAY_NAME`: ids repetidos generan sufijos
  ` (1)`, ` (2)`. La siguiente iteración debe usar nombres únicos (nonce) o leer
  el archivo más reciente por prefijo.
- La instalación del APK se hizo con el shell de Shizuku
  (`cmd package install`); la comunicación probada no usó Shizuku. En uso real
  se instala con el instalador de paquetes.
- Termux tiene acceso amplio a almacenamiento en este dispositivo; un usuario
  sin ese acceso necesitaría SAF.

## Conclusión

El transporte Termux → APK → Termux funciona de forma repetible sin root ni
Shizuku en la comunicación, con validación de campos y límite de tamaño. Antes
de conectar AndroidIDE hay que resolver la deduplicación de respuestas y añadir
un cliente que valide `request_id` con timeout.
