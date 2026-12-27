# Fase 4B — moderación operativa

## Alcance y arranque

Se conservan las migraciones V1–V9, estados V7 y sesiones/CSRF existentes.
V10 es aditiva. En este lote no se aplica sobre steam_academico:
antes de actualizar esa base se requiere comprobar datos, respaldo y recuperación.
Las verificaciones de desarrollo usan exclusivamente PostgreSQL desechable.
El locale de steam_academico para búsquedas Unicode queda pendiente; no se cambia.
La regresión previa de UI-REGRESSION.md fue aceptada con sus límites de evidencia.
No hay aprobación visual nativa de esta entrega por ejecutar TestFX.

## Contrato de reportes

GET /api/communities/{communityId}/moderation/reports conserva la lista antigua.
Con page=true devuelve items, hasMore, nextTime y nextId. Parámetros: status
(OPEN por defecto, RESOLVED o DISMISSED), beforeTime y beforeId juntos, limit
10 por defecto y máximo 50. Orden created_at DESC, id DESC. El cursor se toma
del último elemento devuelto. Cambiar estado reinicia la paginación. No se
promete una instantánea: una resolución concurrente mueve filas entre estados.

La autorización comunitaria se aplica antes de filtrar/paginar; adivinar IDs no
concede acceso. Solo ADMIN/MODERATOR activos de esa comunidad ven reportes,
reportantes y motivos. Ser autor o miembro no concede acceso a la bandeja.
La identidad del actor procede de la sesión, no del cuerpo enviado.

La resolución bloquea el reporte. El mismo actor repitiendo la misma acción y
nota normalizada recibe éxito sin nuevas acciones ni registros. Una resolución
incompatible desde otra sesión recibe conflicto y debe actualizar la bandeja.
Ocultar y resolver son atómicos. Si el contenido ya está HIDDEN o DELETED,
se resuelve sin resucitarlo ni registrar otra ocultación; el texto eliminado no
se recupera. Editar continúa sin levantar una ocultación.

## Matriz de suspensiones existente

| Actor activo en la comunidad | Miembro | Moderador | Otro administrador |
| --- | --- | --- | --- |
| MEMBER | No | No | No |
| MODERATOR | No | No | No |
| ADMIN | Suspender/reactivar | Suspender/reactivar | Sí, conservando al menos un ADMIN activo habilitado |

Se utiliza Administración de comunidad y los estados ACTIVE, SUSPENDED y REMOVED.
La sesión puede permanecer abierta, pero la siguiente operación revalida permisos.
No se implementa expulsión remota instantánea por canal push. Un administrador
suspendido necesita otro administrador activo para ser reactivado. La recuperación
extraordinaria por el equipo sigue siendo un procedimiento privado pendiente de
concretar antes del piloto; no hay ascenso global implícito.

## Inventario y política

| Registro actual | Información conservada | Acceso efectivo |
| --- | --- | --- |
| community_report | ID, comunidad, reportante, referencia a post/comentario, motivo, estado, fecha, resolutor, nota y fecha de resolución | SQL runtime sin lectura directa; funciones autorizadas por comunidad |
| community_moderation_event | Actor, comunidad, referencias a contenido/reporte, acción, motivo y fecha | Sin lectura directa del runtime; no se crea una bandeja pública de auditoría |
| community_membership | Cuenta, comunidad, rol, estado y active | Administración comunitaria autorizada; no historial completo de cambios de suspensión |
| post/comment | Autor, fechas y estado; el borrado retira texto y conserva marcador | Lectura filtrada por permisos; ocultación y borrado distintos |

Implementado: no hay purga automática ni TTL; las referencias se conservan con
restricciones, el borrado de texto no elimina las conversaciones ni su auditoría.
Un administrador de PostgreSQL y el propietario de migraciones pueden acceder a
los datos: esa capacidad privilegiada no equivale a permiso del cliente.
Los respaldos también pueden contener motivos, identidades y texto oculto.

