# SteamBeta Comunidad v1 — seguimiento único

Actualizado: 2026-11-23. Esta es la fuente vigente para el cierre de las cinco
fases. REPLICA-STATE conserva historia; las guías contienen instrucciones, no
evidencia de aceptación. El alcance futuro incluye votos autorizados en fase 3.

| Fase | Estado confirmado | Criterio de cierre pendiente |
| --- | --- | --- |
| 1 Estabilización | Recorrido implementado; usuario confirmó comentarios y eliminación además del recorrido anterior | Conserva pendientes visuales de moderación, errores y respuestas tardías; no bloquean el avance por instrucción del usuario |
| 2 Organización | API y JavaFX de administración, membresías, roles, etiquetas/filtros y vínculo local opcional implementados | Aceptación visual de administración; controles API comprobados en base desechable |
| 3 Descubrimiento | Votos idempotentes, búsqueda literal, combinación de etiquetas, orden reciente/puntuación y JavaFX implementados | Aceptación visual diferida y prueba de volumen |
| 4A Perfiles | Perfil editable/versionado, perfil público mínimo y actividad filtrada/paginada implementados | Aceptación visual diferida |
| 4B Moderación operativa | Cola paginada V10, resolución concurrente/idempotente, suspensiones V7 y conservación documentadas;32 integración backend y13 UI aprobadas | Aceptación visual nativa, política definitiva, actualización local y locale pendientes |
| 4C Rendimiento e integridad UI | Red asíncrona y guard de sesión existentes | Feed virtualizado, detalle separado, comentarios paginados/idempotentes, versiones de contenido y borradores por cuenta |
| 5 Distribución | Maven, scripts Windows, DPAPI y propuesta remota documentados | Instalador Windows, recuperación de acceso, límites, restauración actual, HTTPS privado y prueba en otra computadora |

El usuario autorizó continuar el desarrollo con pruebas manuales diferidas.
No se declara aprobación visual de casos aún no observados. Este lote implementa
fase 2 y ahora fase 3; fases 4–5 se entregarán separadamente.

## Aceptación y división de fase 4

### Fase 4B implementada y comprobada automáticamente — 2026-11-23

La entrega de regresión UI-REGRESSION.md fue aceptada por el usuario con sus
límites. Se implementó únicamente moderación operativa: paginación de reportes,
resolución concurrente/idempotente y documentación de acceso/conservación.
V7 ya contiene estados y serialización de administración; no se reconstruyen.
Guía y política propuesta: PHASE4B-QUICKSTART.md. No se ejecutan purgas ni se
aplica V10 a la base local en esta tarea. Comprobar el locale de steam_academico
para búsqueda Unicode queda pendiente, sin modificar su configuración.
La aceptación visual nativa permanece separada de las pruebas automáticas. Resultado final:32 integración backend,13 UI,3 unitarias backend y3 cliente aprobadas, sin fallos/errores/omisiones. Prueba dirigida nueva UI aprobada; procesos y datos temporales propios limpiados. Evidencia y límites en PHASE4B-QUICKSTART.md. No se inicia 4C.

### Regresión automatizada del cliente (2026-11-23)

Suite optativa TestFX/JUnit 5 con Monocle, PostgreSQL desechable y backend real:
[UI-REGRESSION.md](../../backend/UI-REGRESSION.md). Allí se registra el resultado por escenario,
las versiones, el comando y los límites de la evidencia. No añade funcionalidades
de 4B ni sustituye aceptación visual nativa, DPI, legibilidad o instalador.
Respuesta retrasada y volumen continúan pendientes; SessionScope conserva sus
regresiones anteriores. V1–V9 y module-info.java permanecen sin cambios.

Las interacciones detectaron un error de perfil: las declaraciones opcionales
nulas provocaban un fallo local antes del HTTP; ApiClient las convierte a texto
vacío. Se añade Actualizar perfil para volver a comprobar acceso con el perfil
abierto y retirar la vista si la membresía fue revocada. Se añaden identificadores
de controles para las pruebas, sin introducir endpoints de preparación.

Resultado real: `.\mvnw.cmd -Pui-it verify` terminó con 12 pruebas UI, 0 fallos,
0 errores y 0 omitidas (2026-11-23, 08:39:59 America/Managua). `mvn test` sin el
perfil volvió a aprobar 3 pruebas habituales. Se verificó el cierre de los
procesos propios y la eliminación de los datos temporales. El resultado acredita
comportamiento headless de fases 1–4A, no aceptación visual nativa. El primer
clúster con locale C falló en Á/á; el final usa builtin C.UTF-8. El locale de la
base local no fue modificado ni verificado por esta suite.

