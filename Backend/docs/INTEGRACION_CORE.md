# Integración con CORE

Actualizado con las respuestas de CORE del 10/11/2026 y del 18/11/2026 (fase 3: integración).
Separa lo confirmado, lo que falta implementar en este módulo y lo que todavía está pendiente.

## Confirmado por CORE

### Ruteo

| Tema | Acuerdo |
| --- | --- |
| Gateway | `https://core-api-production-e458.up.railway.app/api/v1/academic/*` |
| Destino | `ACADEMIC_SERVICE_URL` = `https://desarrolloaplicacionesiibackend-production.up.railway.app` (se la enviamos). |
| Reescritura | CORE **no** reescribe a `/api/`. Reenvía `/api/v1/academic/{resto}` a `/api/v1/{resto}`. Ejemplo: `/api/v1/academic/academica/carreras` llega como `/api/v1/academica/carreras`. |
| Endpoints | No se habilitan uno por uno: CORE reenvía todo lo que esté bajo el prefijo, con cualquier método, si trae un JWT válido. La autorización de cada operación es nuestra. |
| `/api/auth/*` | Para no exponerlo, basta con no moverlo a `/api/v1/`. |
| Health y OpenAPI | CORE no los consulta; no hace falta `/docs-json`. |
| Errores | El gateway devuelve nuestro status y body sin cambios. Timeout de 10 s. Tras 5 fallas de conexión seguidas corta 30 s con `503 GATEWAY_CIRCUIT_OPEN`. |
| Correlación | Hay que propagar el `X-Correlation-Id` recibido. |
| CORS | El navegador habla con CORE: nuestro backend no necesita CORS para el gateway. Si tenemos front propio, CORE agrega su origen a `CORS_ORIGINS`. |
| `X-Service-Name` | No se usa. El servicio que llama se identifica con el claim `service` del token de servicio. |

### JWT

| Campo | Valor |
| --- | --- |
| JWKS | `https://core-api-production-e458.up.railway.app/.well-known/jwks.json` |
| `iss` | `https://core-api-production-e458.up.railway.app` |
| `aud` | `uadenet` (el mismo para todos los módulos) |
| Algoritmo | RS256 |
| `kid` | Tomar la clave por el `kid` del token. Sin rotación automática; ante un `kid` desconocido, releer el JWKS. |
| Claims extra | `roles`, `careerIds`, `planIds`; en tokens de servicio, `service`. |

**Firma del gateway.** Como nuestro backend está expuesto públicamente en Railway, hay que
validar `X-Core-Signature`: HMAC-SHA256 en hexadecimal de estas líneas unidas por `\n`, sin
salto final:

```text
MÉTODO
ruta de destino (sin query)
X-User-Id
X-Correlation-Id
X-Core-Timestamp
```

El secreto va en `CORE_GATEWAY_SIGNATURE_SECRET`. `X-Core-Timestamp` viene en milisegundos
desde epoch; CORE no fija tolerancia y recomienda rechazar más de 5 minutos. La ruta es la que
recibimos nosotros, sin query (por ejemplo `/api/v1/academica/carreras`). Se compara en
tiempo constante.

Los claims: permisos en `permissions` (array), roles en `roles`; también llegan en
`X-User-Permissions` y `X-User-Roles`. El `sub` de personas es el `userId` de CORE (UUID), el
mismo que usan Backoffice, Alumnos y Docencia: es nuestro `alumnoId` y `docenteId`.

### Token de servicio

`POST https://core-api-production-e458.up.railway.app/internal/v1/service-auth/token` con JSON
`{ "clientId": "academic-service", "clientSecret": "..." }`. Responde
`{ "accessToken", "expiresIn": 900, "tokenType": "Bearer" }` (camelCase). Dura 15 minutos;
se renueva un minuto antes. El token trae `service: "academic"`, `sub: "service:academic"` y
los permisos `events:publish`, `webhooks:manage`, `backoffice:read`, `backoffice:people:read`.

### RabbitMQ

URL `amqp://academic:<contraseña>@<host>:<puerto>/uadenet` en `RABBITMQ_URL` (vhost `uadenet`,
usuario `academic`, sin TLS). El usuario sólo lee las colas `academic.*`: no puede publicar ni
declarar colas, exchanges o bindings (RabbitMQ cierra el canal). Un `nack` no activa reintentos
de CORE y con requeue el mensaje vuelve enseguida: los consumidores siempre hacen ack y guardan
el fallido en `eventos_recibidos` (columnas `payload` y `error`) para reprocesarlo.

