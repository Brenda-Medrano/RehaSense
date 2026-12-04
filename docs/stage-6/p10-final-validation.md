# Etapa 6 — P10: validación, optimización y cierre técnico

## Alcance
P10 conserva el motor biomecánico y los permisos, el almacenamiento y el protocolo BLE existentes. Reduce asignaciones temporales en la validación de los seis ejes y busca características IMU desde la muestra más reciente, sin copiar el historial. Ignora la repetición del último paquete utilizable con el mismo nodo, secuencia y timestamp: no renueva su frescura ni sustituye el dato original. No es un mecanismo criptográfico contra replay ni un cambio del protocolo. El historial sigue limitado a 128 muestras y 2 s. No se ha medido una mejora de FPS, batería o latencia en un teléfono.

`FusionEndToEndTest` integra el adaptador de pose, el motor biomecánico, el coordinador y el codec de almacenamiento usando poses y paquetes sintéticos. Incluye un ciclo completo sin sensor, modalidad combinada sin hardware, desconexión, asociación con evidencia temporal sintética, duplicación y 10.000 muestras. No prueba CameraX, Compose, GATT físico ni una escritura real de Firebase.

## Verificación automatizada
Desde la raíz del repositorio, después de aplicar P10:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\stage-6\Validate-P10.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tools\stage-6\Validate-P10.ps1 -Firestore
```

La segunda ejecución añade el emulador de Firestore con proyecto demo. No despliega reglas. Es obligatoria para dar por validado el esquema P09. No usar un proyecto de producción para la prueba. Gradle debe producir XML con las clases de regresión previstas; BUILD SUCCESSFUL por sí solo no demuestra que se ejecutaron. Revisar también el HTML de Lint. Android Studio debe disponer de sus configuraciones locales habituales (SDK, Google Services, etc.).

## Registro de aceptación manual (pendiente)
Usar datos de prueba, no expedientes de pacientes. Registrar teléfono, Android, commit, firmware, posición del wearable, duración y resultado observado. Una fila es aprobada solo después de ejecutar y documentar el caso.

| Caso | Procedimiento | Resultado esperado | Resultado observado |
|---|---|---|---|
| A: cámara | Bluetooth apagado; sesión completa; finalizar | Sin permisos BLE; repeticiones y resumen visual | Pendiente |
| B: IMU opcional | Seleccionar ambas fuentes sin hardware | Cámara activa, sensor no conectado | Pendiente |
| C: permisos | Rechazar permisos de Bluetooth al buscar | Cámara no se detiene | Pendiente |
| D: desconexión | Conectar, empezar ejercicio, apagar ESP32, continuar | Repeticiones acumuladas no se reinician; aviso | Pendiente |
| E: reconexión | Volver a conectar y confirmar ubicación | Datos independientes recientes; no reutilizar evidencia anterior | Pendiente |
| F: pérdida visual | Salir del encuadre y regresar | No inventar ángulo ni repetición durante pérdida | Pendiente |
| G: offline | Iniciar con recursos ya disponibles, desconectar red | Análisis local continúa; guardado remoto puede requerir red | Pendiente |
| H: resumen | Finalizar y verificar campos de modalidad y métricas | Sin asociación válida: picos IMU nulos; sin duplicar identificador | Pendiente |
| I: historial | Con reglas aprobadas y clientes actualizados, leer v1 y v2 en entorno de prueba | Lectura compatible; usuarios no autorizados rechazados | Pendiente |
| J: recursos | Repetir inicio/salida; monitor wearable; sesión de 10 min | Sin cierre inesperado ni fuga observable; registrar métricas | Pendiente |
| K: rotación/fondo | Rotar o enviar la aplicación al fondo | Comportamiento actual: puede terminar/reiniciar análisis; no afirmar continuidad por rotación | Pendiente |

## Medición experimental y límites
1. Comparar el mismo teléfono, iluminación, ejercicio y duración en modo cámara y modo combinado. Usar Android Studio Profiler o las métricas de inferencia existentes; registrar FPS efectivo, latencia de procesamiento, CPU, memoria, pérdida de paquetes y consumo aproximado. Repetir y comparar medianas y dispersión; no imponer cifras sin evidencia.
2. Confirmar el dominio de reloj de la cámara en el dispositivo real. Verificar físicamente el instante de adquisición del ESP32 y la latencia máxima de extremo a extremo con una referencia temporal independiente y la deriva en el intervalo de interés. No deducir un límite garantizado del promedio de llegada BLE. Si no se dispone de dicha referencia, dejar `TemporalSyncEvidence` sin configurar.
3. Solo una vez verificados los límites para la vinculación y conexión reales, evaluar una futura integración explícita de esa evidencia. El flujo Android actual no llama a `setTimingEvidence` con límites validados. No habilitar fusion mediante constantes ficticias. La prueba sintética únicamente demuestra que la lógica puede asociar muestras bajo supuestos controlados.
4. Comparar las mediciones con una referencia independiente adecuada antes de afirmar una mejora de exactitud. Un BMI160 aporta características de su segmento, no un ángulo articular por sí solo. No se hace diagnóstico ni validación clínica.

## Criterio de cierre
El parche finaliza la entrega de infraestructura prevista, no la certificación física, clínica ni el despliegue. El cierre efectivo requiere Android/Gradle/Lint, emulador, pruebas manuales y evaluación experimental. No se implementa cola offline de guardado remoto, ni continuidad de la sesión ante rotación o pérdida del ciclo de vida. El esquema 2 de P09 requiere reglas validadas y clientes actualizados antes de usar producción. No se cambia el firmware ni se despliegan reglas en P10.
