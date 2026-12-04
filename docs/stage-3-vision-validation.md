# Etapa 3 — Visión artificial: arquitectura y aceptación

## Alcance y flujo
CameraX Preview + ImageAnalysis → MediaPipe Pose Landmarker Lite (CPU, VIDEO, una persona) → PoseResultMapper → PoseFrame → proyección CameraX → Canvas y panel de calidad. El controlador implementa PoseDetectionRepository mediante una sesión efímera; la pantalla se suscribe y cierra la suscripción al salir. No se reproducen resultados anteriores a una suscripción ni se publican resultados tras el cierre. La sesión y sus observadores se usan en el hilo principal. La inferencia y su cierre permanecen en el ejecutor de análisis. No se crea un ViewModel retenido para pose: la sesión de cámara sigue ligada a la pantalla y al ciclo de vida; es una decisión para no retener hardware ni datos al salir. Firebase/Room conservan sus responsabilidades anteriores.

Coordenadas normalizadas y espaciales estimadas pertenecen al dominio; los píxeles de PreviewView son solo de visualización. Los lados anatómicos no cambian con el espejo. Los seis puntos prioritarios son caderas, rodillas y tobillos. La presencia, visibilidad y encuadre determinan disponibilidad; no constituyen precisión clínica. No hay cálculo de ángulos, repeticiones, BLE ni fusión IMU.

## Compatibilidad y privacidad
- Mínimo configurado en etapas anteriores: API 26 (verificar el build.gradle.kts real). Se requiere hardware de cámara para la función, no para instalar la app.
- CPU con modelo local incluido en assets; estándar 640x480 preferidos / intervalo 100 ms, menor carga 480x360 preferidos / intervalo 200 ms. CameraX puede elegir otra resolución. Cambiar modo con cámara detenida. Sin garantía de FPS, consumo o compatibilidad universal.
- No se persisten ni transmiten imágenes ni coordenadas por el flujo de visión. El permiso INTERNET sigue necesario para Firebase; no eliminarlo. Verificar el tráfico y almacenamiento del flujo en el entorno real; la revisión de fuentes no equivale a auditoría de seguridad.
- No adjuntar imágenes identificables de pacientes a PR o informes. Usar voluntarios informados o datos sintéticos.

## Comandos Windows (desde raíz)
```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.rehasense.app.pose.PoseModelSmokeTest"
.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.rehasense.app.pose.VisionIntegrationTest"
.\gradlew.bat :app:assembleRelease
```
Ejecutar la última tarea con configuración de firma/entorno apropiada; no incluir claves privadas. Las pruebas instrumentadas requieren un dispositivo o emulador compatible. La prueba con imágenes vacías verifica ejecución nativa, no detección positiva de personas.

## Matriz de aceptación (no ejecutada en Android por el autor del parche)
| Caso | Resultado esperado | Evidencia / resultado real |
|---|---|---|
| Paciente confirmado | Accede al análisis | Pendiente |
| Fisioterapeuta/no confirmado | Sin acceso según navegación protegida | Pendiente |
| Permiso denegado y revocado | Explicación; no abre cámara sin permiso | Pendiente |
| Cámara inexistente/ocupada | Error comprensible; sin cierre inesperado | Pendiente |
| Frontal y trasera | Imagen real, esqueleto alineado, colores anatómicos | Pendiente |
| Vertical y horizontal | Sin resultados de otra geometría | Pendiente |
| Persona completa | Hasta 33 puntos; seis articulaciones si cumplen criterios | Pendiente |
| Oclusión/fuera de encuadre | Calidad parcial, sin líneas inventadas | Pendiente |
| Sin persona | Esqueleto desaparece | Pendiente |
| Sin resultados recientes | Caducidad P09 limpia la pose | Pendiente |
| Cambiar cámara, detener/iniciar 10 veces | Recursos liberados y métricas reiniciadas | Pendiente |
| Segundo plano, atrás, cierre de sesión | Cámara detenida; sin actualización antigua | Pendiente |
| Sin Internet después de autenticación | Inferencia local si la pantalla permanece accesible | Pendiente |
| Estándar y menor carga | FPS/latencia medidos; sin regresión de alineación | Pendiente |
| Sesión 10 min por modo | Registrar FPS, latencia, memoria y temperatura; sin cierre inesperado | Pendiente |
| Regresión Etapa 2 | Perfiles, programas, ejercicios, sesiones e historial siguen funcionales | Pendiente |
| Inspección local de datos/red | No aparecen fotogramas ni coordenadas enviados o persistidos por visión | Pendiente |

## Registro por dispositivo
| Dispositivo / Android / ABI | Modo | Resolución efectiva | FPS y latencia (min 1,3,5,10) | Memoria y observaciones | Resultado |
|---|---|---|---|---|---|
| Pendiente | Estándar | | | | |
| Pendiente | Menor carga | | | | |

Idealmente validar gama baja, media y alta. El emulador no reemplaza pruebas de alineación, rendimiento y consumo físico. Cualquier caso no ejecutado debe permanecer pendiente. No declarar Etapa 3 completa hasta que el build, las pruebas de regresión y la validación física mínima sean satisfactorios. Los cálculos biomecánicos quedan para Etapa 4.