### Envelope

Todos obligatorios salvo `causationId`: `specVersion` ("1.0"), `eventId` (UUID), `eventType`
(= routing key), `source`, `occurredAt` (ISO-8601), `subject`, `correlationId` (UUID),
`causationId` (UUID o null), `actor` (`{ type: user|service|system, id }`) y `data`.

### Publicación

Por HTTP, no al exchange: `POST /internal/v1/events` con el token de `academic-service` y el
envelope completo; `source` = `academic`. Responde 202. El mismo `eventId` con el mismo
contenido no se duplica; con contenido distinto responde 409. Obligatorios en `data`:

- `academic.exam-scheduled.v1`: `examId`, `subjectId`, `startAt`, `endAt`, `siteId`, `locationId`.
- `academic.term-defined.v1`: `termId`, `startDate`, `endDate`.
- `academic.course-result.published.v1` (I-03, **pendiente de catálogo**). Uno por inscripción.
  - Requeridos: `courseId`, `subjectId`, `termId`, `periodId` (= `termId`), `studentId`,
    `enrollmentId`, `status`, `finalGrade`, `passed`, `resultDate` (AAAA-MM-DD) y `teachers`
    (`[{ teacherId, role }]`, `role` = `TITULAR`|`ADJUNTO`|`AUXILIAR`, lista vacía si no hay).
  - `status` es el estado actual de la inscripción. `APROBADO`, `DESAPROBADO` y `LIBRE` son
    resultados; `BAJA` es abandono. Cualquier otro valor (`REGULAR`, `INSCRIPTO`, `CURSANDO`) significa
    que el resultado anterior dejó de valer (rectificación o reinscripción) y hay que sacarlo del cálculo.
  - `finalGrade` lleva número sólo en `APROBADO`/`DESAPROBADO`; en los demás estados es `null`.
    `resultDate` es la fecha registrada o, si no hay, la del cambio.
  - Opcionales: `careerId` y `planId` (de la asignatura), `siteId` (UUID de Backoffice o `null`),
    `courseCode`, `subjectCode`, `subjectName`, `academicSiteId` (sede local) y `siteName`.
  - Todos los ids viajan como texto. `subject` = `course/{cursoId}/student/{alumnoId}`.
  - Se publica cuando cambia el estado, la nota o la fecha de una inscripción, y el estado anterior
    o el nuevo es `APROBADO`, `DESAPROBADO`, `LIBRE` o `BAJA`. Repetir el mismo cambio no publica.
    Puntos de disparo: `PUT …/inscripciones/{alumnoId}`, `PUT …/notas/{alumnoId}` y la reinscripción
    después de una `BAJA`.

Se pueden sumar campos: CORE los distribuye sin cambios. Ante un 400, 404, 409 o 422 el evento
queda `RECHAZADO` sin reintentos; ante 401, 403, 408, 429, 5xx o error de red se reintenta (hasta
50 veces) y se frena la cola para no desordenar.

### Rutas internas para otros módulos (Backoffice y Analítica)

Backoffice y Analítica llaman directo a `/internal/v1/**`, sin gateway ni `X-Core-Signature`.
Se valida el JWT como siempre y además que el claim `service` sea exactamente uno de
`CORE_INTERNAL_ALLOWED_SERVICES` (por defecto `backoffice,analytics`). El token de Backoffice
trae `service: "backoffice"` (`sub: "service:backoffice"`, `clientId: "backoffice-service"`); el
de Analítica, `service: "analytics"` según el seed de CORE. El `clientId` no sirve como valor.
Los tokens de personas no traen `service`. Rutas y respuestas: `INTEGRACION_BACKOFFICE.md`,
"Rutas internas que exponemos".

### Permisos

- Escritura administrativa: rol `ACADEMIC_ADMIN` y permiso `academic:manage` (ya existen).
  No se crean `academic:read` ni `academic:write`.
- `STUDENT` y `TEACHER` no traen permisos académicos. Se autorizan por el claim `roles`
  (o `X-User-Roles`) y validando la propiedad del recurso: el alumno es el mismo `sub`, el
  docente dicta ese curso.

