# Regresión automatizada JavaFX — fases 1–4A

Esta suite acredita interacciones y comportamiento del cliente, no aceptación
visual de diseño, legibilidad, DPI nativo ni instalador Windows.

La matriz y cifras de doce pruebas de este documento corresponden a la entrega
1–4A aceptada por el usuario. La ampliación de moderación 4B añade
`ca_reportStatesPaginationConflictAndRetry`; sus resultados nuevos y contratos
se registran en PHASE4B-QUICKSTART.md. El perfil ui-it incluye ese escenario;
la tabla histórica siguiente conserva la evidencia de la entrega aceptada.

## Configuración y requisitos

- Windows, JDK 21 (ejecución de referencia: Temurin 21.0.13+9).
- JavaFX de producción 21.0.6, conservado; module-info.java sin cambios.
- TestFX testfx-junit5 4.0.18, Monocle 21.0.2, JUnit Jupiter 5.12.1.
- Failsafe 3.5.6, perfil explícito ui-it; un fork y ejecución secuencial.
- PostgreSQL nativo instalado; por defecto C:/Program Files/PostgreSQL/18/bin.
- El clúster desechable usa proveedor builtin y locale C.UTF-8 (PostgreSQL 18),
  para conversión Unicode de mayúsculas sin depender del locale de Windows.
- Maven Wrapper y acceso a Maven Central en la primera ejecución.

TestFX, Monocle, JDBC de fixture y javafx-swing son dependencias test del perfil,
no dependencias de runtime del cliente. javafx-swing permite guardar capturas.
Failsafe ejecuta por classpath solo en la JVM de pruebas; producción sigue
compilándose modularmente. No se añaden add-opens ni add-exports. JavaFX avisa
de carga desde unnamed module en esa JVM; se documenta la advertencia, sin
presentar esta ejecución como prueba del lanzamiento modular o del instalador.
La pantalla virtual es 1920x1440 y Prism software; no acredita DPI físico.

Versiones respaldadas por los proyectos: https://github.com/TestFX/TestFX y
https://github.com/TestFX/Monocle. Monocle 21.0.2 corresponde a la familia 21,
no requiere un artefacto ficticio 21.0.6.

## Comandos desde la raíz SteamBeta, PowerShell

Con JAVA_HOME apuntando a un JDK 21 instalado:

```powershell
.\mvnw.cmd -v
.\mvnw.cmd -Pui-it '-Dit.test=AccessUiIT' verify
.\mvnw.cmd -Pui-it verify
```

Si PostgreSQL está en otro directorio:

```powershell
.\mvnw.cmd -Pui-it '-Dui.postgres.bin=C:\ruta\PostgreSQL\18\bin' verify
```

No arrancar backend local para estas pruebas. La suite no usa steam_academico,
DPAPI, portapapeles ni 8080 y no modifica firewall. Construye el backend existente
con package -DskipTests y lo ejecuta como jar en un puerto propio. Aplica las
migraciones en una base replica_test_ui_* nueva de un clúster exclusivo.
La disponibilidad exige mensaje de arranque del proceso propietario y HTTP
401 en perfil / 200 con contrato CSRF. Un listener desconocido causa fallo.

`mvn test` conserva las pruebas habituales y no incluye el árbol src/ui-test.
Failsafe debe informar todos los IT descubiertos, sin omisiones. No hay fallback
silencioso a mocks si falta PostgreSQL o no arranca el backend.

## Aislamiento y evidencia

Archivos de la entrega:

- pom.xml: dependencias de prueba, fuentes separadas y Failsafe optativo.
- src/ui-test/java/com/example/steambeta/client/AccessUiIT.java: puerta de
  compatibilidad que abre y opera el acceso real sin red.
- src/ui-test/java/com/example/steambeta/client/UiEnvironment.java: ciclo de vida
  exclusivo de PostgreSQL/backend, migraciones y fixtures sintéticos.
- src/ui-test/java/com/example/steambeta/client/CommunityUiIT.java: escenarios
  independientes, robot real, dos ventanas, esperas y evidencia de fallos.
- AcademicWindow.java: identificadores de controles y Actualizar perfil.
- ApiClient.java: declaraciones opcionales nulas convertidas a texto vacío.
- README y COMMUNITY-V1-STATUS: comandos y límites de aceptación.

Cada escenario crea usuarios, claves y comunidades propios mediante infraestructura
de fixture. Las acciones que se afirman probadas en UI usan TestFX (clic/escritura),
no llamadas al controlador. Las comprobaciones negativas sin ruta navegable
(endpoint de moderación ajena y perfil sin comunidad común) se identifican como
API complementaria. Dos ventanas de AcademicWindow generan almacenes de cookies
independientes. El reinicio de resiliencia afecta solo al proceso creado por la suite.

Esperas condicionadas de hasta 20 s, timeout por escenario 180 s y fork 1800 s.
Errores asíncronos comprobados expresamente. Las capturas de fallo y etiquetas
de diagnóstico están en target/ui-failures; se vacían campos de contraseña antes
de capturar. No se registran cuerpos de autenticación ni contraseñas generadas.

