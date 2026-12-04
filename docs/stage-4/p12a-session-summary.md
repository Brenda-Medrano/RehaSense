# Etapa 4 — P12-A: resumen final y contrato de almacenamiento

## Alcance y base

Base de referencia: ZIP `RehaSense_P11B_fuentes.zip` con los cinco commits entregados de P11-B aplicados. Confirmar compilación y pruebas locales de P11-B antes de avanzar. Este cambio **no escribe en Firebase ni en Room**. El ZIP no incluyó las reglas actuales ni las pruebas de autorización de Firestore. No se modifica el contrato de sesiones de rehabilitación existentes hasta revisar esos archivos.

## Contrato de resumen

`SessionSummaryAccumulator` recibe cada resultado aceptado antes de la entrega visual. Cuenta fotogramas completos, parciales y sin medición; las inferencias omitidas y duplicadas no cuentan. Usa los acumulados finales de ROM, rapidez y simetría de P08–P10. `observedDurationMs` es la diferencia entre la primera y última marca aceptada (incluye huecos), no la duración del tratamiento ni el tiempo de cobertura válida. La cobertura de velocidad se registra por separado. No hay resumen si no hubo ninguna medición válida. Una sola muestra puede generar un resumen descriptivo, pero no un ROM o velocidad inventados.

`analysisId` es un UUID nuevo por trabajador; no contiene la identidad del paciente. Se conserva para un futuro protocolo idempotente de escritura. `exerciseId = squat_demo` es una identificación de demostración, no el identificador de un ejercicio asignado por un profesional. No se debe vincular automáticamente a cualquier programa. `toStorageFields()` define una lista explícita de campos versionados sin fotos, coordenadas, poses, marcas de captura absolutas, ni datos de identidad. Métricas no disponibles son null. No representa una API de persistencia ni validación de seguridad del servidor. Los agregados no son métricas clínicas calibradas.

## Ciclo de vida

`CameraBiomechanicsProcessor.finishSummary()` solo puede ejecutarse en el hilo propietario y una vez. `CameraXController.finishAnalysis` marca el controlador cerrado, detiene entregas, retira el analizador, libera la cámara y encola la finalización en el ejecutor de inferencia después de las operaciones en curso. Una inferencia aún no procesada al cerrar puede descartarse; el resumen cubre los resultados aceptados por el motor. El callback se entrega en el hilo principal. El cierre ordinario (error, cambio de configuración, navegación, pérdida de permiso, ON_STOP) no produce un resumen para guardar. La pantalla protege callbacks antiguos mediante identidad de solicitud; al salir, iniciar otra captura o ir al fondo se pierde el resumen temporal. No se añade historial local, no se guarda una sesión terapéutica automáticamente, no se solicita permiso de almacenamiento.

## Verificación manual

- Tras P11-B, abrir análisis corporal y capturar una secuencia de demostración que resulte cómoda, o usar pruebas sintéticas.
- Pulsar Finalizar análisis: la cámara se detiene y aparece el resumen con los conteos finales.
- Finalizar sin detecciones: se informa que no existen mediciones válidas.
- Finalizar después de perder detección: los acumulados anteriores se mantienen.
- Reiniciar: nuevo análisis sin el resumen anterior. Salir o minimizar durante el cierre: descartar callback pendiente.
- Confirmar que la UI indica que no se ha guardado en Firebase y que el historial no se modifica.
- Ejecutar assembleDebug, testDebugUnitTest, lintDebug y connectedDebugAndroidTest con dispositivo cuando corresponda.

## P12-B pendiente

Exportar desde el HEAD real: `firestore.rules`, `firestore.indexes.json` (si existe), configuraciones firebase versionadas pertinentes, pruebas de reglas y archivos Kotlin de sesión, autenticación, programas, navegación y cámara. Excluir claves, google-services.json, tokens, local.properties y datos personales. Verificar los permisos actuales y elegir un esquema acotado de resumen enlazado a una sesión/programa realmente autorizado; mantener el guardado explícito, transacción con confirmación del servidor, idempotencia, validación de campos y pruebas de acceso cruzado/revocación. No confundir finalización de un análisis de demostración con cumplimiento de un programa clínico. No desplegar reglas hasta probarlas con datos sintéticos en el emulador.
