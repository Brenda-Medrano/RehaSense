# P08 — Integración Android de modalidades opcionales

## Alcance

La pantalla Análisis corporal conserva CameraX, MediaPipe, el motor biomecánico y
el flujo de guardado visual existente. Antes de iniciar cámara, el paciente elige
solo cámara (predeterminado) o cámara + sensores. Ninguna conexión BLE ni permiso
Bluetooth es condición para iniciar. El cliente BLE de la sesión se crea solo al
seleccionar la opción combinada y tener una vinculación de cámara activa. La búsqueda
y conexión son voluntarias durante la sesión. El monitor independiente no se modifica.

## Responsabilidades

- `CameraAnalysisScreen`: crea un `FusionSessionCoordinator` por vinculación real
  de cámara y lo pasa a `CameraXController`. Las modificaciones del tamaño/orientación
  que ya reiniciaban el análisis siguen haciéndolo. No se reinicia por eventos BLE.
- `FusionSessionPanels`: selector previo, indicador de fuentes, búsqueda y conexión
  con `WearableScanner` y `WearableGattClient`, permisos solo por acción explícita,
  confirmación de segmento por identidad de conexión/nodo, resumen en memoria.
  El GATT comparte exactamente `coordinator.sources` con CameraX. La interfaz consulta
  el estado cada 200 ms, sin añadir fotogramas ni repeticiones a la cobertura.
- `FusionPresentationPolicy`: textos que distinguen conexión, calidad de datos,
  asociación efectiva y ausencia de resultados. No confunde lecturas independientes
  con fusión ni asigna valor cero a datos ausentes.

Al finalizar explícitamente, se conserva el coordinador mientras el trabajador de
cámara completa el resumen visual. Después se sella el coordinador y se libera el
cliente BLE; el cierre normal no se cuenta como pérdida de suscripción. Al abandonar
la pantalla, perder permiso de cámara o entrar en ON_STOP, se cancela el análisis
según el comportamiento previo, se liberan las fuentes y se detiene BLE. No hay
procesamiento en segundo plano ni persistencia nueva. Cambiar de orientación o
vinculación de cámara sigue implicando un nuevo análisis; no se promete continuidad
ante esa acción. El resumen P08 es temporal y se perderá al salir de pantalla.

## Calidad y límites

No se introduce evidencia temporal predeterminada. El protocolo existente no
establece por sí solo los límites de latencia y deriva necesarios para sincronizar
ambos relojes. La app puede recibir simultáneamente datos visuales e inerciales,
mostrar magnitudes IMU independientes y confirmar el segmento; no declara fusión
sin evidencia válida. La magnitud de aceleración incluye gravedad y la rapidez
angular es del sensor, no una velocidad angular articular. P09 abordará persistencia
con autorización del cambio de esquema; P10 abordará validación física. No se cambia
Firebase, Room, firmware, permisos de manifiesto ni dependencias.

## Verificación

Ejecutar primero las pruebas de P06 y P07. Después de aplicar P08:

```
.\gradlew.bat :app:testDebugUnitTest --tests "*FusionPresentationPolicyTest"
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

Pruebas manuales pendientes (teléfono real):

1. Abrir Análisis corporal. Seleccionar solo cámara; apagar Bluetooth; iniciar y
   finalizar un ejercicio. No debe solicitar permiso BLE. Debe conservar el guardado visual.
2. Elegir cámara + sensores sin ESP32. Iniciar, buscar sin resultado o negar permiso;
   comprobar que la cámara y el contador siguen activos.
3. Encender Bluetooth antes de iniciar, seleccionar cámara + sensores e iniciar.
   Buscar, conectar y esperar muestras válidas/calibradas. Deben mostrarse magnitudes
   independientes. Confirmar segmento. Sin evidencia temporal no debe mostrarse asociación.
4. Desconectar ESP32 durante el análisis; seguir moviéndose. El mensaje de continuidad
   debe aparecer y las repeticiones no deben reiniciarse. Reconectar y confirmar otra vez.
5. Ocultar el cuerpo y comprobar que no aparecen ángulos inventados; esperar la
   caducidad de muestras IMU y verificar que sus lecturas desaparecen.
6. Finalizar con conexión activa; comprobar el resumen, que el cierre voluntario
   no añade una interrupción y que el monitor BLE puede conectarse luego.
7. Volver atrás, abandonar la app o cambiar orientación. Verificar que no hay
   conexión huérfana ni resultados de una sesión anterior en una nueva sesión.
8. Repetir sin Internet con los recursos locales disponibles; verificar análisis
   local. La autorización y el guardado remoto mantienen sus condiciones anteriores.

Resultados de referencia: 98 cuerpos de prueba Kotlin/JVM ejecutados directamente
(8 P08 y 90 regresión), con una anotación de prueba auxiliar y sin Android SDK.
No equivale a Gradle/JUnit Android ni a prueba instrumentada o física. La compilación
Compose, Lint, y las pruebas manuales deben realizarse en el entorno Android real.