Propuesta, pendiente de decisión del equipo: acceso operativo restringido a
moderadores de la comunidad; consultas extraordinarias de auditoría mediante
procedimiento documentado del equipo; plazos por tipo de dato y por respaldo,
tratamiento de solicitudes de supresión, revisión de motivos con información
privada y registro de accesos excepcionales. No se fija ningún plazo definitivo
ni se ejecutan purgas. El historial de suspensiones no se presenta como existente.

## Validación y pendientes

Resultados reales se incorporarán al finalizar las pruebas dirigidas y completas.
Distinguir: backend/API, interacción headless TestFX, y revisión visual nativa.
Pendientes externos a 4B: locale local, volumen, respuesta retrasada, diseño/DPI,
instalador, conservación definitiva y recuperación extraordinaria de accesos.
No se empieza 4C (virtualización, detalle separado, idempotencia de comentarios,
versiones de contenido o borradores) en este lote.

## Reproducción automatizada y recorrido manual

Desde la raíz SteamBeta en PowerShell, con JAVA_HOME en JDK21 y binarios
PostgreSQL18 instalados (sin arrancar el backend local para TestFX):

```powershell
.\mvnw.cmd -Pui-it '-Dit.test=CommunityUiIT#ca_reportStatesPaginationConflictAndRetry' verify
.\mvnw.cmd -Pui-it verify
.\backend\scripts\verify-postgres.ps1
```

Los dos primeros crean y limpian su backend/base propios. El tercero reutiliza
el clúster temporal de la infraestructura backend y lo detiene al terminar.
No usar cuentas reales ni aplicar migraciones locales para estas pruebas.

Después de una actualización local V10 autorizada con respaldo, la revisión
visual se hace con cuentas de prueba del piloto:

1. Entrar como miembro y reportar una publicación ajena.
2. Salir y entrar como moderador de esa comunidad; abrir moderación.
3. Revisar OPEN, pulsar Cargar más reportes cuando esté disponible y comprobar
   que el filtro cambia a RESOLVED/DISMISSED sin conservar filas del anterior.
4. Mantener el mismo reporte abierto en otra sesión moderadora. Resolverlo en
   una; intentar otra decisión en la otra y comprobar aviso y actualización.
5. Comprobar que el miembro ya no ve el contenido ocultado, y que el historial
   muestra estado terminal sin controles de resolución ni cuerpo oculto.
6. Como ADMIN, suspender otra cuenta; en su sesión ya abierta, actualizar y
   comprobar pérdida de acceso. Reactivarla y repetir. Un MODERATOR no obtiene
   controles de membresías. No se permite retirar al último ADMIN activo.

Estos pasos son instrucciones pendientes de aceptación visual nativa, no
resultados observados por haber ejecutado la API o Monocle.

La migración V10 añade índice de cola, metadato resolution_action y restricción
para estados terminales; rellena ese metadato de reportes históricos a partir de
la auditoría existente. Reemplaza las funciones de resolución conservando sus
permisos y crea la función paginada con helpers privados. No reescribe V1–V9.

## Decisiones antes de 4C

- Concretar almacenamiento de borradores (solo memoria o persistencia local),
  caducidad y recuperación por cuenta/comunidad sin fugas de identidad.
- Definir contrato de idempotencia de comentarios y conflicto de versión de
  publicaciones/comentarios; no reutilizar el metadato de resolución de reportes
  como versión general de contenido.
- Acordar navegación feed/detalle y criterios de carga/virtualización. Limitar
  tarjetas no resuelve N+1; habrá que medir consultas y datos retenidos.
- Mantener una revisión visual conjunta antes de distribuir. El ensayo de
  respuesta retrasada, volumen y locale local continúa pendiente.
- Antes del piloto real, decidir conservación, responsables de auditoría y
  recuperación extraordinaria de administradores. Estas decisiones no se dan
  por aprobadas por haber completado la lógica de 4B.

