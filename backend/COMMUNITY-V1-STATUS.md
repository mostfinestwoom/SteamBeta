# SteamBeta Comunidad v1 — seguimiento único

Actualizado: 2026-11-18. Esta es la fuente vigente para el cierre de las cinco
fases. REPLICA-STATE conserva historia; las guías contienen instrucciones, no
evidencia de aceptación. El alcance futuro incluye votos autorizados en fase 3.

| Fase | Estado confirmado | Criterio de cierre pendiente |
| --- | --- | --- |
| 1 Estabilización | Registro, sesiones, CSRF, publicaciones, comentarios, reportes y ocultación implementados; regresiones API | Aceptación visual completa de conversación, paginación, errores, cambio de cuenta y moderación |
| 2 Organización | Community/Membership existen; roles locales y reglas persistidos | Administración API/UI, último administrador, estados de membresía, etiquetas/filtros y vínculo académico mínimo útil |
| 3 Descubrimiento | Feed reciente con cursor | Votos idempotentes/concurrentes, búsqueda y orden por puntuación, UI y privacidad |
| 4 Moderación operativa | Perfil propio mínimo; reportes y auditoría; ocultar/resolver atómico | Perfil público/edición, actividad filtrada, suspensiones, reportes paginados, versiones y conservación |
| 5 Distribución | Maven, scripts Windows, DPAPI y propuesta remota documentados | Instalador Windows, recuperación de acceso, límites, restauración actual, HTTPS privado y prueba en otra computadora |

Ninguna fase se declara cerrada. No se introduce fase 2 en este lote mientras
se cierra la aceptación del recorrido existente. Su preparación independiente
está descrita abajo sin nuevas tablas ni endpoints especulativos.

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

## Preparación de fase 2 y decisiones pendientes de implementación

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
- Estados propuestos: ACTIVE, REMOVED, SUSPENDED; transición explícita y rechazo
  inmediato en cada función SQL. No sustituir el booleano aplicado sin migración.
- Etiquetas con ID y unicidad dentro de comunidad; relación con publicación que
  impida asignar etiquetas de otra comunidad. Filtrado en servidor con cursor.

## Límites conocidos

El feed actual construye VBox/ScrollPane y consulta comentarios por tarjeta.
Debe sustituirse por listas virtualizadas y detalle separado antes del cierre
v1; aún no cumple el diseño Hub Académico ni el requisito de evitar N+1.
Comentarios/reportes se cargan completos. Falta idempotencia de comentarios,
control de versión de ediciones y recuperación de borradores por cuenta.
No hay límite de peticiones ni reset manual publicado como procedimiento seguro.
Nada de esto se declara implementado porque figure en este plan.

La prueba en otra computadora y HTTPS son bloqueos externos de fase 5; no se
expone backend ni PostgreSQL, no se cambian firewall/red y no se contratan servicios.
