# Notas de trabajo para agentes

- GitHub enlazado: remoto `origin` = https://github.com/Rocket-Space/AndroidIDE; `gh` autenticado como `Rocket-Space`.
- Dispositivo: HONOR X5c Plus, Android 15 (API 35), ARM64, sin root.
- Shizuku disponible: `~/rish/rish` ejecuta comandos con UID shell (instalar APKs, `dumpsys`, `dropbox`, capturas).
- Estilo de código: sin comentarios; código limpio.
- Lenguajes: Rust para el motor nativo (`native/`), Kotlin para la integración Android.
- Validación: el APK completo solo se compila en GitHub Actions (~15-20 min). Los pushes de solo `.md` no disparan CI; los de código sí.
- Push autenticado: `git -c credential.helper='!gh auth git-credential' push origin <rama>`.
- Trabajar directamente en `main`; sin ramas secundarias. Si una validación falla, se corrige o se quita el cambio.
- Temporales: `/tmp` no es escribible; usar `$TMPDIR`.
- APKs: descargar artefactos de CI con `gh run download <run> -n <artefacto>`.
- Tests: `cargo test --workspace` en `native/`; harness Robolectric/Roborazzi en `core/app`.
- Idioma de comunicación: español.
- No mezclar paquetes del repositorio de Termux con el prefijo de AndroidIDE.