### Registro histórico de la entrega 4A

El usuario acepta fase 3 como implementada, manteniendo aceptación visual y
volumen pendientes. Antes de 4A se inició backend local actualizado con V8 sin
ejecutar Migration; check-v8-api.ps1 verificó login/listado/voto/retirada/búsqueda
contra steam_academico. Restauró el voto previo y cerró sesión; no creó contenido.
El script usa cuentas y credenciales QA DPAPI locales, no es portable a otro
Windows sin preparar cuentas propias. No revela contraseñas/cookies/tokens.

Se implementa solo 4A en esta entrega. 4B reutilizará los estados V7, añadirá
paginación de reportes y concretará conservación y acceso. 4C sustituirá el
feed por listas virtualizadas y detalle separado, paginará comentarios y añadirá
idempotencia, versiones de contenido y borradores por cuenta/comunidad. El límite
de 50 tarjetas NO elimina N+1 ni constituye virtualización. No se implementan
estas tareas futuras por el mero hecho de quedar documentadas.

4A reutiliza account_profile con descripción y versión (V9 nueva). Alias 2–60,
descripción 0–300 y declaraciones opcionales hasta 120. No se cambian contratos
académicos ni GET /api/account. El perfil ajeno requiere comunidad activa en
común. La actividad contiene posts/comments visibles para el espectador y
filtra antes de paginar, incluyendo el estado del padre de cada comentario.
La versión propia evita sobrescrituras; no se expone en la proyección pública.
El editor se deriva de sesión. La edición no otorga verificación/roles/matrícula.

Rutas nuevas: GET/PUT /api/account/profile; GET /api/profiles/{accountId};
GET /api/profiles/{accountId}/activity con cursor fecha/ID y límite 1–50.
JavaFX añade Mi perfil, Perfil del autor, edición propia y actividad paginada.
La distribución sigue siendo de prototipo, sin dar por aceptadas estas pantallas.

Pruebas de 4A: 27 integración y 3 unitarias backend, 3 cliente aprobadas.
Incluyen edición concurrente (una 200 y una 409), validación, campos de identidad
inyectados ignorados, perfil ajeno sin acceso, revocación, actividad de dos
comunidades, padres ocultos, contenido eliminado y filtrado antes del cursor.
No son evidencia visual ni prueba de volumen. Guía: PHASE4A-QUICKSTART.md.

V9 aplicada localmente tras respaldo privado nuevo (catálogo pg_restore legible,
ruta en .replica-work/4a-backup.txt). El procedimiento de recuperación histórico
se conserva; no se afirma un nuevo ensayo de restauración. V1–V8 se validaron,
no se reaplicaron. Se conservaron 14 cuentas y 17 publicaciones. Backend V9
reiniciado; la sesión de prueba V8 anterior se cerró y su voto quedó restaurado.

## Entrega de fase 3 — 2026-11-20

V8 añade post_vote (PK publicación/cuenta, valor -1/1) y funciones limitadas de
voto y descubrimiento. No se modifican V1–V7 ni dependencias. Puntuación derivada
de votos persistidos, negativa permitida; no hay reputación ni ocultación
automática. Un bloqueo de publicación serializa cambios, retirada y votos
concurrentes. No hay acceso runtime directo ni lista pública de votantes.

PUT /api/communities/{id}/posts/{postId}/vote establece value ±1; DELETE retira.
Ambas respuestas devuelven score/myVote. GET /posts conserva la ruta y añade
query (vacío o hasta 200 caracteres), order (recent/score), beforeScore.
El cursor score usa puntuación, fecha e ID; reciente usa fecha e ID.
La búsqueda literal con strpos ignora mayúsculas, distingue acentos y trata
%/_ como caracteres normales; incluye título/cuerpo visible, nunca comentarios.
Se combina con tagId antes de limitar la página. Editar conserva created_at.
Los marcadores de publicaciones borradas se conservan sin texto en el feed
sin búsqueda; no coinciden al buscar el contenido eliminado. Votos previos de
cuentas suspendidas/retiradas permanecen, pero esas cuentas no pueden operar.

