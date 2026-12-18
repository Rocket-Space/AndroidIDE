# Fase 2B-POC - Rocket Bridge Client

Estado: **diseño y alcance**. La ejecución completa (APK auxiliar + provider
experimental + pruebas de autorización/revocación) no se ha completado en esta
sesión.

## Arquitectura del experimento

```
OpenCode (Termux, UID 10278)
   │  am start / am broadcast con extras (JSON acotado, requestId)
   ▼
APK auxiliar (UID propio)
   │  ContentProvider.call() o Service bind
   ▼
AndroidIDE (UID 10323) - provider experimental aislado
   │  IdeBridgeDispatcher (Fase 1)
   ▼
Respuesta JSON → APK auxiliar → Termux
```

## Retorno de resultados a Termux

Android 15 restringe el almacenamiento compartido, así que un archivo en el
directorio externo de la app no es legible por Termux. Canales viables a medir:

1. El APK auxiliar escribe la respuesta en la colección pública de Descargas
   mediante MediaStore; Termux la lee con permiso de almacenamiento.
2. Intents con resultado (`PendingIntent`) y un receiver en Termux; Termux
   necesita un componente Android propio, que no tiene.
3. Socket entre apps: bloqueado por SELinux (Fase 2A).

La opción 1 es la única que no requiere otra app.

## Transportes a comparar

| Transporte | Viabilidad esperada | Latencia | Complejidad | Seguridad |
| --- | --- | --- | --- | --- |
| Intents explícitos (`am start`) | Alta | Media | Baja | Autorización por componente exportado + validación |
| ContentProvider `call()` | Alta (desde el APK auxiliar) | Baja | Media | `Binder.getCallingUid()` + grant/revoke |
| Bound Service (AIDL) | Alta | Baja | Alta | UID del caller + servicio no exportado a otros |
| Archivos compartidos | Solo vía MediaStore | Alta | Media | Sin credenciales de peer; no usar como autenticación |

## Seguridad

- Provider experimental no exportado al público: verifica
  `Binder.getCallingUid()` contra una allowlist vacía por defecto.
- Autorización explícita y revocable desde AndroidIDE.
- Mensajes JSON validados, máximo 1 MiB, timeout por petición.
- Sin TCP, sin root, sin Shizuku, sin shell arbitrario.

## Pendiente para ejecutar

- Crear el APK auxiliar mínimo y compilarlo.
- Crear el provider experimental en una copia aislada de AndroidIDE.
- Instalar ambos, conceder y revocar acceso.
- Medir latencia y documentar evidencias.

## Limitaciones de la sesión

El entorno local no puede compilar el APK de AndroidIDE (solo CI, ~20 min por
iteración) ni instalar paquetes rápidamente en el dispositivo. La ejecución
completa requiere varias iteraciones de compilación, instalación y prueba.
