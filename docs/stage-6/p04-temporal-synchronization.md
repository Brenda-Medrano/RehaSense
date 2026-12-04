# Etapa 6 / P04 — Sincronización temporal

## Alcance
Se añade una asociación temporal de dominio, conectada al registro `FusionSources` de P03. No se modifican CameraX, el cliente GATT, el firmware, la interfaz, el conteo ni el esquema de persistencia. El flujo de cámara existente no espera muestras IMU. El registro anterior `snapshot` conserva su contrato; `temporalSnapshot` devuelve la asociación histórica y su decisión por separado.

## Relojes y evidencia
- CameraX entrega nanosegundos; `MediaPipePoseDetector` conserva el timestamp de imagen truncado a milisegundos. La hora de inicio de inferencia que registra P03 no equivale a captura.
- El paquete V1 conserva un timestamp uint32 y secuencia uint16; la recepción Android se registra antes de despachar al hilo principal. El ZIP no contiene el firmware ni una medición de latencia extremo a extremo.
- Los relojes no se comparan directamente. La cámara debe verificarse contra `elapsedRealtime` para el flujo real de `ImageProxy`; `SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME` es una referencia de Camera2, no una prueba universal del timestamp de cualquier salida CameraX.
- El consumidor futuro debe proporcionar `TemporalSyncEvidence` para la identidad actual de cámara e IMU, con límites medidos de latencia de captura a ingreso, captura IMU a recepción y deriva relativa. No hay evidencia automática ni valores de latencia de producción por defecto. Verificar además que el timestamp de firmware corresponde a la adquisición, no solo al envío, y que las unidades son ms. Sin evidencia, no se declara sincronización. Renovarla después de un cambio de cámara, conexión, firmware o condiciones que invaliden los límites.
- Referencia Android: https://developer.android.com/reference/android/hardware/camera2/CaptureResult#SENSOR_TIMESTAMP

## Algoritmo
1. Conservar hasta 128 muestras y 2 s de historial por conexión. Una discontinuidad, muestra inválida, no calibrada o desconexión limpia el historial; la fuente visual no cambia.
2. Desenvolver el uint32 mediante diferencia modular; aceptar avances de secuencia uint16 en el semirango positivo. Un salto de secuencia no se rellena. Se requieren tres muestras reales como mínimo.
3. Para cada candidata, su captura queda acotada por la recepción menos la latencia máxima y la recepción (más margen de cuantización). Intersectar con las cotas que se obtienen al trasladar los intervalos de las otras muestras usando diferencias de reloj IMU, margen por deriva y cuantización. Si alguna intersección es vacía, rechazar el historial para esta evaluación.
4. Verificar que la captura visual no sea posterior al ingreso ni demasiado antigua; usar un intervalo de 1 ms por truncamiento. Excluir muestras IMU vencidas por llegada o por el extremo más antiguo de su posible captura.
5. Elegir la candidata cuya máxima separación posible frente al intervalo visual sea menor (en empate, la más reciente); únicamente aceptar si no excede la ventana configurada. 40 ms es un valor inicial experimental para la ventana, no una tolerancia clínica. Los límites admitidos por los modelos son restricciones de ingeniería, no garantías del hardware.
6. `TemporalFusionSnapshot.match` es la única muestra seleccionada por el sincronizador; `sources.imu` sigue representando la muestra más reciente, que puede ser otra. `SYNCHRONIZED` significa compatible dentro de las cotas suministradas, no simultaneidad exacta ni compatibilidad anatómica. Las incertidumbres dependen de la veracidad de la evidencia externa.

No se crean ni interpolan muestras. La asociación es por fotograma: futuras evaluaciones pueden seleccionar la misma muestra IMU sin implicar una nueva adquisición. Un consumidor de métricas IMU deberá evitar contar la misma muestra como nueva. El coste de evaluación es O(n²), con n <= 128; debe evaluarse fuera del hilo de interfaz cuando se integre el motor de fusión. Las capturas del historial se descartan al vencer el límite de frescura del P03.

## Diagnóstico
`NOT_APPLICABLE`, `SOURCE_UNAVAILABLE`, `EVIDENCE_REQUIRED`, `CAMERA_CLOCK_UNKNOWN`, `CAMERA_TIME_INVALID`, `INSUFFICIENT_HISTORY`, `CLOCK_INCONSISTENT`, `OUTSIDE_WINDOW`, `MATCHED`. Una decisión negativa no invalida la medición visual ni elimina la muestra IMU actual del snapshot original. P05 y P06 deben mantener esta separación; la evidencia y la llamada desde la sesión real se integrarán y validarán antes de habilitar la modalidad combinada.

## Verificación
`./gradlew :app:testDebugUnitTest --tests 'com.rehasense.app.domain.fusion.*'`
Pruebas unitarias: elección histórica, rollover de timestamp/secuencia, brechas, incertidumbre, desconexión/reconexión, rebind de cámara, baja calidad, datos antiguos, datos incompatibles y modo solo cámara. Las pruebas sintéticas no establecen latencias ni exactitud física. Ejecutar además assembleDebug, testDebugUnitTest y lintDebug en el entorno Android.
