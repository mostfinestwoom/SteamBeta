# Votos y búsqueda — fase 3

Migración V8 nueva, sin cambios a V1–V7. Revisar historial y guardar respaldo
antes de ejecutar start-local.ps1 -Mode Migration. Luego iniciar Normal y abrir
JavaFX actualizado. No ejecutar dos backend en 8080. La sesión se pierde al
reiniciar servidor; los votos quedan en PostgreSQL.

## Reglas

Votar expresa utilidad de la publicación, sin calificación ni reputación.
Puntuación = positivos menos negativos, puede ser negativa. Pulsar de nuevo el
voto seleccionado lo retira; el contrario lo cambia. No se vota contenido
propio, oculto o borrado. Miembros retirados/suspendidos no operan, aunque sus
votos permanecen. Los negativos nunca ocultan automáticamente contenido.
Solo se publica puntuación y voto propio; los participantes no pueden consultar
quién votó. La identidad proviene de la sesión, no del cuerpo de la petición.

Buscar consulta título y cuerpo visible dentro de la comunidad, excluyendo
comentarios. Texto vacío significa sin búsqueda. Máximo 200 caracteres Unicode.
Se ignoran mayúsculas; los acentos se distinguen. Se usa strpos parametrizado:
% y _ son literales. Sin extensiones, dependencias ni servicio externo.
Texto y etiqueta se combinan con AND. La escritura espera 350 ms; los resultados
anteriores se descartan al cambiar consulta, comunidad o sesión.

Recientes ordena fecha de creación e ID descendentes; editar no cambia esa fecha.
Puntuación ordena puntuación, fecha e ID descendentes. No es una instantánea:
los votos nuevos pueden mover publicaciones entre páginas y provocar omisiones
o repeticiones al continuar. Actualizar vuelve al inicio con datos actuales.
El feed conserva hasta 50 tarjetas; al cargar más retira las primeras. La
virtualización completa y el detalle separado siguen pendientes del rediseño.

## API

Dentro de /api/communities/{communityId}:

- PUT /posts/{postId}/vote con {"value":1} o {"value":-1} establece el voto.
- DELETE /posts/{postId}/vote lo retira idempotentemente.
- Ambas devuelven {"score":…,"myVote":…}; myVote es -1, 0 o 1.
- GET /posts añade query, order=recent|score y tagId opcional.
- Cursor: beforeTime y beforeId; por puntuación requiere además beforeScore.
  La respuesta añade nextBeforeScore, score y myVote. Límite 1–50.

CSRF obligatorio en escrituras. PK post/cuenta evita duplicados; el bloqueo de
publicación serializa votos concurrentes con borrado/ocultación. La puntuación
se deriva de filas de voto, sin contador que pueda desincronizarse.
La tabla de votos no tiene acceso directo para el runtime. Una pérdida de
acceso detectada por 404 abandona la conversación y recarga comunidades.

## Prueba visual diferida

1. Crear una publicación [QA FASE3] con Ana. Entrar como Luis en la misma comunidad.
2. Pulsar Útil: sube puntuación y queda seleccionado. Repetir: retira el voto.
3. Pulsar Menos útil: puntuación negativa. Pulsar Útil: pasa de -1 a +1.
4. Volver a entrar: voto propio y puntuación persisten; Ana no puede votarse.
5. Buscar parte del título o cuerpo, luego combinar con etiqueta. Probar % y _
   para comprobar que no muestran todo como si fueran comodines.
6. Cambiar orden y cargar páginas. Votar desde otra cuenta y actualizar para
   observar que el orden por puntuación es dinámico.
7. Suspender/retirar una membresía desde ADMIN y operar con su sesión aún abierta:
   debe retirarse la conversación y mostrarse el aviso de falta de disponibilidad.
8. Ocultar una publicación: no aparece al buscar y ya no admite cambios de voto.
9. Desconectar backend durante un voto; reintentar el mismo botón. Debe reconciliar
   con el estado del servidor sin duplicar votos. No se promete orden de llegada
   entre intenciones diferentes enviadas desde varias ventanas.

Estos pasos no se declaran realizados por ejecutar pruebas API. Registrar
resultados en COMMUNITY-V1-STATUS. Antes de distribución: revisión visual completa
de fases 1–4. Sin reputación, notificaciones, mensajes privados ni IA.
