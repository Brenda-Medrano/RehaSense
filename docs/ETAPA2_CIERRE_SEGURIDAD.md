# RehaSense — Etapa 2: revisión de integración y cierre (P12)

## Alcance verificado por este parche

- Asignación de programas por transacción; las lecturas del perfil profesional, paciente, consentimiento y ejercicios se vuelven a realizar dentro de la transacción, antes del `set`.
- El SDK no confirma transacciones sin conexión. La autorización de Firestore vuelve a aplicarse en el servidor.
- Las sesiones siguen siendo declaraciones del paciente; no son mediciones verificadas, diagnósticos ni un resultado terapéutico.
- P12 agrega cinco pruebas de dominio y dos pruebas de regresión de Firestore. **No modifica las reglas de producción.**
- No sustituye Room, no migra datos históricos automáticamente ni activa nuevas colecciones clínicas.

## Bloqueantes antes de fusionar y desplegar

1. Comprobar que P11 esté fusionado o sea la rama base adecuada, y que P12 compile en un checkout real de Android Studio (`:app:assembleDebug`).
2. Ejecutar todas las pruebas Kotlin (`:app:testDebugUnitTest`) y las pruebas del emulador con `tools/Invoke-P12-Validation.ps1`.
3. Revisar con `npm --prefix tests/firestore audit` los avisos de seguridad reportados previamente. Registrar las dependencias afectadas y plan de remediación; no usar `npm audit fix --force` a ciegas.
4. Confirmar manualmente con cuentas separadas: paciente, fisioterapeuta verificado, fisioterapeuta no verificado, usuario ajeno; crear programa, registrar sesión, revocar consentimiento, volver a consultar desde dispositivo del profesional.
5. Prueba de corte de conectividad **durante** la asignación: no aparece programa confirmado ni se crea una asignación pendiente que se envíe después sin nueva acción. Después de reconectar, actualizar la lista.
6. Prueba de cambio de usuario sin cerrar el proceso: no se conservan resultados de perfiles, programas, sesiones ni catálogos anteriores.
7. Revisar límites: máximo 30 programas por paciente y 30 sesiones por programa. Las estadísticas son **actividad reciente parcial**, no un historial clínico completo.
8. Confirmar proceso humano de verificación profesional, protección de datos y política de acceso con el docente. Las reglas no autorizan que el móvil se autoacredite.
9. Verificar en Firebase Console el proyecto correcto y desplegar reglas/índices solo cuando las pruebas de seguridad pasen.
10. Revisar datos de Room y consentimiento antes de una futura migración; ninguna migración de datos clínicos está incluida.

## Pruebas manuales mínimas

| Escenario | Resultado requerido |
|---|---|
| Sin sesión | Acceso protegido no disponible |
| Profesional no verificado | Sin panel ni asignación de programas |
| Profesional verificado y vínculo ACTIVE | Puede asignar programa publicado al paciente correcto |
| Paciente | Puede ver programas propios y declarar sesiones completadas |
| Retirar vínculo | El profesional ya no lee programas ni sesiones ni crea nuevas asignaciones |
| Cambiar cuenta | No se ve información del usuario previo |
| Desconectar durante asignación | No se anuncia éxito ni quedan asignaciones pendientes para posterior envío |
| Sin Internet tras acceso autorizado al catálogo | Solo copia educativa marcada como no confirmada; nunca se usa para asignar |

## Riesgos conocidos, no resueltos por P12

- Firebase Authentication y Security Rules no reemplazan controles de privacidad, auditorías ni procesos de acreditación profesional.
- Si el commit de una transacción se confirma en el servidor pero falla la lectura de confirmación, la interfaz debe avisar de la incertidumbre. El usuario debe consultar antes de reintentar para evitar duplicados.
- El caché físico de Firestore no se borra automáticamente al cerrar sesión; solo se restringe el acceso desde la interfaz. Considerar cifrado del dispositivo, configuración de persistencia y política de retención.
- Las pruebas en emulador son necesarias para evaluar reglas reales; las pruebas aisladas de políticas Kotlin no sustituyen Gradle ni el emulador Android.
- La biblioteca de ejercicios es educativa. La selección y supervisión clínica corresponde al profesional responsable.

## Estado de aceptación

Marcar P12 como completo únicamente si se ejecutaron las pruebas y los casos manuales en la rama real, y si los bloqueantes de seguridad, Firebase y dependencias quedaron evaluados. **La generación de este paquete no equivale a certificar la Etapa 2.**
