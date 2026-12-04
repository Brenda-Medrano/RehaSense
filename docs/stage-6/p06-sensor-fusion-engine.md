# P06 — Motor de fusión de características y resultados

## Alcance

`FusionSources.analysisSnapshot(nowElapsedMs, evidence, placement)` toma una instantánea atómica de P03–P05 y llama al motor puro `SensorFusionEngine`. El resultado `MotionFusionResult` conserva el frame biomecánico visual original y distingue la lectura inercial independiente de las características asociadas. No se recalculan ángulos, repeticiones, ROM o fases. No se modifica el código Android, el firmware, Firebase ni Room.

## Política

- Cámara solamente: funciona sin BLE, evidencia temporal ni ubicación del sensor.
- Cámara válida y sensor no disponible: resultado visual. Una conexión activa no es una contribución.
- Dos fuentes válidas pero sin sincronización comprobada: resultados visuales y lectura IMU independiente, sin asociación.
- Asociación: P04 debe indicar MATCHED/SYNCHRONIZED, la característica P05 debe corresponder exactamente al paquete histórico elegido y la colocación declarada debe pertenecer al mismo stream IMU. Al menos una articulación visual válida debe corresponder al segmento. Se exponen magnitudes y vectores originales de aceleración con gravedad y velocidad angular del segmento, no ángulos corregidos. El suavizado P05 no se emplea para la asociación instantánea por su retardo.
- Si se pierde la pose, solo se presenta la lectura IMU independiente disponible; no se reconstruyen landmarks ni se generan ángulos o repeticiones. Si ambas fuentes faltan, no hay mediciones disponibles.
- Una desconexión invalida la asociación. Una reconexión exige nueva evidencia y confirmación de colocación. La colocación es una declaración, no calibración anatómica.

## Colocaciones candidatas

El motor visual existente soporta cadera, rodilla y tobillo. Se admiten como opciones conceptuales muslo, pierna inferior y pie de cada lado. Un muslo se relaciona con cadera y rodilla ipsilaterales; una pierna inferior con rodilla y tobillo; un pie con tobillo. Estas asociaciones no demuestran que el soporte físico sea adecuado. No se admite una ubicación implícita ni se afirma que un único sensor mida el ángulo entre dos segmentos.

## Resultados y calidad

`AnalysisSources` identifica la contribución a este resultado, no la modalidad seleccionada ni la conexión. `independentImu` conserva una lectura diagnóstica actual; cuando existe resultado visual sin asociación no cuenta como contribución a ese resultado. `associatedImu` contiene la identidad de muestra y el intervalo de captura de P04, el segmento y las articulaciones válidas relacionadas. `FusionDecision` explica la decisión; `FusionQuality` mantiene separadas las calidades. No persistir identificadores de dispositivos ni interpretar la asociación como precisión clínica.

## Verificación

Ejecutar `:app:testDebugUnitTest --tests "com.rehasense.app.domain.fusion.SensorFusionEngineTest"` y después `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Los 17 casos nuevos cubren cámara independiente, evidencia temporal, colocación, muestra histórica exacta, pérdidas, desconexión y regresión de las mediciones visuales. La evidencia de tiempo usada por las pruebas es sintética, no una calibración real. La integración de la pantalla y el ciclo de sesión se hará en los siguientes parches. Sin evidencia física válida se mantiene el análisis separado.
