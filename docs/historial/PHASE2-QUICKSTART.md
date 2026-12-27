# Administración y etiquetas — prueba diferida

No es necesario realizar esta comprobación manual para continuar implementando
las fases siguientes. Registrar el resultado cuando el usuario la realice.
El seguimiento vigente está en COMMUNITY-V1-STATUS.md.

## Instalación nueva u otra computadora

Seguir TEAM-EXPRESS para JDK 21, PostgreSQL, roles, credenciales, Migration y
Normal. Revisar historial/backup antes de migrar una base con datos. V7 añade
estructuras nuevas, no reescribe V1–V6. Nunca usar repair, clean o drop para
evitar un error de migración.

El equipo designa el primer administrador del espacio sistemas-piloto con el
script local y credenciales migradoras separadas del runtime:

```powershell
.\backend\scripts\add-pilot-members.ps1 -Login @('miembro1','miembro2') -AdminLogin @('administrador')
```

Los tres identificadores deben existir. Reemplazar por cuentas de prueba de esa
base. Este script no crea cuentas ni expone un permiso de administración global.
Conserva roles ADMIN al repetirlo, incluso al solicitar MODERATOR.
El equipo crea las comunidades; no hay creación libre en el cliente.

## Prueba en la máquina del desarrollador

Se preparó una cuenta separada qa.pilot.admin para no alterar los roles de Ana,
Luis ni la moderadora de QA A/B. Su contraseña está cifrada fuera del repositorio.
Copiarla sin imprimirla:

```powershell
.\backend\scripts\qa-credentials.ps1 -CopyPasswordFor qa.pilot.admin
```

1. Abrir JavaFX actualizado con start-client.ps1 y entrar como qa.pilot.admin.
2. Abrir Piloto de Sistemas y pulsar Administrar comunidad.
3. Cambiar descripción/reglas y guardar. Volver a entrar al espacio y comprobar
   que los cambios persisten. No modificar publicaciones reales para este ensayo.
4. Crear la etiqueta [QA] Programación. Usar una cuenta miembro para publicar
   una pregunta [QA] con el filtro de esa etiqueta seleccionado. Comprobar que
   aparece bajo ese filtro y que las publicaciones sin etiqueta quedan fuera.
5. Desde el autor, Etiquetar permite reemplazar por una etiqueta o Sin etiquetas.
6. Como administrador retirar la etiqueta desmarcando Disponible. Debe dejar de
   ofrecerse para nuevas publicaciones; sus asociaciones se conservan.
7. Seleccionar un miembro de prueba, cambiar estado a REMOVED y guardar. Con su
   sesión todavía abierta, recargar: el servidor debe rechazar el acceso. Volver
   a activar desde administración. SUSPENDED produce la misma revocación inmediata
   y conserva el motivo semántico de suspensión para la fase 4.
8. Intentar convertir al único administrador en miembro: debe aparecer el aviso
   de que hace falta otro administrador. No se pierde la administración.
9. Para concurrencia manual: dos ventanas administrativas cargan la misma
   versión. Guardar reglas en una y después en otra: la segunda muestra conflicto
   y debe volver a cargar. Los datos no se sobrescriben silenciosamente.

El contexto académico es opcional: se puede dejar vacío y toda la comunidad
funciona. Si el equipo dispone de un offering local autorizado, introducir su
UUID en Vínculo académico. Se muestra asignatura/período/grupo; no se consulta
una universidad ni se concede matrícula. No usar nombres como identificadores.
La edición del vínculo corresponde al equipo administrador, no a un miembro.

## Arranque/parada

Desde la raíz, start-local.ps1 -Mode Normal permanece ejecutándose en una
terminal; start-client.ps1 abre JavaFX en otra. Una sola instancia de backend en
8080. Al cambiar código, cerrar cliente y reiniciar backend; se pierden las
sesiones en memoria y se requiere nuevo acceso. Ctrl+C detiene el backend;
cerrar sesión y la ventana termina el cliente.

No compartir DPAPI ni contraseñas PostgreSQL con participantes. En otra máquina
cada persona crea credenciales propias. HTTPS, instalador y prueba compartida
remota pertenecen a fase 5 y siguen sin desplegarse.

## Limitaciones

Administración y formularios nuevos no cuentan aún con aceptación visual. La
lista de miembros y etiquetas de administración es apropiada para el piloto
pequeño; debe paginarse antes de uso a gran escala. El feed conserva el prototipo
no virtualizado; rediseño y optimización siguen en el seguimiento. Retiro y
suspensión no eliminan cuentas ni historial. Aún no hay motivo/auditoría de
suspensión en la UI; la operación completa de moderación es trabajo de fase 4.