### Service account `academic-service`

Ya tiene `events:publish`, `webhooks:manage` y `backoffice:read`.

### Eventos

| Evento | Dirección | Cola o detalle |
| --- | --- | --- |
| `teacher.attendance.recorded.v1` | Recibimos y archivamos, no aplicamos (I-02) | `academic.teacher-events.v1` (ya existe; usa `teacher.#`, filtrar por routing key). |
| `teacher.exam-result.published.v1` | Recibimos y archivamos, no aplicamos (I-02) | `academic.teacher-events.v1`. |
| `backoffice.location.upserted.v1` | Consumimos | `academic.locations.v1` (creada por CORE). Implementado; ver `INTEGRACION_BACKOFFICE.md`. |
| `academic.exam-scheduled.v1` | Publicamos | En el catálogo; `source` = `academic`. |
| `academic.term-defined.v1` | Publicamos | En el catálogo; `source` = `academic`. |
| `academic.course-result.published.v1` | Publicamos | **Pendiente de catálogo** (I-03, pedido a CORE); `source` = `academic`. M9 es el único productor: Docencia informa el resultado por `PUT` y no publica `teacher.course-result-published.v1`. |

Se consume con ack manual y deduplicando por `eventId`. No se declaran colas ni bindings
desde el código. No hace falta la cola `academic.regularity.v1` que habíamos propuesto.

## Estado de este módulo

