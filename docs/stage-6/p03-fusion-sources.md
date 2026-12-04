# Etapa 6 / P03 — Fuentes de datos de fusión

Base: P02 (FusionObservations, FusionTime, FusionQuality, FusionSessionModels) sobre el código de P16 de la Etapa 5.

## Alcance

Se añade un registro local `FusionSources` por sesión, listo para recibir los resultados de CameraX/MediaPipe y del cliente GATT existente. No se crea otro detector de pose, contador de repeticiones, cliente BLE ni motor biomecánico. Las pantallas existentes conservan sus constructores habituales y su comportamiento. La instancia compartida deberá crearse e inyectarse durante la integración de modalidades/UI (P07/P08); este parche no activa la fusión en las pantallas actuales.

## Archivos

- `domain/fusion/FusionSources.kt`: mantiene como máximo una observación reciente de cada fuente. Los métodos son sincronizados porque cámara y BLE producen datos en hilos distintos. `beginCamera`/`endCamera` controlan la vida de una vinculación; `beginImu`/`endImu` corresponden a una suscripción GATT activa. Cada token es distinto, incluso al reconectar el mismo dispositivo. Los tokens previos no pueden modificar una fuente nueva. `snapshot(nowElapsedMs)` devuelve los datos y estados de manera atómica. No requiere Firebase, Internet ni Android.
- `data/camera/CameraXController.kt`: acepta opcionalmente un `FusionSources`; entrega cada resultado biomecánico aceptado antes de la reducción de resultados para UI. Conserva el timestamp de captura del resultado y registra por separado el instante monotónico Android al iniciar el procesamiento. Una inferencia omitida no genera observación; la pérdida real de seguimiento sí conserva el resultado sin ángulo. Cerrar la cámara invalida el token inmediatamente, incluyendo resultados pendientes.
- `data/wearable/WearableGattClient.kt`: mantiene el constructor original y añade uno con registro opcional. Tras la suscripción CCCD abre el token; al cerrar o fallar GATT lo invalida. Envía cada paquete decodificado y aceptado por `WearableStreamQuality` antes del límite de actualizaciones UI de 100 ms. Captura el instante de llegada al callback antes de encolar en main. El monitor BLE conserva su historial, reintentos y diagnósticos.
- `test/domain/fusion/FusionSourcesTest.kt`: pruebas de cámara independiente, conexión, calidad, expiración, identidad y recuperación.

## Calidad y límites

- Solo cámara: `NOT_REQUESTED`, no se registra IMU. El registro no inicia ni solicita permisos BLE. Un cliente GATT asociado a un registro de solo cámara no abrirá conexión; la futura UI también debe evitar solicitar permisos BLE cuando no se solicita.
- Con IMU: `DISCONNECTED` hasta suscripción; `WAITING_FOR_DATA` mientras no llegue muestra; `VALID` significa paquete estructuralmente válido con flag de calibración, no precisión clínica. `UNCALIBRATED`, `INVALID` y `STALE` excluyen la muestra del camino utilizable. La validación de secuencia y pérdidas sigue en el cliente GATT existente. El cambio de nodo durante una conexión se rechaza.
- Los datos visuales conservan su calidad original. La desconexión o invalidez IMU nunca reinicia el motor visual. Si se pierde seguimiento no se inventan ángulos.
- Por defecto, una observación visual expira a 1000 ms desde el inicio del procesamiento y una IMU a 500 ms desde el callback BLE. Son límites provisionales de disponibilidad de transporte/procesamiento, configurables, no de sincronización ni de precisión. No prueban la antigüedad exacta de captura. Un paquete inválido no conserva como vigente el último dato válido.
- Los timestamps de cámara, ESP32 y Android siguen separados. La igualdad de valores no prueba simultaneidad. No se declara `SYNCHRONIZED`. P04 añadirá historial temporal acotado, tratamiento del reloj y asociación de muestras. P05 tratará ruido/calibración física; P06 calculará resultados combinados; P07/P08 integrarán modalidad y UI.
- No se almacena ninguna imagen, video ni identificador de dispositivo en Firebase. Los modelos y tokens son de ejecución local.

## Validación

Ejecutar `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug`. Para pruebas dirigidas: `.\gradlew.bat :app:testDebugUnitTest --tests "com.rehasense.app.domain.fusion.*"`. En Android, comprobar la pantalla de cámara actual sin wearable y el monitor BLE actual, incluyendo conexión/desconexión. No esperar todavía selector de modalidades ni resultados fusionados. Las pruebas del dominio no sustituyen pruebas físicas ni compilación Android completa.
