# Análisis de R8 / ProGuard

Archivo analizado: `core/app/proguard-rules.pro`.
Estado: **sin cambios en este ciclo**. No hay un build release ejecutable en el
entorno local (ver limitaciones), y el propio plan exige no eliminar reglas sin
comprobar que no son necesarias. Eliminar reglas a ciegas rompería reflexión,
JNI, serialización o la Tooling API sin que ninguna prueba lo detecte aquí.

## Reglas actuales y justificación

| Regla | Motivo | Riesgo si se elimina |
| --- | --- | --- |
| `-dontobfuscate` | Facilita depuración de trazas y evita romper nombres cargados por reflexión. Es la regla con mayor coste en tamaño. | Alto: clases cargadas por nombre, JNI y plugins pueden romperse. |
| `-dontwarn **` + `-ignorewarnings` | Oculta dependencias opcionales ausentes (JGit, Logback, javac, Eclipse). | No afecta al runtime; solo evita errores de build. Se puede sustituir por `-dontwarn` específicos cuando se conozca la lista real de warnings. |
| `-keep class javax.**`, `jdkx.**`, `openjdk.**` | Java compiler embebido (javac de AndroidIDE). | Alto: el compilador se carga por reflexión/servicios. |
| `-keep class com.android.**` | Modelos del builder de Android (AGP). | Alto: se instancian por reflexión desde la Tooling API. |
| `-keep class com.itsaky.androidide.tooling.**`, `builder.model.**` | Comunicación Tooling API ↔ Gradle. | Alto. |
| `-keep class org.eclipse.**` | JDT, JGit, LemMinX. | Alto. |
| `-keep class jaxp.**`, `org.w3c.**`, `org.xml.**` | Parser XML/JAXP. | Alto. |
| `-keep @AutoService` | Servicios cargados por `ServiceLoader`. | Alto. |
| EventBus (`@Subscribe`) | Índices generados por kapt + reflexión. | Alto. |
| Keeps reflectivos puntuales (`StringSearch`, `IEditor`, `IViewAdapter`, `IDrawableParser`, `DialogUtils`, `EditorAutoCompletion`) | Acceso por nombre desde código Java/inflater. | Alto. |
| `-keepclasseswithmembers class ** { native <methods>; }` | JNI (Tree-sitter, búsqueda nativa). | Alto. |
| Tree-sitter, Retrofit, OkHttp, Gson, estadísticas, `IDETheme`, `Contributor` | Librerías con reflexión/serialización. | Alto. |
| `-dontwarn sun.reflect.*`, `jakarta.servlet`, `java.lang.ProcessHandle`, `org.ietf.jgss.**` | Clases opcionales ausentes en Android. | Bajo (solo warnings). |

## Qué haría falta para reducir tamaño con R8

1. Compilar release en CI (donde sí hay SDK/NDK) con `-printconfiguration` y
   `-printusage`, y guardar `usage.txt`, `mapping.txt` y `configuration.txt`.
2. Ejecutar R8 Configuration Analyzer sobre esos ficheros para localizar keeps
   que no se usan.
3. Probar la eliminación de una regla por vez con:
   - instalación y arranque,
   - apertura de proyecto y compilación con Gradle,
   - terminal,
   - búsqueda en proyecto,
   - LSP Java/XML,
   - editor con autocompletado.
4. Solo entonces eliminar reglas (por ejemplo `-dontobfuscate`) y comparar DEX y
   APK.

Sin ese ciclo de validación, este informe deja constancia del análisis y de las
reglas candidatas, pero no modifica ninguna.
