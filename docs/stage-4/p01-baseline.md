# Etapa 4 — P01: línea base biomecánica

## Alcance

Preparar el desarrollo del motor biomecánico sin alterar el comportamiento de las etapas anteriores. Este parche no calcula ángulos ni incorpora dependencias, migraciones Room, cambios Firebase o pantallas.

## Evidencia de partida

El árbol de `origin/main` compartido el 2026-12-04 contiene los componentes indicados abajo. La copia local reportó BUILD SUCCESSFUL para assembleDebug, testDebugUnitTest y lintDebug; la mayoría de las tareas estaban UP-TO-DATE. No se registró el SHA exacto de esa copia ni se ejecutaron pruebas instrumentadas en esa evidencia. La verificación reproducible debe hacerse con el script de P01 sobre una rama limpia basada en origin/main.

| Componente existente | Decisión / revisión pendiente |
| --- | --- |
| domain/pose/BodyLandmark.kt, PoseCoordinates.kt, PoseLandmark.kt, PoseFrame.kt | Reutilizar modelos de pose; confirmar unidades, orientación y marcas temporales. |
| domain/pose/PoseQuality.kt, PoseQualityPolicy.kt | Revisar criterios de calidad antes de definir validaciones biomecánicas. |
| domain/repository/PoseDetectionRepository.kt | Confirmar contrato de detección y ausencia de datos. |
| data/pose/MediaPipePoseDetector.kt, PoseResultMapper.kt | Mantener el detector existente y comprobar el mapeo de coordenadas. |
| data/camera/PoseSessionRepository.kt, LatestResultDispatcher.kt | Revisar flujo de poses, orden temporal, ciclo de vida y descarte. |
| data/camera/PoseRotation.kt, InferenceGeometry.kt, PosePreviewMapper.kt, ViewTransform.kt | Separar coordenadas de análisis y presentación. |
| data/camera/InferencePerformance.kt | Reutilizar gestión de rendimiento cuando sea compatible. |
| presentation/pose/CameraAnalysisScreen.kt, LowerBodyQualityPanel.kt, LowerBodyGuidance.kt | Integrar sobre la pantalla y las ayudas existentes. |
| data/local/entity/BiomechanicalResultEntity.kt, SessionEntity.kt | Revisar esquema y relaciones antes de diseñar persistencia adicional. |
| domain/sessions/RehabSession.kt, domain/repository/RehabSessionRepository.kt, data/remote/firebase/FirebaseRehabSessionRepository.kt | Conservar contratos de sesión y permisos; estudiar almacenamiento de resúmenes. |

Rutas Kotlin relativas a `app/src/main/java/com/rehasense/app/`.

## Decisiones de diseño propuestas (no implementadas)

- Núcleo Kotlin sin dependencias directas de CameraX, Compose, Firebase ni Android. Adaptadores de entrada y salida en las capas correspondientes.
- Reutilizar PoseFrame y los modelos existentes; introducir solo los contratos biomecánicos que falten. Preparar una entrada angular compatible con futuras fuentes IMU sin implementar BLE.
- Ángulo geométrico en grados: acos(clamp(dot(u,v)/(norm(u)*norm(v)), -1, 1)). Rodilla: flexión estimada = 180 - ángulo geométrico. La cadera y el tobillo requieren convenciones específicas; no inferir direcciones anatómicas solo de un ángulo interno sin signo.
- Para 2D utilizar coordenadas con escala coherente en ambos ejes, no coordenadas normalizadas directamente en imágenes no cuadradas. Las estimaciones 3D del modelo no equivalen a mediciones clínicas calibradas. No mezclar métodos en una serie.
- Validar confianza, geometría y tiempo antes de actualizar métricas. No confundir fotograma omitido con pérdida de seguimiento. No inventar muestras ni contar repeticiones sin evidencia de un ciclo completo.
- Filtrado temporal configurable, velocidad en grados/segundo con intervalos reales, ROM observado y comparación bilateral solo entre datos compatibles. No utilizar umbrales de demostración como objetivos terapéuticos.
- Procesamiento local y almacenamiento únicamente de resúmenes necesarios; revisar primero entidades existentes y reglas de acceso. No enviar imágenes ni coordenadas por fotograma a Firestore.

## Verificación de P01

Desde la raíz del repositorio, con una rama limpia y origin/main actualizado:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\stage-4\Test-Stage4Baseline.ps1
```

El script informa SHA, rama, archivos de referencia y ejecuta assembleDebug, testDebugUnitTest y lintDebug con --rerun-tasks. Debe finalizar con código 0. Si falla un requisito o Gradle devuelve un código distinto de cero, no continuar a P02. El script no cambia ramas ni descarga cambios de Git. Gradle puede generar artefactos de compilación locales.

Las pruebas en dispositivo son adicionales y requieren un emulador o dispositivo compatible disponible:

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest
```

Registrar el resultado real de las pruebas instrumentadas (o su ausencia), sin afirmar que pasaron si no se ejecutaron. Las pruebas de software no sustituyen la validación biomecánica profesional.

## Puerta de entrada a P02

1. Rama P01 basada en el origin/main verificado, sin cambios ajenos.
2. Script exitoso y revisión exacta de Git registrada.
3. Inspección de los contratos de pose/calidad/sesión y de la entidad biomecánica existente antes de definir modelos nuevos.
4. Pull request revisado e integrado antes de crear P02 desde main actualizado.
