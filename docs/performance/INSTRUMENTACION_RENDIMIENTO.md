# Instrumentación de rendimiento de CLISA

## Alcance

Las mediciones se activan únicamente con `BuildConfig.DEBUG`; las compilaciones no debug no escriben trazas. El tag de Logcat es `ClisaPerf`. Las trazas contienen nombres fijos de módulo/operación, marcas monotónicas, duración, resultado y métricas de frames. No incluyen correos, nombres, UID, tokens, contenido de documentos ni mensajes de excepción. No se añaden escrituras de métricas ni consultas a Firebase.

La marca `panel_first_composition` es el tiempo hasta la primera composición de Compose. `panel_first_frame` se reporta después de observar el dibujo de la vista y recibir `Window.OnFrameMetricsAvailableListener`; por tanto, distingue composición de un frame que Android ya midió. `panel_frame_summary` agrega frames observados mientras el panel estuvo visible y cuenta los que excedieron el plazo del frame del dispositivo.

## Capturar las trazas

1. Instala o ejecuta una compilación `debug` en un teléfono o emulador.
2. Conecta ADB y limpia el buffer antes de cada tanda:

   ```powershell
   adb logcat -c
   ```

3. Empieza la captura en otra ventana de PowerShell. El archivo se guarda en el directorio actual:

   ```powershell
   adb logcat -v time -s ClisaPerf:I | Tee-Object -FilePath .\rendimiento-clisa.log
   ```

4. Ejecuta los escenarios. Detén la captura con `Ctrl+C` al terminar.

Una compilación release no emite estas trazas. Los datos visibles se pueden inspeccionar con:

```powershell
Select-String -Path .\rendimiento-clisa.log -Pattern 'ClisaPerf|event='
```

El tag suele mostrarse en la columna de Logcat, así que basta con filtrar por `ClisaPerf` en Android Studio. No uses logs de otras etiquetas para calcular estos intervalos.

## Eventos principales

- `navigation_tap`: inicio del intento de navegación, con ID de correlación.
- `authorize_started`, `navigation_authorized`, `navigation_selected`, `authorization_failed`: etapas de navegación/autorización.
- `operation_start` y `operation_complete`: inicio, duración y resultado de las operaciones medidas. Los fallos solo registran `success=false`.
- `panel_first_composition`: milisegundos desde el toque hasta la primera composición del panel.
- `panel_first_frame`: milisegundos desde el toque hasta el frame de Android, junto con composición→frame y duración del frame.
- `panel_frame_summary`: cantidad de frames observados, cantidad que excedió el plazo y peor duración durante la visita.
- `first_content_ready`: instante en que el módulo asignó su primer contenido útil (página inicial, referencias de registro o contador del panel principal).
- `listener_attached` / `listener_removed`: tipo de listener y cantidades activas de ese tipo y globales. Los contadores solo existen en memoria del proceso y nunca modifican Firestore.

Los ID permiten emparejar eventos de una navegación. Las operaciones de una misma apertura usan el ID activo; los flujos de inicio usan IDs `login`, `google_login`, `session_restore` o `account_registration` como nombre de módulo y un ID correlacionado.

Operaciones instrumentadas incluyen: inicio de sesión Firebase, actualización forzada del token, transacción del perfil, autorización, acceso y página/conteos de usuarios, categorías/conteos/productos/códigos/novedades, conteo/opciones/páginas y transformaciones de registros, listeners del perfil propio, página observada y panel principal, carga de tiendas/receptores/búsqueda de código, y consulta, mapeo, filtrado y agregados de reportes. Los eventos `initial_panel_load` de usuarios/reportes y las cargas iniciales de categorías, productos y referencias separan el primer contenido de la finalización de datos secundarios.

## Procedimiento de medición

Usa una misma versión `debug`, dispositivo, cuenta de prueba y dataset. Mantén la pantalla activa y anota el escenario de red por separado; los logs no contienen datos personales ni guardan automáticamente etiquetas de escenario.

1. **Arranque frío del proceso:** fuerza la detención desde Configuración o con `adb shell am force-stop com.example.app_clisa`; inicia la app y mide inicio de sesión/panel principal. Esto enfría el proceso, pero conserva los datos locales de Firebase.
2. **Caché Firestore fría (opcional):** si se necesita separar este caso, usa una instalación de prueba y limpia los datos de la app desde Configuración o reinstálala. Esto cierra la sesión y puede borrar estado local; asegúrate de tener una cuenta de prueba antes de hacerlo.
3. **Primera apertura del módulo:** desde el panel principal toca un módulo y espera `panel_first_frame` y las operaciones iniciales.
4. **Segunda apertura:** vuelve al panel y abre el mismo módulo otra vez. Registra el ID nuevo y compara autorización, primera composición, primer frame y consultas.
5. **Navegación entre módulos:** repite alternando los cinco módulos y regresando al inicio.
6. **Red estable y lenta:** realiza tandas separadas. Para un emulador, configura velocidad/latencia en Extended Controls → Cellular; en un dispositivo físico usa perfiles de red controlados. Anota la configuración sin incluirla en logs de producción.
7. Repite cada escenario al menos cinco veces. Conserva las muestras individuales; excluye ejecuciones interrumpidas, fallos de autenticación y cambios de red no planificados, pero anótalos.

Para cada métrica (toque→primer frame, autorización, cada consulta, consulta→datos listos), calcula por separado mínimo, máximo, promedio, mediana y percentil 90. Con cinco repeticiones, el percentil 90 es solo orientativo; aumenta la muestra para comparaciones estables. Separa caché/proceso fríos de calientes y no mezcles redes distintas.

## Limitaciones de la medición

- `panel_first_frame` usa el instante de recepción de la métrica de frame por Android para la duración total. Su campo `rendered_frame_ms` proviene de `FrameMetrics.TOTAL_DURATION`; el agregado `over_deadline` usa el plazo informado por el sistema cuando está disponible y la frecuencia de refresco como referencia en versiones anteriores.
- El panel principal es un listener continuo. `today_records_listener_first_server_snapshot` mide hasta el primer snapshot confirmado por servidor, y `today_records_counter_processing` mide el conteo local de cada snapshot procesado.
- Los tiempos de consulta representan la duración de cada Task de Firebase/Backend desde el inicio al resultado, e incluyen transporte y servicio. No se agregan consultas para obtener las métricas.
- Esta guía no contiene resultados medidos. Para obtenerlos, hay que ejecutar el procedimiento en un dispositivo o emulador y guardar el Logcat generado.