| Área | Estado |
| --- | --- |
| Sincronización con Backoffice | **Implementada** detrás de `BACKOFFICE_ENABLED`. |
| Consumo de `backoffice.location.upserted.v1` | **Implementado** detrás de `BACKOFFICE_EVENTS_ENABLED`, con inbox `eventos_recibidos`. Usa `data.type`: un espacio nuevo que no es aula se ignora; un aula nueva dispara una sincronización completa. |
| Token de servicio | **Implementado** con el endpoint confirmado (JSON camelCase). `CORE_SERVICE_TOKEN` fijo sigue disponible para pruebas. |
| Prefijo `/api/v1/*` | **Implementado.** `/api/v1/academica`, `/api/v1/planificacion` y `/api/v1/regularidad`. `/api/auth/*` queda fuera. |
| Validación de JWT | **Implementada** para todo Bearer: RS256 por `kid` contra el JWKS, `iss` y `aud=uadenet`. Sin Bearer sigue valiendo la sesión local del frontend propio. |
| Firma del gateway | **Implementada** (`X-Core-Signature`, tolerancia `CORE_GATEWAY_SIGNATURE_TOLERANCE`, 5 min). Se activa al cargar `CORE_GATEWAY_SIGNATURE_SECRET`. Acepta timestamp en segundos, milisegundos o ISO-8601. |
| Autorización por rol y propiedad | **Implementada.** Ver la tabla de permisos más abajo. |
| Propagación de `X-Correlation-Id` | **Implementada:** se toma o genera, vuelve en toda respuesta, aparece en los logs y viaja en las llamadas a Backoffice. |
| Rutas `/internal/v1/**` | **Implementadas (sólo GET):** `carreras`, `carreras/con-ultimo-plan-activo`, `carreras/{id}/planes`, `planes/{id}/asignaturas`, `periodos`, `sedes`, `cursos?periodoId=`, `cursos/{id}` y `resultados-cursada?periodoId=&cursoId=`. Sólo `service=backoffice` y `service=analytics` (`CORE_INTERNAL_ALLOWED_SERVICES`; I-16). |
| Servicio de Docencia (G2) | **Implementado (I-14, I-22):** el token de servicio de G2 (claim `service` en `CORE_DOCENCIA_SERVICES`, por defecto `teacher`) entra sólo por el gateway. Lee catálogos, `cursos/{id}` (docentes, alumnos, notas) y `docentes/{docenteId}/cursos`, y carga el resultado final con los dos `PUT` (por inscripción, sólo `REGULAR`, `LIBRE`, `APROBADO` o `DESAPROBADO`; otro estado responde 400). No puede hacer nada administrativo, ni editar la regularidad, ni usar `/internal/v1`. |
| `academic.course-result.published.v1` | **Implementado** detrás de `CORE_EVENTS_PUBLISH_ENABLED` y `CORE_COURSE_RESULT_EVENTS_ENABLED` (I-03): cuando cambia un resultado (incluye `LIBRE`, `BAJA`, rectificaciones y reinscripciones), se guarda en el outbox en la misma transacción (evento de dominio `CambioResultadoCursada`, listener `BEFORE_COMMIT`). Repetir el mismo `PUT` no lo republica. Falta que CORE lo agregue al catálogo. Backfill: `GET /internal/v1/resultados-cursada?periodId=&courseId=&cursor=&limit=` → `{ items, nextCursor }`, con cada item en el mismo formato que el `data` del evento. |
| Errores de ruta | 404 de ruta inexistente → `ROUTE_NOT_FOUND`; id inexistente → `RESOURCE_NOT_FOUND`; 405 → `METHOD_NOT_ALLOWED`; 415 → `UNSUPPORTED_MEDIA_TYPE` (G5-9). |
| Eventos `teacher.*` | **Consumo implementado** detrás de `TEACHER_EVENTS_ENABLED`: filtra `teacher.attendance.recorded.v1` y `teacher.exam-result.published.v1`, deduplica y guarda el mensaje completo en `eventos_recibidos.payload`, sólo como registro. **No se aplican, por decisión (I-02, 02/12):** M9 no guarda asistencias ni notas de exámenes. Sólo guarda el resultado de la cursada (estado, `notaFinal` y `fechaResultado`), que Docencia informa por `PUT` (I-14 e I-22). M9 define las condiciones para regularizar (`GET /regularidad/cursos/{id}`); Docencia las evalúa con sus asistencias y notas e informa `REGULAR`, `LIBRE`, `APROBADO` o `DESAPROBADO`. |
| `academic.term-defined.v1` | **Implementado** detrás de `CORE_EVENTS_PUBLISH_ENABLED`: al crear un período se guarda en el outbox `eventos_publicados` y se envía a CORE cada 15 s, con reintentos. `termId` es el id del período. |
| `academic.exam-scheduled.v1` | **Implementado** detrás de `CORE_EVENTS_PUBLISH_ENABLED`: al crear una asignación de aula con `tipo: "EXAMEN"`. `examId` = id de la asignación, `subjectId` = id de la asignatura, `startAt`/`endAt` en ISO-8601 con hora de Argentina, `siteId`/`locationId` = UUID de Backoffice. Suma `subjectCode`, `subjectName`, `locationName`, `studentCount` y, si la fecha cae en un turno, `examTermId` y `examTermName`. Con la publicación activa, un examen en un aula sin ids de Backoffice se rechaza (400). |
| Analítica (legado) | El publicador Rabbit propio no cumple el contrato y no puede usarse con el RabbitMQ de CORE. Reemplazado por `academic.course-result.published.v1`. |
| Frontend | Usa `/api/v1/**` y sigue llamando directo al backend con sesión local hasta tener el login de CORE. |

## Permisos por ruta

| Ruta | Quién |
| --- | --- |
| `GET /api/v1/academica/**`, `periodos`, `turnos-examen`, `cursos` (listado), `sedes/**`, agendas, `GET /api/v1/regularidad/cursos/{id}` | Administración, `STUDENT`, `TEACHER` y el servicio de Docencia. |
| `GET cursos/{id}`, `/docentes`, `/alumnos`, `/notas` | Administración, el docente asignado al curso o el servicio de Docencia. |
| `POST`, `PUT` y `DELETE cursos/{id}/docentes[/{docenteId}]` | Sólo administración. Docente, servicio de Docencia y alumno: 403. |
| `PUT cursos/{id}/notas/{alumnoId}`, `PUT cursos/{id}/inscripciones/{alumnoId}` | Administración, el docente asignado al curso o el servicio de Docencia (claim `service` en `CORE_DOCENCIA_SERVICES`; I-14, I-22). |
| `PUT /api/v1/regularidad/cursos/{id}` | Administración o el docente asignado al curso. |
| `GET cursos/{id}/notas/{alumnoId}` | Administración, el docente del curso, el propio alumno o el servicio de Docencia. |
| `GET docentes/{docenteId}/cursos?periodoId=` | Administración, el propio docente (`TEACHER` con `sub` = `docenteId`) o el servicio de Docencia (I-14). |
| `GET alumnos/{alumnoId}/inscripciones` | Administración o el propio alumno (`sub`). |
| `POST cursos/{id}/inscripciones` | Administración, o un `STUDENT` con `alumnoId` igual a su `sub`. |
| Todo lo demás bajo `/api/v1/**` | Administración: `ACADEMIC_ADMIN`, `academic:manage` o el `ADMINISTRATIVO` local. |
| `GET /internal/v1/**` | Sólo tokens de servicio con claim `service` en `CORE_INTERNAL_ALLOWED_SERVICES` (por defecto `backoffice` y `analytics`; si la lista está vacía, ninguno). Personas y sesión local: 403. |

