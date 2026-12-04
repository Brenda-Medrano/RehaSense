# P05 — Preprocesamiento de señales IMU

## Alcance
El registro `FusionSources` recibe el paquete V1 ya decodificado y conserva el resultado de cámara sin cambios. `ImuSignalPreprocessor` calcula vectores originales y suavizados, con procedencia exacta y continuidad por conexión. No inicia BLE ni altera el contador de repeticiones. No modifica firmware, cámara, interfaz ni almacenamiento. La integración de la sesión real corresponde a parches posteriores.

## Validación y unidades
V1 codifica los tres ejes de aceleración en int16 / 1000 (m/s²) y los tres de velocidad angular en int16 / 100 (grados/s). Los límites de representación son [-32.768, 32.767] y [-327.68, 327.67]. Se rechazan valores externos y ambos extremos por posible recorte. Es un criterio conservador del protocolo, **no** una determinación del rango físico configurado del BMI160. No detecta toda saturación física ni picos dentro de rango. La bandera `calibrated` sigue siendo necesaria; no acredita calibración independiente ni permite deducir offsets. No se restan sesgos adicionales ni se elimina gravedad. No se calcula orientación ni ángulos articulares.

## Filtro
Filtro exponencial causal, con alpha = 1 - exp(-dt/tau). `dt` usa la diferencia modular de timestamps de adquisición V1, no la diferencia de llegada BLE. Tau inicial configurable: 40 ms (alpha ≈ 0.393 a 20 ms); tau = 0 desactiva el filtro. Una constante de tiempo mayor atenúa más las variaciones rápidas, a costa de retraso. La señal filtrada es una estimación con memoria, no un valor instantáneo. No usarla como medición sin desfase en una comparación temporal. El motor posterior debe elegir los datos crudos para asociación instantánea o justificar explícitamente el tratamiento del retraso. No se aplica mediana, filtro complementario o Kalman sin datos experimentales que lo justifiquen. Los picos válidos dentro de rango no se eliminan automáticamente: pueden ser movimientos reales.

Se reinicia el filtro ante pérdida de secuencias, diferencias de captura o llegada >100 ms (configurable), discontinuidad temporal, cambio de conexión, datos inválidos o falta de calibración. El desbordamiento normal de los contadores no es una discontinuidad. No se interpolan huecos. El historial de características conserva hasta 128 registros y 2 s de llegada; se vacía con desconexión. Se mantiene el límite de frescura P03 y la validación temporal P04. La calidad visual sigue siendo independiente.

## Archivos y API
- `domain/fusion/ImuSignalPreprocessor.kt`: rangos V1, política, vectores, estado de filtro, características y registro acotado.
- `domain/fusion/FusionSources.kt`: valida antes de incorporar muestras, registra las características bajo el mismo monitor, limpia estado en eventos de invalidez y ofrece `preprocessedSnapshot(nowElapsedMs, evidence)`.
- `latestImu`: última característica fresca, independiente de cámara.
- `matchedImu`: característica correspondiente exactamente a `temporal.match.observation`; null si no existe correspondencia temporal o no se conserva la característica.
- `ImuSignalPreprocessorTest.kt`: pruebas de los límites, filtrado, discontinuidades, historial y regresión de modo cámara.

## Verificación
Ejecutar `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` (Windows: `gradlew.bat`). En hardware registrar series quietas y en movimiento, comparar datos originales y suavizados, medir ruido y desfase frente a una referencia, probar desconexión y reconexión. Validar el rango físico y la configuración del firmware antes de establecer límites físicos. No afirmar mejora de precisión clínica sin medición. Sin evidencia temporal P04, la fusión permanece no sincronizada.
