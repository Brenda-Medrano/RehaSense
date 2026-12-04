# P11-A: preparación de análisis en tiempo real

Entrega parcial: el adaptador genérico, la sesión secuencial y el panel Compose se apoyan en P10. No se han inspeccionado las firmas actuales de PoseFrame, PoseQualityPolicy, CameraAnalysisScreen ni PoseSessionRepository; no se modifican esos archivos. No existe aún conexión de producción y no se verá el panel al abrir la aplicación hasta P11-B.

## Contratos

- `PoseInputAdapter<F,L>` recibe funciones para leer el tiempo monotónico, dimensiones originales, puntos anatómicos, coordenadas normalizadas x/y (sin z) y clasificación de calidad por punto de la política de la etapa 3. No usar coordenadas de preview, índices espejados ni confianza inventada.
- `RealtimeBiomechanicsSession` usa las seis articulaciones y la configuración de sentadilla de P06 por defecto. El método está fijado a IMAGE_2D. Los índices de entrada son los de MediaPipe; P11-B verificará su correspondencia exacta con BodyLandmark.
- El dueño de la sesión deberá ser un único consumidor de background. El controlador no lanza corrutinas, no es thread-safe ni un Android ViewModel. Las llamadas start, submit, latest y finish pertenecen al mismo consumidor. Capturar el token al asociar cada callback, no consultarlo al entregar un callback antiguo.
- `submit(token, null)` significa inferencia omitida. Un LivePoseInput con mapa vacío y tiempo nuevo significa pérdida real. No conflar eventos antes del motor. Consumir `update.result.repetition.newRepetition` y `update.result.rom.completedRange` antes de limitar publicaciones UI. La sesión no persiste un historial; `finish` devuelve solo el último resultado aceptado, no garantiza sincronización.
- `BiomechanicalMetricsPanel` solo recibe snapshots; no contiene botones inertes, datos ficticios ni cámara nueva. Debe colocarse dentro de la pantalla existente con espacio de scroll. Usa MaterialTheme. Se deben mostrar nulos como no disponibles y distinguir ROM acumulado de ángulo actual.

## P11-B obligatorio

1. Revisar el código de poses, geometría, CameraX, navegación y pantalla desde un SHA exacto.
2. Vincular los accessors a la política de confianza existente, verificar dimensiones y unidades. No reimplementar la política.
3. Conectar el flujo real a un propietario de sesión serializado fuera del hilo principal, integrarlo con el ciclo de vida Android y ViewModel si corresponde. Evitar colas ilimitadas; distinguir inferencia omitida de pérdida real. Si hay descarte de resultados, marcar discontinuidad cuando corresponda.
4. Limitar únicamente las publicaciones visuales; conservar eventos de repetición antes de conflar. Invalidar snapshot al detener cámara, pausar, perder permisos o detectar resultados obsoletos. Un reloj de vigilancia debe distinguir el tiempo de llegada del tiempo de captura. Descartar callbacks de sesiones cerradas.
5. Insertar el panel en CameraAnalysisScreen, mantener esqueleto, guía y navegación existentes. Comprobar permisos y detener recursos al salir. Implementar la gestión de pausa si la pantalla la requiere sin contabilizar ciclos atravesando pausas.
6. Ejecutar pruebas Android reales y prueba manual con cámara física. No considerar P11 cerrado antes de esto.

## Verificación

12 pruebas nuevas + 189 anteriores ejecutadas mediante Kotlin JVM y anotación Test local; el panel Compose no forma parte de esa compilación. No se ha ejecutado Gradle, JUnit real ni cámara. Los criterios técnicos no son límites clínicos.