JavaFX añade controles de voto seleccionado, puntuación, búsqueda con espera de
350 ms y selector de orden. Desactiva botones durante el envío y aplica el
estado confirmado por servidor. No alterna a ciegas en la API. Al cambiar de
búsqueda se invalida la petición anterior y se reinicia el cursor. Un 404 de
contenido/permiso retira la conversación y recarga comunidades. Retiene hasta
50 tarjetas; no equivale a virtualización completa. El orden por votos es vivo:
no se promete instantánea ni ausencia de repeticiones/omisiones al cambiar scores.

Pruebas: 25 integración backend, 3 unitarias backend y 3 cliente sin omisiones.
Cobertura nueva: mismo voto concurrente, votos opuestos, cambio/retiro repetido,
autoría, CSRF, acceso ajeno, suspensión con sesión abierta, ocultación/borrado,
privacidad y RLS; búsqueda literal %/_, mayúsculas, blanco, límite, filtro por
etiqueta y cursor score. La prueba de carreras no promete orden de llegada de
intenciones distintas. No se verificó visualmente el nuevo recorrido.

Guía: [PHASE3-QUICKSTART.md](PHASE3-QUICKSTART.md). Las pruebas visuales de fases
1–3 continúan diferidas por autorización del usuario. Antes de distribución se
hará un recorrido conjunto de fases 1–4 y se corregirán bloqueantes. Recuperación
de acceso, identidad del solicitante, auditoría y compatibilidad de versiones
se concretarán en fases 4–5. No se añadieron nuevas funciones sociales.

Base local: preflight V1–V7 correcto, respaldo privado previo a V8 con catálogo
pg_restore legible (ruta en .replica-work/phase3-v8-backup.txt). V8 aplicada con
éxito; se conservaron 14 cuentas y 17 publicaciones, tabla de votos inicialmente
vacía. No se hizo una nueva restauración del respaldo ni una comprobación HTTP
del backend local actualizado en este lote; las pruebas de voto fueron contra
el servidor real de la base desechable. Para usar la UI nueva se requiere
reiniciar backend y cliente. No hay despliegue remoto ni push.

## Entrega de fase 2 — 2026-11-18

El usuario confirmó creación y eliminación de comentarios en JavaFX y aportó
captura de Comunidad A con comentario y marcador de eliminación. No se infiere
de esa captura la prueba de reportes, administración ni errores de red.

V7 añade estados ACTIVE/REMOVED/SUSPENDED sincronizados con active para conservar
compatibilidad; etiquetas y asociación por claves compuestas que impiden cruzar
comunidades; versión de reglas/datos; vínculo opcional al offering existente.
V1–V6 permanecen intactas en esta entrega. No se crean modelos académicos paralelos
ni conectores externos. El vínculo no modifica matrículas ni admisiones.

Funciones administrativas toman bloqueo exclusivo de comunidad antes de las
membresías. Solo ADMIN de esa comunidad puede operar. El último administrador
habilitado no puede retirarse/demoverse/suspenderse incluso mediante peticiones
concurrentes. Una sesión abierta pierde permisos inmediatamente al retirarse o
suspenderse su membresía. Los administradores iniciales los designa el equipo
mediante el script local con -AdminLogin, nunca mediante autoascenso por API.

Los datos/reglas usan version: una edición basada en versión antigua devuelve
409. Etiquetas se retiran sin borrar asociaciones históricas. Nombre único por
comunidad sin distinguir mayúsculas; máximo cinco etiquetas por publicación.
El filtro se aplica en SQL antes de limitar la página; mantiene fecha/ID como
cursor. Crear con etiquetas es atómico e idempotente: una etiqueta inválida
revierte la publicación; cambiar etiquetas en el reintento de la misma clave
da conflicto. El reintento no devuelve texto oculto.

JavaFX conserva la distribución de prototipo por preferencia del usuario. Añade
Administrar comunidad para ADMIN, formularios de datos/reglas/contexto, miembros
y roles, etiquetas, filtro y asignación por autor. El selector de autor reemplaza
las etiquetas por una selección o ninguna; la API permite hasta cinco.
La publicación recibe la etiqueta del filtro activo. La cola de moderación sigue
reservada a MODERATOR/ADMIN; la nueva pantalla de administración solo a ADMIN.

Rutas dentro de /api/communities/{id}:

| Ruta | Permiso |
| --- | --- |
| GET /administration | ADMIN local; devuelve alias/UUID/rol/estado, no logins ni contraseñas |
| PUT raíz de comunidad | ADMIN local; name, description, rules, version y offeringId opcional |
| PUT /members | ADMIN local; accountId o login existente, role y state |
| GET /tags y /context | Miembro activo; etiquetas activas y contexto local mínimo |
| PUT /tags | ADMIN local; id opcional, name y active; retirar con active=false |
| PUT /posts/{postId}/tags | Autor miembro activo, publicación visible; tagIds |
| GET /posts?tagId=… | Miembro activo; filtro opcional añadido a la ruta existente |

