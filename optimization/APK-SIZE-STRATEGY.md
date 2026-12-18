# Estrategia de tamaño del APK

## Medición actual

APK release arm64-v8a `v2.7.4-beta`: **83.042.086 bytes (79,2 MiB)**.

| Componente | Bytes | % del APK |
| --- | --- | --- |
| assets/data/common/android.jar | 27.768.026 | 33,4 % |
| lib/arm64-v8a/libtermux-bootstrap.so | 27.301.024 | 32,9 % |
| assets/data/common/tooling-api-all.jar | 18.896.622 | 22,8 % |
| classes.dex + classes2.dex | 16.903.444 | 20,4 % |
| lib/arm64-v8a/libaapt2.so | 4.588.600 | 5,5 % |
| lib/arm64-v8a/libtree-sitter-kotlin.so | 4.178.056 | 5,0 % |

Los porcentajes suman más del 100 % porque el APK está comprimido: los tamaños
son los descomprimidos y el ZIP reduce el total.

## Conclusión de la modularización

Los tres componentes que dominan son datos que la app necesita en tiempo de
ejecución:

- `android.jar`: lo usan el compilador Java y el LSP para compilar proyectos.
- `libtermux-bootstrap.so`: es el sistema de archivos del terminal.
- `tooling-api-all.jar`: es el puente con la Tooling API de Gradle.

Moverlos a descargas bajo demanda puede reducir la instalación inicial en
teóricamente ~65 MiB (android.jar + bootstrap + tooling), pero rompe el uso
offline hasta que se instalen y añade estados de error nuevos en el primer
arranque. No he medido esa cifra en un APK real, así que no se garantiza.

## Diseño propuesto (no implementado en el flujo estable)

Un sistema de "componentes" con un registro local:

```
files/components/
  index.json          # componentes instalados y versiones
  android-36.jar      # SHA-256 fijado
  bootstrap-arm64.zip
  tooling-api-all.jar
```

Reglas:

1. Cada componente tiene URL HTTPS, versión fija, SHA-256 y tamaño esperado
   publicados en el propio APK.
2. Descarga con reintentos, reanudación (`Range`), verificación de hash antes de
   mover el archivo a su ubicación final y comprobación de espacio libre.
3. La app arranca en modo degradado si falta un componente: muestra qué falta y
   ofrece instalarlo; el editor y el terminal deben seguir funcionando cuando
   sus componentes están presentes.
4. Se publica un "offline bundle" (ZIP o APK de datos) con todos los
   componentes para instalación sin Internet.
5. Nunca se ejecuta un binario descargado sin verificar su hash.

Riesgos: primer arranque más complejo, más soporte al usuario, estados parciales,
y dependencia de servidores. Requiere pruebas instrumentadas que este entorno no
puede ejecutar.

## Otras vías evaluadas

| Vía | Efecto | Decisión |
| --- | --- | --- |
| Splits por ABI | Ya implementado (`splits.abi`, APKs por ABI) | Mantener |
| R8 con ofuscación | Reduciría DEX, pero no se puede validar aquí | Pendiente (`R8-ANALYSIS.md`) |
| Recursos duplicados | El resource shrinker ya está activo en release | Mantener |
| AAPT2 por ABI | Ya se descarga solo la ABI pedida | Mantener |

## Próximo paso recomendado

Implementar el registro de componentes primero en una rama experimental con
pruebas, y no reemplazar el APK actual hasta validarlo en un dispositivo.
