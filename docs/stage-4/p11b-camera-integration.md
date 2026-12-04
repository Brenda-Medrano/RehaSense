# P11-B — Integración real con la cámara

Base: exportación `RehaSense_P11B_fuentes.zip` proporcionada por la usuaria, que incluye P11-A. La exportación no contiene el SHA del repositorio ni el proyecto Gradle completo. No se cambia navegación, permisos, detector, repositorio de poses, configuración de dependencias ni Firebase.

## Flujo

- `PoseQualityPolicy.classify` reutiliza exactamente los límites existentes (visibilidad y presencia >= 0.5 por defecto, ambas conocidas; x/y dentro de la imagen). `evaluate` conserva los seis puntos originales y su semántica.
- `Stage3PoseInputAdapter` usa IDs de `BodyLandmark`, coordenadas normalizadas x/y de la imagen orientada y dimensiones de inferencia. No usa píxeles de preview, inversión de cámara frontal, z normalizado ni coordenadas world para el modo 2D. Ausencia de persona es mapa vacío; inferencia omitida es null, no una pérdida.
- `CameraBiomechanicsProcessor` se crea en el ejecutor existente de inferencia, se accede solamente desde ese hilo y se cierra en el mismo ejecutor. Una instancia por vinculación de cámara. La sesión usa la configuración de demostración de sentadilla de P06 (rodilla izquierda primaria, ambas requeridas).
- `CameraXController` procesa cada resultado de inferencia antes de `LatestResultDispatcher`; por tanto el contador acumulado no se pierde aunque la UI descarte snapshots. El `LiveBiomechanicsUpdate` completo está disponible en el trabajador; la UI recibe solo su snapshot. P12 deberá consumir los eventos individuales y el resumen final en el trabajador antes de conflación/cierre. No se persisten aún repeticiones individuales.
- `PendingPose` entrega la pose, proyección, métricas y rendimiento juntos. `meanPipelineMs` ahora incluye cálculo biomecánico (sin incluir entrega/UI); `meanModelMs` sigue midiendo solo inferencia.
- `CameraAnalysisScreen` incorpora el panel Compose existente bajo el preview; se limpia al detener, salir, perder permiso, pasar a segundo plano, reconfigurar y cuando caduca el resultado (umbral existente de 1 s, revisión cada 200 ms). La pérdida real de pose se representa por mediciones no disponibles. La caducidad oculta el snapshot, no introduce frames ficticios. El filtro del dominio corta continuidad por intervalos largos de captura.
- Cambio de cámara solo con captura detenida; cambio de orientación/tamaño que recree controlador reinicia sesión. No se conservan métricas después de detener en P11-B. No se añade ViewModel/corrutina de procesamiento porque el ejecutor y ciclo de vida existentes ya proporcionan el propietario secuencial y la entrega principal; la persistencia y el ciclo de vida de sesión clínica se diseñarán en P12.

## Verificación local obligatoria

1. Compilar, ejecutar todas las pruebas unitarias y lint. Ejecutar pruebas instrumentadas existentes con dispositivo conectado.
2. Entrar a Análisis corporal, conceder permiso, iniciar cámara y observar panel. Sin detección: valores no disponibles; con cuerpo inferior visible y suficiente confianza: ángulos estimados. Si no hay presencia/visibilidad, no se inventan datos.
3. Con movimiento sintético o demostración voluntaria segura (sin forzar rangos), comprobar fase y contador; no se exige una meta angular clínica ni se interpreta 0 como ausencia. La configuración de demostración podría no contar movimientos lentos o parciales; no es evaluación clínica.
4. Ocultar una rodilla durante un ciclo; no incrementar por un ciclo interrumpido. Al salir de cuadro, verificar que los ángulos/velocidades actuales se muestran como no disponibles. Volver a posición inicial para reiniciar el ciclo.
5. Detener, cambiar cámara, reiniciar, rotar, salir y regresar, enviar app a segundo plano; confirmar ausencia de resultados obsoletos y reinicio de conteo tras nueva vinculación.
6. Comparar FPS y latencias con P10/etapa 3 en el mismo dispositivo y modo. No hay medición física de rendimiento en este entorno.

## Límites

Kotlin JVM independiente prueba el contrato y flujo sintético, no CameraX, Compose, el modelo nativo ni exactitud clínica. No se envían imágenes, coordenadas o métricas a Firebase. No se implementan todavía otros presets, selección de método 3D en UI, ni guardado de sesión. Solo fusionar tras compilación Android y verificación física satisfactoria.
