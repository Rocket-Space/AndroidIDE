# Compatibilidad con versiones de Android

Estado actual (verificado en el código):

- `compileSdk = 36`
- `minSdk = 26`
- `targetSdk = 28` (`composite-builds/build-logic/common/.../BuildConfig.kt`)

`targetSdk` no se ha cambiado: este documento analiza el impacto de subirlo.

## Por qué targetSdk 28 no es gratis

Aunque la app se instala hoy, Android aplica a partir de Android 10+ el modelo
de almacenamiento por ámbitos (scoped storage) según `targetSdk`, y a partir de
Android 12/13/14 exige permisos en tiempo de ejecución y tipos de servicio en
primer plano. Mantener 28 evita esos requisitos, pero también impide recibir
algunas correcciones y puede dejar de ser instalable si Google sube el mínimo
(Android 14 ya exige targetSdk >= 23).

## Impacto por área

### Almacenamiento y acceso a archivos

La app declara `READ/WRITE_EXTERNAL_STORAGE`, `MANAGE_EXTERNAL_STORAGE` y usa
`requestLegacyExternalStorage="true"` + `preserveLegacyExternalStorage="true"`.

Con targetSdk 30+:

- `requestLegacyExternalStorage` se ignora. El acceso amplio a archivos exige
  `MANAGE_EXTERNAL_STORAGE` ("Acceso a todos los archivos"), que debe pedirse en
  tiempo de ejecución (`Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`).
- Sin ese permiso, AndroidIDE no puede abrir proyectos, escribir builds ni
  operar el terminal sobre rutas arbitrarias de `/sdcard`.
- SAF (`ACTION_OPEN_DOCUMENT_TREE`) permitiría abrir un proyecto, pero el
  terminal, Gradle y las herramientas nativas necesitan rutas POSIX reales, no
  URIs de `DocumentFile`, por lo que SAF solo no sustituye el modelo actual.

Funciones afectadas: apertura de proyectos, instalación de herramientas,
terminal, compilación, búsqueda en proyecto.

### Notificaciones (Android 13+, targetSdk 33+)

`POST_NOTIFICATIONS` está declarado en el manifiesto pero no hay flujo de
solicitud en tiempo de ejecución. Con targetSdk 33+ las notificaciones de
compilación e instalación no se mostrarán hasta que el usuario conceda el
permiso.

### Servicios en primer plano (Android 14+, targetSdk 34+)

`GradleBuildService` no declara `android:foregroundServiceType` ni los permisos
`FOREGROUND_SERVICE_*`. Con targetSdk 34+ el servicio lanzaría una excepción al
pasar a primer plano. Habría que declarar un tipo (p. ej. `dataSync` o
`specialUse`) y justificarlo.

### Otras comprobaciones con targetSdk 31-36

| Requisito | Estado actual |
| --- | --- |
| `android:exported` explícito en componentes con intent-filter | Ya presente |
| Mutabilidad de PendingIntent (`FLAG_IMMUTABLE`/`FLAG_MUTABLE`) | Hay que auditar todos los usos |
| `enableOnBackInvokedCallback` | Ya activado |
| Edge-to-edge obligatorio (targetSdk 35) | Habría que revisar insets y layouts |
| Restricciones de APIs no SDK (más estrictas por versión) | Se usa `HiddenApiBypass` + `bypassHiddenAPIReflectionRestrictions`; es un riesgo creciente |
| Páginas de 16 KB (Android 15+) | Cubierto en `16KB-COMPATIBILITY.md` |

## Recomendación

1. No cambiar `targetSdk` en este ciclo. El modelo de trabajo (terminal con
   rutas reales + Gradle + herramientas nativas) depende de
   `MANAGE_EXTERNAL_STORAGE`; migrar requiere diseñar y probar el flujo de
   concesión del permiso en cada versión soportada.
2. Cuando se aborde, hacerlo por etapas: 28 → 33 (notificaciones) → 34
   (servicios en primer plano) → 35/36 (edge-to-edge y almacenamiento).
3. Cada etapa necesita prueba en dispositivo/emulador (API 26, 32, 36), algo que
   este entorno no puede hacer.
