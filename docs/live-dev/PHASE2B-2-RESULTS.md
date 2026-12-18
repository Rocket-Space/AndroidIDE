# Fase 2B-2 - Cliente Python real

Fecha: 2026-12-18. Rama `poc/phase2b-client-minimal`. Sin merge a `main`.

## Implementado

- `scripts/rocket_bridge_client.py` (Python 3, solo stdlib):
  - `status`, `call <method> --payload <json>`, `self-test`.
  - Opciones `--timeout`, `--poll-interval`, `--request-id`, `--json`, `--verbose`.
  - `request_id` y `nonce` UUID v4 únicos por operación.
  - Lock `flock` para serializar procesos.
  - Códigos de error diferenciados (10-20).
- APK auxiliar ampliado de forma compatible: acepta `nonce` opcional, lo refleja
  en la respuesta y en el nombre del archivo
  (`bridge-response-<request_id>-<nonce>.json`), eliminando la deduplicación de
  MediaStore.

## Evidencias en el HONOR X5c Plus

| Prueba | Resultado |
| --- | --- |
| `status` válido | Pasa (request_id y nonce coinciden) |
| `call echo --payload '{"a":1}'` | Pasa; payload devuelto |
| Método desconocido | Pasa (se devuelve eco; el APK no tiene registro de métodos) |
| Timeout artificial (0.02 s) | Pasa; `RESPONSE_NOT_FOUND` (exit 13) |
| Respuesta corrupta (fixture) | Pasa; `INVALID_JSON` (exit 14) |
| `request_id` incorrecto (fixture) | Pasa; `REQUEST_ID_MISMATCH` (exit 15) |
| Nonce incorrecto (fixture) | Pasa; `NONCE_MISMATCH` (exit 16) |
| Dos llamadas consecutivas | Pasan |
| Dos procesos concurrentes | Pasan; ambos exit 0 y respuestas correlacionadas |
| APK detenido (arranque en frío) | Pasa (~2,8 s) |
| Recuperación tras respuesta válida | Pasa |

No probados: APK no instalado (requeriría desinstalar) y permiso de
almacenamiento denegado (afecta al entorno del usuario).

## Benchmark (20 solicitudes secuenciales)

```
n=20 p50=2636 ms p95=2721 ms min=2438 ms max=2721 ms
```

- 20/20 completadas sin fallos.
- Arranque en frío: ~2804 ms; en caliente: ~2,3-2,7 s.
- APK auxiliar: 12.691 bytes.
- El tiempo está dominado por `am start -W` y la escritura en MediaStore, no por
  el procesamiento de la solicitud.

## Seguridad y limitaciones

- La Activity es exportada y cualquier app puede enviarle Intents: el nonce
  correlaciona, no autentica.
- La autorización real debe hacerla AndroidIDE con UID del llamante y
  concesión/revocación.
- MediaStore deduplica nombres solo si se repiten; ahora son únicos por nonce.
- `am start -W` devuelve 0 aunque el procesamiento interno falle; el cliente no
  confía en el código de salida y valida la respuesta.

## Siguiente paso recomendado

Conectar el APK auxiliar con un ContentProvider experimental de AndroidIDE que
valide `Binder.getCallingUid()` y una autorización revocable.
