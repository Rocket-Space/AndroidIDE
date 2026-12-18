# Fase 2C-POC - Provider experimental y autorización

Estado: diseño. Sin implementación ejecutada todavía.

## Arquitectura

OpenCode (Termux) -> rocket_bridge_client.py -> APK auxiliar
(org.rocket.bridgeclient) -> ContentProvider experimental de AndroidIDE
(authority com.itsaky.androidide.bridge.poc) -> IdeBridgeDispatcher -> respuesta
-> APK auxiliar -> Termux.

## Identidad y autorización

- Identidad del llamante: `Binder.getCallingUidOrThrow()` capturado dentro de
  `ContentProvider.call()`, resuelto a paquete con `PackageManager`, y firma
  SHA-256 obtenida con `PackageManager.getPackageInfo(..., GET_SIGNING_CERTIFICATES)`.
- El proveedor nunca confía en el nombre de paquete ni en el UID enviados por el
  cliente.
- Autorización vacía por defecto. El APK solicita acceso; AndroidIDE registra la
  solicitud pendiente (paquete, UID observado, huella de firma); el usuario
  aprueba o rechaza desde una pantalla experimental; la decisión se persiste y
  se puede revocar.
- La identidad se revalida en cada llamada sensible: UID actual + paquete +
  firma deben coincidir con la autorización guardada.

## Métodos iniciales

`poc.status`, `poc.identity`, `poc.request_access`, `poc.execute_test`,
`poc.revoke_access`. Tras demostrar autorización: `ide.status`,
`ide.project.info`, `ide.runtime.status` reutilizando el dispatcher.

## Pruebas A-G

A. Sin autorización se rechaza.
B. Solicitud de acceso queda pendiente.
C. Tras aprobación, la operación se acepta.
D. Tras revocación, se rechaza.
E. Otro cliente no autorizado se rechaza.
F. Misma package con firma distinta no hereda autorización.
G. La autorización y la revocación persisten tras reiniciar.

## Pendiente

- Implementar el provider, la pantalla de concesión y el cliente dentro del
  APK auxiliar.
- Compilar AndroidIDE en CI (no hay build local), instalar y ejecutar las pruebas.
- Documentar resultados en PHASE2C-POC-RESULTS.md.