Mantener cookies/CSRF en todos los PUT y POST. El autor siempre se deriva de la
sesión; ni role ni accountId del cuerpo conceden privilegios al solicitante.

Verificación: 23 pruebas de integración y 3 unitarias backend; cliente 3 pruebas.
Casos nuevos: admisión, retiro/reactivación/suspensión, autoascenso rechazado,
último administrador concurrente, versión antigua, privacidad, vínculo sin
matricular, etiquetas ajenas/retiradas, cursor filtrado y rollback/reintentos.
Son pruebas automáticas, no aprobación visual de los formularios nuevos.

Guía reproducible: [PHASE2-QUICKSTART.md](PHASE2-QUICKSTART.md).

Verificación local real: preflight V1–V6 exitosas, 14 cuentas y 16 publicaciones
conservadas antes de V7. Se creó un respaldo privado con catálogo legible
(ruta fuera de Git: .replica-work/phase2-v7-backup.txt). V7 aplicada con Flyway;
runtime reiniciado en loopback 8080. qa.pilot.admin tiene ADMIN solamente en
sistemas-piloto. Mediante API se comprobó su snapshot administrativo, creación
de [QA] Programacion y publicación [QA FASE2] filtrada correctamente. Los demás
contenidos se conservaron; ahora hay una publicación sintética adicional.
Se cerró la sesión HTTP de comprobación. No se verificó visualmente esta UI.

## Fase 1: diagnóstico y cambios de esta entrega

- Árbol limpio inicial; rama codex/community-foundation, HEAD inicial 286fc0a.
  El seguimiento local de origin coincide; no se hizo fetch y no se afirma el
  estado remoto actual a partir de esa referencia local.
- V1–V4 coinciden con los checksums de steam_academico. V5 aplicada tiene
  checksum -689475352; el fichero publicado tenía 570165929 por una edición
  posterior del contador. Se restituye el contenido original aplicado, cuyo
  checksum coincide exactamente; la mejora del contador vive en V6.
  No se ejecuta Flyway repair ni se edita la tabla de historial.
- V6 reemplaza community_posts sin cambiar su firma ni permisos y cuenta solo
  comentarios ACTIVE. No añade entidades ni cambia los DTO REST.
- Una resolución JSON sin decision devolvía 500 por contains(null); ahora 400.
- Una escritura con sesión vencida puede devolver 403 por CSRF. JavaFX consulta
  el perfil en segundo plano y, si es 401, limpia la sesión y vuelve a Acceso.
  Con sesión vigente conserva el mensaje de solicitud rechazada.
- No hay JDBC ni credenciales PostgreSQL en el cliente. Las nuevas comprobaciones
  preservan permisos derivados de sesión y el módulo académico.

## Evidencia y aceptación

| Comprobación | Evidencia |
| --- | --- |
| Inicio JavaFX | Observado directamente el 18/11: ventana Campus, Acceso, campos, Entrar/Crear una cuenta y foco visible en identificador |
| Registro/acceso/perfil/salida por API | Pruebas automatizadas; aceptación histórica del usuario para cuentas independientes |
| Publicación entre dos miembros | Evidencia histórica del usuario; nueva regresión API |
| Sin membresía | Consulta local 18/11: qa.pilot.outsider sin membresías |
| Comunidad A/B | Consulta local 18/11: A dos miembros/una moderadora; B dos miembros sin privilegios de moderación |
| Paginación y pérdida de sesión | Regresiones API; inspección visual pendiente |
| Moderador A, miembro B | Prueba API explícita de rechazo de cola/ocultación en B |
| Respuestas tardías | Pruebas del guard y revisión del despachador; ensayo visual con proxy pendiente |
| Comentarios/reportes/ocultación/borrado | Regresiones API; aceptación visual pendiente |

Pruebas de este lote: cliente 3 aprobadas, backend 3 unitarias y 19 integración
aprobadas sin omisiones. Incluyen V2 poblada → V5 original → V6, checksum V5,
autoría, privacidad, CSRF, cuenta sin membresía, contador, roles por comunidad y
token antiguo después de invalidar sesión. Esta última reproduce pérdida de
sesión mediante logout, no acredita una espera real de 30 minutos.
No se cuentan estas pruebas como aceptación visual. Logs en .replica-work,
fuera de Git; ningún secreto se entrega como evidencia.

