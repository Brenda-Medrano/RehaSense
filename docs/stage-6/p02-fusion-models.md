# Etapa 6 — P02: modelos comunes de fusión

Base inspeccionada: archivo Git de `d33b10a` (Etapa 5 P16). Según el registro del usuario,
`origin/main` incorpora ese trabajo mediante `e8cf104` (PR #43).

## Alcance

Se añaden contratos de dominio Kotlin independientes de Android, sin nuevas dependencias.
No se modifica la captura MediaPipe/CameraX, el motor biomecánico, el cliente GATT,
la UI, Firebase, Room ni el firmware. La aplicación conserva el comportamiento previo.
No se implementa aún el motor de fusión, sincronización, selección visible o persistencia.

## Modelos

- `FusionSessionModels.kt`: preferencia `SessionMode`, fuentes que efectivamente aportaron
  a un resultado (`AnalysisSources`) y clasificación de cobertura de sesión
  (`SessionAnalysisMode`). Solicitar IMU no significa que la IMU haya contribuido.
  La clasificación final se calculará en el coordinador, no aquí.
- `FusionTime.kt`: `FusionTimestamp` distingue reloj de captura de cámara, tiempo V1
  uint32 del wearable y tiempo monotónico Android. No compara relojes ni corrige wrap.
  `TemporalAlignment` describe la asociación temporal independientemente de la calidad.
- `FusionQuality.kt`: estados independientes de calidad/disponibilidad. `PARTIAL` no
  implica precisión clínica. Para IMU representa cobertura parcial, no un paquete V1
  incompleto; un paquete V1 requiere los seis ejes. La calidad definitiva se evaluará
  en P03/P04/P05. `VALID` no se deduce de la mera conexión o del flag de calibración.
- `FusionObservations.kt`: reutiliza `BiomechanicalFrameResult` y `WearableSample`.
  No genera nuevos ángulos, landmarks, orientación ni repeticiones. El adaptador futuro
  deberá asignar una identidad distinta por binding de cámara y conexión BLE y entregar
  muestras aceptadas. El identificador de dispositivo es de ejecución y no debe persistirse.

## Contratos temporales y físicos verificados

`MediaPipePoseDetector.detect` toma `image.imageInfo.timestamp / 1_000_000L` y aplica
un intervalo mínimo de 100 ms (frecuencia máxima nominal de inferencia de 10 Hz).
No se asume que el reloj de CameraX sea comparable directamente con elapsedRealtime.
`WearablePacketV1` decodifica 20 bytes: versión/flags, nodo uint8, secuencia uint16,
timestamp uint32, 3 aceleraciones escaladas /1000 y 3 velocidades angulares /100.
Las unidades de la UI actual son m/s² y °/s. No se confirma gravedad corregida ni
orientación absoluta. El firmware no está en el archivo inspeccionado; la semántica
exacta del timestamp se debe confirmar antes de estimar el desfase de relojes.
`WearableGattClient` registra `SystemClock.elapsedRealtime()` tras despachar al hilo
principal y almacena ese instante en `WearableHistoryPoint.arrivalMs`. Es una marca de
recepción/procesamiento, no captura. El estado `Receiving` se publica cada 100 ms como
máximo en régimen estable y `updatedAtEpochMs` es tiempo civil: no debe usarse para
alinear muestras. P03 debe considerar un flujo por muestra y P04 la latencia, el wrap y
la incertidumbre de sincronización. El rango uint32 se admite incluso al volver a cero;
no se declara alineación ni continuidad por ello.

## Verificación

Después de aplicar:

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.rehasense.app.domain.fusion.FusionModelsTest"
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Las 10 pruebas de `FusionModelsTest` cubren selección, reutilización de medidas,
calidad visual, dominios de tiempo, wrap, validaciones, identidad, protocolo V1 y
calidad independiente. No equivalen a pruebas físicas ni a validación de la sesión
completa. Las pruebas de hardware, UI, persistencia y sincronización siguen pendientes.
