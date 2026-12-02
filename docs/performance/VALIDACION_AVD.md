# Validación de instrumentación en AVD

## Alcance de esta muestra

Se ejecutó `app-debug.apk` en el AVD `Medium_Phone_API_35`. Se observó una apertura de la pantalla de inicio de sesión, una entrada al modo demostración y cinco ciclos de apertura/regreso para **Lista de registros** y **Registrar y escanear**. En modo demostración esas pantallas no realizan las consultas autenticadas de Firebase. Por ello, estas cifras validan el funcionamiento de las marcas y la correlación de paneles; no representan el rendimiento de datos reales ni de una cuenta autenticada.

Las cinco repeticiones por panel son aperturas cálidas dentro de un mismo proceso/emulador. Se calculó promedio, mediana, mínimo, máximo y P90 de rango más cercano; con cinco muestras, P90 equivale al máximo. Todos los tiempos están en milisegundos y corresponden a `panel_first_frame` (toque recibido por Compose hasta el callback de FrameMetrics).

| Panel, modo demostración | n | Mín. | Máx. | Promedio | Mediana | P90 |
|---|---:|---:|---:|---:|---:|---:|
| Lista de registros | 5 | 48,37 | 59,37 | 53,51 | 50,52 | 59,37 |
| Registrar y escanear | 5 | 60,64 | 90,85 | 77,75 | 78,30 | 90,85 |
| Regreso al panel principal desde registros | 5 | 53,01 | 69,32 | 62,31 | 62,65 | 69,32 |

Tiempo hasta la primera composición en las mismas muestras:

| Panel | n | Mín. | Máx. | Promedio | Mediana | P90 |
|---|---:|---:|---:|---:|---:|---:|
| Lista de registros | 5 | 11,17 | 21,16 | 16,76 | 17,56 | 21,16 |
| Registrar y escanear | 5 | 23,59 | 41,65 | 33,73 | 34,70 | 41,65 |

La primera apertura de inicio de sesión tras arrancar el AVD registró 617,44 ms hasta composición y 2.047,94 ms hasta el callback de `FrameMetrics`. El frame registrado duró 2.000,77 ms. Es una sola observación durante el primer arranque/provisionamiento del emulador y queda fuera de las estadísticas cálidas; no debe compararse con aperturas normales ni tratarse como una medición de inicio de sesión Firebase.

## Incidencia corregida durante la prueba

La primera ejecución del AVD reveló que Android lanza `IllegalStateException` si se llama `removeOnDrawListener` desde `onDraw`. Se cambió la limpieza para retirarlo encolando la operación tras el dibujo. Luego se reinstaló y lanzó el APK: se observó `panel_first_composition` seguido de `panel_first_frame` para login, inicio, registros y registro/escaneo, sin nuevas excepciones `AndroidRuntime` en la captura final.

## Límites

- El AVD no estaba autenticado; no se midieron inicio de sesión exitoso, autorización, roles, consultas de Firestore ni listeners con datos del proyecto.
- El modo demostración no habilita todos los paneles restringidos por rol; productos, usuarios y reportes requieren una sesión adecuada para una validación completa.
- El primer arranque tuvo frames muy lentos y varias ventanas de fondo del emulador superaron el plazo. No se usan esos frames para concluir sobre jank en un teléfono real.
- No se comparó red rápida y lenta, ni caché fría de Firestore. La tabla sirve como comprobación de instrumentación y como una referencia cálida de UI en este AVD, no como baseline de producción.