Un docente "dicta" un curso cuando su `sub` figura como `docenteId` en `curso_docentes`.
Los tokens de servicio que llaman a `/api/v1/**` tienen que pasar por el gateway
(`https://core-api-production-e458.up.railway.app/api/v1/academic/...`). Con
`CORE_GATEWAY_SIGNATURE_SECRET` cargado, una llamada directa responde 401 con code
`INVALID_GATEWAY_SIGNATURE` y un detail que indica llamar por el gateway. Ese 401 no es un token
vencido (que responde code `UNAUTHORIZED`): el cliente no debe descartar su token.

## Variables de entorno (Railway)

| Variable | Valor |
| --- | --- |
| `CORE_SERVICE_CLIENT_SECRET` | Secreto de `academic-service` (privado). |
| `CORE_GATEWAY_SIGNATURE_SECRET` | Secreto de `X-Core-Signature` (privado). |
| `RABBITMQ_URL` | `amqp://academic:<contraseña>@<host>:<puerto>/uadenet` (privado). |
| `BACKOFFICE_ENABLED` | `true` |
| `BACKOFFICE_EVENTS_ENABLED` | `true` |
| `TEACHER_EVENTS_ENABLED` | `true` |
| `CORE_EVENTS_PUBLISH_ENABLED` | `true` |
| `LOG_FORMAT` | `json` (logs filtrables en Railway; ver "Logs" en el README del backend) |
| `CORE_COURSE_RESULT_EVENTS_ENABLED` | `false` hasta que CORE confirme `academic.course-result.published.v1` en el catálogo; después `true` (I-03). |

`CORE_DOCENCIA_SERVICES` (claim `service` del servicio de Docencia) vale `teacher` por defecto,
que es el claim real del token de G2: no hace falta cargarla salvo que cambie.

El resto (URLs de CORE, `CORE_SERVICE_CLIENT_ID`, `CORE_INTERNAL_ALLOWED_SERVICES`) ya tiene el
valor correcto por defecto. `CORE_INTERNAL_ALLOWED_SERVICES` vale `backoffice,analytics`: si está
fijada en Railway, borrarla o ponerla en ese valor. Vacía no deja entrar a ningún servicio y lo avisa
con un WARN al arrancar (W-15). Antes del primer despliegue, correr
`docker/migrations/09-eventos-core.sql` y `10-asignacion-tipo.sql` si la base no usa
`DDL_AUTO=update`.

Los consumidores y la publicación se activan sólo en Railway: las colas son compartidas, así
que una instancia local consumiría mensajes destinados a producción.

## Siguiente paso

1. Acordar con Docencia el `data` de sus eventos y aplicarlos (asistencia y notas).
2. Migrar el frontend al login de CORE y al gateway (pasarle a CORE el origen real del front).
3. I-14/I-22: que G2 llame por el gateway con su token `teacher` y deje de publicar su propio
   evento de resultado; que G1 lea estado y nota de M9 en lugar de `/results` de M2.
4. I-03: que CORE agregue `academic.course-result.published.v1` al catálogo para prender
   `CORE_COURSE_RESULT_EVENTS_ENABLED`.
5. I-16: que G7 confirme que su token trae `service: "analytics"` y que los shapes de las rutas
   internas le sirven.

## Cómo pedir endpoints de otros módulos

Primero se pide el contrato al equipo dueño del dato y después se coordina con CORE el
acceso por gateway o por token de servicio. El pedido debe incluir: módulo y contacto,
caso de uso, método y ruta, request y response con ejemplos, errores, filtros y
paginación, identidad usada (usuario del portal o service account), permisos mínimos,
ambientes, timeout e idempotencia, y OpenAPI o JSON Schema.