En steam_academico se guardó un respaldo privado antes de V6 (138850 bytes,
catálogo pg_restore legible; ruta en .replica-work/phase1-v6-backup.txt). Se
consultó el procedimiento de recuperación ya ensayado en LOCAL-VERIFICATION:
restaurar siempre en otra base/clúster con los roles propietarios preparados,
comprobar historial y datos antes de acordar cualquier sustitución. No se hizo
una nueva restauración de este respaldo; ese ensayo actualizado queda en fase 5.
Flyway aplicó V6 con éxito: V5 sigue -689475352 y V6 es -868795775. Se conservaron
13 cuentas y 15 publicaciones. Se inició runtime en loopback 8080 para la
aceptación visual. No hay cambios de infraestructura.

Si otra instalación aplicó la variante V5 de checksum 570165929, debe detener
su actualización y registrar esa divergencia; este lote no ejecuta repair ni
normaliza silenciosamente historiales de otras bases. No repetir Migration
contra una base ajena sin revisar su historial.

## Revisión visual guiada: una acción por turno

1. Acceder como Ana a [QA PILOTO] Comunidad A.
2. Revisar primera página y cargar Más antiguas (12 publicaciones QA iniciales).
3. Comentar desde Luis; editar y borrar solo su comentario.
4. Reportar una publicación ajena desde Luis.
5. Revisar/ocultar con la moderadora de A y comprobar desde Luis.
6. Entrar a B con la misma moderadora: no debe haber controles de moderación.
7. Entrar como qa.pilot.outsider: debe aparecer estado vacío sin datos anteriores.
8. Detener backend: comprobar error y capacidad de reintento.
9. Reiniciar backend sin cerrar cliente: consultar y después probar pérdida de
   sesión al publicar, verificando regreso al acceso.
10. Usar el proxy loopback: retener un feed, cambiar de cuenta, liberar respuesta
    y comprobar que la nueva identidad/pantalla no cambia.

Solo se marca cada caso al observarlo o recibir resultado del usuario. Copiar
las contraseñas con pilot-credentials.ps1 o qa-credentials.ps1; no registrarlas.
Consultar PILOT-QUICKSTART para arranque y TEAM-EXPRESS para otra computadora.

## Decisiones de fase 2 (criterios iniciales, implementación descrita arriba)

- Universidad/carrera declaradas no conceden membresía. Community/Membership
  ya son independientes de student y enrollment: conservarlas.
- subject identifica catálogo y offering una edición/grupo. Ambas entidades ya
  existen con IDs estables y universidad; no duplicarlas con AcademicSpace.
  Revisar un vínculo opcional community–offering o community–subject cuando una
  pantalla lo necesite; nunca matricular automáticamente al vincular.
- Correspondencias externas y adaptadores autorizados son extensión futura,
  sin conectores implementados ni acceso a bases universitarias.
- Administrador de comunidad es un rol comunitario, no superusuario global.
  La protección del último administrador deberá serializar modificaciones por
  comunidad para impedir la retirada simultánea de todos.
- Estados implementados por V7: ACTIVE, REMOVED, SUSPENDED; transición explícita
  y rechazo inmediato conservando el booleano aplicado mediante trigger.
- Etiquetas con ID y unicidad dentro de comunidad; relación con publicación que
  impida asignar etiquetas de otra comunidad. Filtrado en servidor con cursor.

## Límites conocidos

El feed actual construye VBox/ScrollPane y consulta comentarios por tarjeta.
Debe sustituirse por listas virtualizadas y detalle separado antes del cierre
v1; aún no cumple el diseño Hub Académico ni el requisito de evitar N+1.
Comentarios/reportes se cargan completos. Falta idempotencia de comentarios,
control de versión de ediciones y recuperación de borradores por cuenta.
No hay límite de peticiones ni reset manual publicado como procedimiento seguro.
Administración lista completa de miembros y etiquetas: pendiente limitar/paginar
antes de un piloto grande. El filtro se conserva al paginar/actualizar/publicar;
volver desde comentarios puede reiniciar el filtro en el prototipo actual.
Nada de esto se declara implementado porque figure en este plan.

La prueba en otra computadora y HTTPS son bloqueos externos de fase 5; no se
expone backend ni PostgreSQL, no se cambian firewall/red y no se contratan servicios.