## Evidencia final — 2026-11-23, America/Managua

| Comprobación | Resultado | Evidencia |
| --- | --- | --- |
| Cola, filtros/cursor, privacidad | Correcto API/SQL | PersistenceIT.moderationQueueFiltersBeforeStableCursorPagingAndNeverExposesReportersToMembers |
| Concurrencia y reintentos exactos | Correcto conexiones independientes | concurrentModerationAcceptsOnlyExactRetriesAndAuditsEachTransitionOnce |
| Borrado/ocultación previa y cuerpos redactados | Correcto API/SQL | reportedDeletedAndHiddenContentCanBeResolvedWithoutResurrectionOrDuplicateHideEvents |
| Suspensión, roles, sesión abierta y último admin | Correcto API | suspensionIsAdminOnlyAndImmediatelyRevokesOpenSessionsWhilePreservingLastAdmin; concurrentAdminDemotionsCannotRemoveTheLastAdministrator |
| Fallo final de auditoría revierte ocultación/resolución | Correcto SQL con fallo inyectado en fixture | hideAndResolutionRollBackTogetherWhenFinalAuditFails |
| Páginas10+2, estados, conflicto y recuperación de carga | Correcto UI real headless | CommunityUiIT.ca_reportStatesPaginationConflictAndRetry |
| Regresión completa cliente | Correcto:13 UI y3 unitarias,0 fallos/errores/omisiones | .replica-work/phase4b-ui-full.log; target/failsafe-reports; BUILD SUCCESS14:09:16,13:44min |
| Regresión completa backend | Correcto:32 integración y3 unitarias,0 fallos/errores/omisiones | .replica-work/phase4b-backend-full.log; backend/target/failsafe-reports; BUILD SUCCESS13:52:37,41.686s |
| Cliente sin perfil ui-it | Correcto:3 pruebas,0 omisiones | .replica-work/phase4b-normal.log; BUILD SUCCESS14:09:41 |
| Apariencia, legibilidad, DPI y revisión nativa | Pendiente manual | No acreditados por Monocle |
| Locale y actualización de la base local con datos históricos | Pendiente | Base local sin cambios; migraciones verificadas en bases desechables |

Dirigidas antes de la regresión:5 integración backend (28.423s) y1 UI nueva
(2:06min), ambas aprobadas sin omisiones. Los intentos iniciales bloqueados por
loopback no cuentan como éxito. Se corrigió un CASE PL/pgSQL mal parentizado
antes de aprobar V10; no se debilitaron aserciones ni se sustituyó integración
por mocks. La revisión de código pidió redacción de cuerpos ocultos en historial,
ya incluida y comprobada.

La UI prueba recuperación de carga, expiración y conflicto; la repetición de una
resolución ya confirmada y su ausencia de auditoría duplicada se acreditan mediante
backend/SQL, no como un clic UI con respuesta de resolución artificialmente perdida.
El ensayo general de respuesta retrasada continúa pendiente.

Limpieza:6 clústeres backend propios detenidos y datos eliminados; se conservan
logs y .replica-work/phase4b-backend-cleanup.txt. Entorno UI completo
78b7184a-89a4-463d-b286-4cbad1ec9b72 con cleanup.txt, sin data ni postmaster.pid;
JVM25512 y sus procesos propios ausentes. No quedan postmaster.pid en target/ui-work.
No se pararon servicios existentes ni se tocaron cuentas reales. Los informes y
logs están ignorados por Git.

Criterios de implementación 4B cubiertos: cola paginada/autorizada, resolución
concurrente/idempotente y atómica, operación de suspensiones V7 probada, inventario
y política propuesta documentados. No equivale a aceptación visual ni a aprobación
de plazos de conservación. Antes del piloto siguen pendientes la decisión del
equipo y la actualización local segura. 4C no se inicia en esta entrega.
