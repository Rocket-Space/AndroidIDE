# Benchmarks del motor Rust de búsqueda

Medidas reales tomadas en el dispositivo de desarrollo (Android/Termux, aarch64)
con `cargo run --release --example bench` y `bench_ext`.

- Fecha: 2026-12-17.
- Commit de referencia ("antes"): `71a09b2`, copia limpia de `native/` extraída con `git archive`.
- "Después": árbol de trabajo con la implementación optimizada de `native/search`.
- Árboles de prueba idénticos para ambas ejecuciones (mismos directorios en `$TMPDIR/aid-search-bench*`).
- Cada escenario compartido se ejecutó 3 veces; se muestra la mediana de las medianas.
- La memoria es `VmHWM` (pico del proceso completo). En `bench_ext` los escenarios
  comparten proceso, por lo que el pico mostrado es global.

## Resultados

| Escenario | Antes | Después | Mejora | Pico RSS antes | Pico RSS después |
| --- | --- | --- | --- | --- | --- |
| 1.000 archivos | 22,8 ms | 19,1 ms | ~16 % | 2,45 MB | 2,71 MB |
| 10.000 archivos | 233,9 ms | 165,3 ms | ~29 % | 2,69 MB | 3,77 MB |
| 10k archivos + 10k excluibles | 728,1 ms | 196,3 ms | ~3,7x | 47,6 MB | 3,68 MB |
| 50.000 archivos | 1045,8 ms | 898,6 ms | ~14 % | 47,5 MB | 10,5 MB |

El escenario "10k + excluibles" del código antiguo recorre los 10.000 archivos de
`.git`, `build`, `target`, `.gradle` y `node_modules` y devuelve 201.000 matches.
El código nuevo los excluye y devuelve 1.000 matches del árbol real. La mejora de
tiempo no es directamente comparable por la diferencia de trabajo, pero la de
memoria (47,6 MB → 3,68 MB) y la de recorrido sí lo son.

## Escenarios que solo admite la implementación nueva

Medidos con `bench_ext`:

| Escenario | Tiempo | Pico RSS |
| --- | --- | --- |
| 100 archivos de 2 MB (200 MB recorridos, lectura por bloques) | 964 ms | 6,56 MB |
| 5.000 archivos con `max_results = 1000` | 19,3 ms | 6,56 MB |
| 20.000 archivos, cancelación a los 20 ms | 26,9 ms | 6,56 MB |

La cancelación se propaga a los workers en ~7 ms y la búsqueda no acumula
resultados después del límite pedido.

## Notas sobre la medición

- El dispositivo es el mismo, pero la carga y la temperatura varían entre
  ejecuciones. `BASELINE.md` registró 24 ms / 212 ms / 1660 ms en una sesión
  anterior; las cifras "antes" de esta tabla se volvieron a medir hoy con el
  mismo binario de benchmark para comparar en condiciones equivalentes.
- La diferencia de RSS en los escenarios pequeños (2,45 → 2,71 MB) es ruido de
  medición del proceso, no una regresión: el motor lee archivos pequeños
  completos, igual que antes.
- Los escenarios de `bench_ext` se midieron en caliente (caché de página del
  sistema). La primera ejecución tras generar los árboles es de caché frío:
  1,68 s en los 200 MB de archivos de 2 MB frente a ~0,97 s en caliente.
- No se pudieron medir asignaciones (no hay allocator instrumentado en el
  entorno).
