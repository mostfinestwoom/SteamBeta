# 4A: perfil y actividad visible

V9 amplía account_profile existente con descripción (0–300 caracteres) y version.
Alias 2–60; universidad y carrera declaradas opcionales, hasta 120 cada una.
Texto plano; declarar datos nunca concede verificación ni matrícula.
No se reconstruyen membresías/estados de V7. Sin dependencias nuevas.

## API

- GET /api/account sigue devolviendo los cinco campos existentes (compatibilidad).
- GET /api/account/profile devuelve perfil propio ampliado y version.
- PUT /api/account/profile recibe alias, description, declaredUniversity,
  declaredCareer y version. El editor procede exclusivamente de la sesión.
- GET /api/profiles/{accountId} devuelve accountId estable, alias, description,
  universidad/carrera declaradas e institutionalIdentityVerified=false.
- GET /api/profiles/{accountId}/activity admite limit (1–50), beforeTime y beforeId;
  devuelve items y cursor. Incluye publicaciones/comentarios de un nivel.

Toda ruta requiere sesión; PUT requiere CSRF. Perfil ajeno requiere al menos una
comunidad activa compartida con membresías activas. Falta de acceso devuelve 404
sin confirmar si existe la persona. El perfil público no incluye versión,
login, correo, identificadores académicos, roles, inventario ni calificaciones.
Un usuario puede escribir datos personales en su propio texto libre; el servidor
no completa esos campos con credenciales o información institucional privada.

La actividad filtra en PostgreSQL las comunidades accesibles al espectador antes
de ordenar/limitar. Excluye publicaciones ocultas/eliminadas y comentarios
ocultos/eliminados o bajo padres no visibles. Orden fecha e ID descendente.
No devuelve totales de contenido privado. Un cambio de membresía se comprueba
en la petición siguiente. Editar no cambia la fecha de actividad del contenido.

PUT usa versión optimista; solo una escritura de dos basadas en la misma versión
prospera, la otra responde 409 stale_profile. Una validación fallida no incrementa
versión. La actualización no cambia student, enrollment ni access_account.

## Revisión visual diferida (no ejecutada por las pruebas automáticas)

1. Cerrar/reabrir JavaFX actualizado y entrar con una cuenta QA.
2. Mi perfil: cambiar alias, descripción y datos declarados. Guardar y volver
   a entrar; comprobar persistencia y aviso de datos no verificados.
3. Probar alias de un carácter y descripción de 301: deben rechazarse.
4. Desde una publicación de otra cuenta de la comunidad, Perfil del autor:
   comprobar campos mínimos y actividad. No deben aparecer comunidades ajenas.
5. Mantener dos sesiones de la misma cuenta con el perfil abierto; guardar en
   una y luego en otra: la segunda debe pedir recargar, sin sobrescribir.
6. Ocultar/borrar una publicación o comentario y recargar actividad; no aparece.
7. Retirar/suspender la membresía compartida y volver a consultar el perfil:
   debe rechazarse y abandonar la pantalla, sin mantener datos operativos.

Entrar al cliente: start-client.ps1. Backend: start-local.ps1 -Mode Normal.
Cerrar sesión y ventana termina cliente; Ctrl+C detiene backend. No ejecutar
Migration otra vez en una base donde V9 ya está aplicada. En otra instalación,
revisar historial/respaldo antes de aplicar solo las migraciones pendientes.

La vista de actividad es paginada y conserva hasta 50 tarjetas. Sigue siendo
VBox/ScrollPane: no se declara virtualizada ni se da por resuelto N+1 del feed.
Esas tareas pertenecen a 4C. Reportes paginados y conservación pertenecen a 4B.