Informes: target/failsafe-reports, target/surefire-reports. La configuración
efectiva se obtiene con `mvnw.cmd -Pui-it help:effective-pom -Doutput=target/ui-effective-pom.xml`.
El árbol de runtime se comprobó por separado con
`mvnw.cmd -Pui-it dependency:tree -Dscope=runtime -Doutput=target/ui-runtime-dependencies.txt`:
solo contiene Gson/annotations y JavaFX de producción; excluye TestFX, Monocle,
JDBC de fixture y javafx-swing.
Cada directorio UUID de target/ui-work conserva un cleanup.txt y log PostgreSQL;
sus procesos se detienen y se elimina su data. Un cierre forzado del runner
requiere verificar los PID/rutas propios antes de limpiar: nunca parar servicios
ni borrar rutas calculadas sin validar que estén bajo ese UUID.

## Matriz de ejecución

| Comprobación | Test | Estado y evidencia |
| --- | --- | --- |
| Acceso headless y validación vacía | AccessUiIT.accessViewOpensAndRejectsEmptyLoginHeadlessly | Correcto; XML AccessUiIT |
| Publicar, leer, comentar, editar/borrar; aislamiento | CommunityUiIT.a_conversationAndSessionIsolation | Correcto; XML CommunityUiIT |
| Paginación estable sin duplicados | b_recentPaginationHasNoDuplicates | Correcto; XML CommunityUiIT |
| Reportar, ocultar/resolver y límite comunitario | c_moderationAndCommunityBoundary | Correcto; UI y rechazo directo por API complementaria |
| Votos, búsqueda literal/texto+etiqueta y orden | d_votesSearchAndPersistence | Correcto; XML CommunityUiIT |
| Validación/persistencia de alias, descripción y declaraciones | e_profileValidationAndPersistence | Correcto; XML CommunityUiIT |
| Conexión, UI responsive y pérdida de sesión | f_backendFailureAndSessionExpiry | Correcto; reinicio del backend propio |
| Reglas, etiquetas, publicación/filtro y último admin | g_administrationRulesTagsAndLastAdmin | Correcto; XML CommunityUiIT |
| Suspensión/reactivación con otra sesión abierta | h_suspensionAndReactivationWithOpenSession | Correcto; dos ventanas/sesiones reales |
| Conflicto de versión entre sesiones | i_twoIndependentSessionsCannotOverwriteProfileVersion | Correcto; segundo editor no sobrescribe |
| Actividad pública filtrada y revocación | j_publicProfileActivityAndRevocation | Correcto; UI y perfil ajeno rechazado por API complementaria |
| Registro desde la interfaz | k_registrationThroughTheInterface | Correcto; XML CommunityUiIT |
| Respuesta retrasada | Fuera de esta suite; SessionScopeTest conservado | Pendiente del ensayo integrado |
| Diseño, DPI e instalador Windows | Revisión nativa manual | Pendiente; headless no los acredita |

Ejecución final: 2026-11-23, 08:39:59 America/Managua; comando
`.\mvnw.cmd -B -Pui-it verify`, BUILD SUCCESS en 11:05 min.
Failsafe: 12 pruebas, 0 fallos, 0 errores, 0 omitidas. Informes
`target/failsafe-reports/TEST-com.example.steambeta.client.AccessUiIT.xml` y
`target/failsafe-reports/TEST-com.example.steambeta.client.CommunityUiIT.xml`.
Surefire: 3 pruebas habituales, 0 fallos/errores/omisiones; repetidas sin el
perfil mediante `.\mvnw.cmd -B test`, BUILD SUCCESS a las 08:40:43.
No se volvió a ejecutar la suite independiente de integración backend: estas
12 pruebas operaron su backend real; las cifras históricas de backend no se
presentan como resultados nuevos.

Pasadas anteriores: una corrida interrumpida durante diagnóstico, otra completa
con 1 fallo de búsqueda por locale C y la prueba dirigida de revocación que
falló antes de añadir Actualizar perfil. La corrida final sustituye sus estados,
no su historia. El informe de la pasada completa fallida se conserva en
`target/ui-evidence/initial-full`; capturas y diagnósticos en `target/ui-failures`.
Los errores de selección/foco/geometría se corrigieron en el arnés. Los errores
de perfil opcional y falta de actualización se corrigieron en el cliente.

Limpieza final: clúster propio a96a267f-05d8-4536-8828-304dd868ad4f con
cleanup.txt; directorio data eliminado, sin postmaster.pid en target/ui-work.
La JVM Failsafe propia y los procesos Java/PostgreSQL de ese entorno terminaron.
No se detuvieron servicios existentes ni se modificó steam_academico.
Los informes y recursos temporales están ignorados por Git.

La búsqueda existente usa lower/strpos y por ello depende del locale de la base.
El arnés inicial con locale C falló al buscar Á/á; la configuración de prueba se
corrige a builtin C.UTF-8. Esto no cambia ni comprueba el locale de una base local
preexistente. No se atribuye a esta suite una normalización independiente del
locale en producción. Referencia: https://www.postgresql.org/docs/18/locale.html.

## Pendientes manuales y fuera de alcance

Diseño, legibilidad/contraste, teclado/DPI nativo, instalador Windows y prueba
desde otra computadora permanecen pendientes. Respuesta retrasada queda fuera
de esta entrega; se conservan los tests anteriores de SessionScope. La suite no
resuelve N+1, virtualización, paginación/idempotencia de comentarios ni añade 4B.
