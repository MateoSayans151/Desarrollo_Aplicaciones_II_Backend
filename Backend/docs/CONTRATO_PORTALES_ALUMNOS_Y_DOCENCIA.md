# Información de integración para módulos de Alumnos y Docencia

## Alcance

Este documento describe los endpoints y modelos que existen actualmente en Gestión Académica y que pueden servir de referencia a los módulos de Alumnos y Docencia.

Las rutas siguientes son las que implementa directamente este servicio. El gateway institucional puede publicar un prefijo distinto.

Los portales consumen estas rutas por el gateway de CORE con el JWT del usuario. La administración accede a todo; `STUDENT` y `TEACHER` leen los catálogos y sólo sus propios datos (el alumno sus inscripciones y notas, el docente los cursos que dicta). La tabla completa está en `INTEGRACION_CORE.md`, "Permisos por ruta".

## Estado real de la integración

Este contrato distingue deliberadamente entre la API que funciona hoy y la integración
objetivo con CORE:

| Capa | Estado | Contrato vigente |
| --- | --- | --- |
| API de Gestión Académica | Implementada | Rutas `/api/v1/**` con JWT de CORE o sesión local (`JSESSIONID`) del frontend propio. |
| Gateway de CORE | Implementado del lado del módulo | CORE reenvía `/api/v1/academic/{resto}` a `/api/v1/{resto}`; los controladores ya exponen `/api/v1`. |
| JWT de CORE | Implementado | RS256 por `kid`, `iss`, `aud=uadenet`; roles, `permissions` y `service` se mapean a autoridades. Firma `X-Core-Signature` lista para activar con el secreto. |
| Headers `X-User-*` | Parcial | `X-User-Id` entra en la firma del gateway; la identidad se toma del JWT. `X-Correlation-Id` se propaga. |
| Endpoints privados `/internal/v1/**` | Implementados (sólo GET) | `carreras`, `carreras/con-ultimo-plan-activo`, `carreras/{id}/planes`, `planes/{id}/asignaturas`, `periodos`, `sedes`, `cursos`, `cursos/{id}`, `resultados-cursada`; sólo tokens de servicio `backoffice` y `analytics` (I-16). |
| Backoffice | Implementado detrás de `BACKOFFICE_ENABLED` | Sincroniza sedes y aulas desde `/internal/v1/sites` y `/internal/v1/locations` y consume `backoffice.location.upserted.v1`. Ver `INTEGRACION_BACKOFFICE.md`. |
| Eventos CORE | Pendiente de adaptar | El publicador Rabbit opcional actual usa un envelope y topología propios. CORE exige publicar mediante su contrato, no declarar exchanges/colas desde este módulo. |
| Errores CORE | Implementado | Todos los errores, incluidos `401` y `403` de Spring Security, usan `application/problem+json` con `code` y `correlationId`. |

Por lo tanto, las rutas listadas abajo son rutas internas actuales del servicio. No deben
exponerse directamente a Internet. La URL pública definitiva debe pasar por el gateway.

## Inventario completo de endpoints actuales

### Sin autenticación

| Método | Ruta | Resultado |
| --- | --- | --- |
| `GET` | `/health/live` | Liveness del proceso. |
| `GET` | `/health/ready` | Readiness del servicio. Comprueba la conexión a PostgreSQL y devuelve `503 { "status": "DOWN" }` si no está disponible. |
| `POST` | `/api/auth/login` | Autentica email/contraseña local, crea sesión y devuelve el usuario sin contraseña. |
| `GET` | `/swagger-ui.html` | Interfaz Swagger. |
| `GET` | `/v3/api-docs` | Documento OpenAPI generado. |

### Autenticación local

| Método | Ruta | Actividad |
| --- | --- | --- |
| `GET` | `/api/auth/me` | Devuelve el usuario de la sesión actual. |
| `POST` | `/api/auth/logout` | Invalida la sesión actual. |

No existen controladores `/api/usuarios`, ni endpoints para crear o listar usuarios.
`UsuarioServicio` contiene esos métodos, pero no están expuestos por HTTP.

### Estructura académica

| Método | Ruta | Actividad |
| --- | --- | --- |
| `POST` | `/api/v1/academica/carreras` | Crear carrera. |
| `GET` | `/api/v1/academica/carreras` | Listar carreras. |
| `GET` | `/api/v1/academica/carreras/con-ultimo-plan-activo` | Listar carreras; es equivalente al anterior, cuyo campo `ultimoPlanActivo` trae el plan activo de vigencia más reciente. |
| `PUT` | `/api/v1/academica/carreras/{id}` | Actualizar carrera. |
| `DELETE` | `/api/v1/academica/carreras/{id}` | Desactivación lógica: cambia el estado a `INACTIVA`. |
| `POST` | `/api/v1/academica/carreras/{carreraId}/planes` | Crear plan de estudio. |
| `GET` | `/api/v1/academica/carreras/{carreraId}/planes` | Listar planes de una carrera. |
| `PUT` | `/api/v1/academica/planes/{planId}` | Editar un plan o activarlo. |
| `DELETE` | `/api/v1/academica/planes/{planId}` | Eliminar un plan `PLANIFICADO` sin cursos ni reservas, junto con sus asignaturas. |
| `POST` | `/api/v1/academica/planes/{planId}/asignaturas` | Crear asignatura en un plan. |
| `GET` | `/api/v1/academica/planes/{planId}/asignaturas` | Listar asignaturas de un plan. |
| `POST` | `/api/v1/academica/asignaturas/{asignaturaId}/correlatividades` | Agregar correlatividad. |
| `GET` | `/api/v1/academica/asignaturas/{asignaturaId}/correlatividades` | Listar correlatividades. |

### Espacios y calendario académico

| Método | Ruta | Actividad |
| --- | --- | --- |
| `POST` | `/api/v1/planificacion/sedes` | Crear sede local. |
| `GET` | `/api/v1/planificacion/sedes` | Listar sedes. |
| `POST` | `/api/v1/planificacion/sedes/{sedeId}/aulas` | Crear aula local asociada a una sede. |
| `GET` | `/api/v1/planificacion/sedes/{sedeId}/aulas` | Listar aulas de la sede. |
| `POST` | `/api/v1/planificacion/asignaciones` | Reservar un aula para una asignatura en una fecha y horario. |
| `GET` | `/api/v1/planificacion/asignaciones` | Listar asignaciones registradas, ordenadas por fecha y hora. |
| `GET` | `/api/v1/planificacion/aulas/{aulaId}/agenda?fecha=AAAA-MM-DD` | Consultar agenda diaria unificada del aula, incluyendo cursos y asignaciones puntuales. |
| `GET` | `/api/v1/planificacion/aulas/{aulaId}/agenda?desde=AAAA-MM-DD&hasta=AAAA-MM-DD` | Consultar cursos y asignaciones puntuales del aula entre dos fechas inclusivas, ordenados por fecha y hora. |
| `GET` | `/api/v1/planificacion/asignaturas/{asignaturaId}/agenda?desde=AAAA-MM-DD&hasta=AAAA-MM-DD` | Consultar horarios ocupados de la asignatura entre dos fechas inclusivas. |
| `POST` | `/api/v1/planificacion/periodos` | Crear período académico y ventana de inscripción. |
| `GET` | `/api/v1/planificacion/periodos` | Listar períodos. |
| `POST` | `/api/v1/planificacion/turnos-examen` | Crear turno de examen y ventana de inscripción. |
| `GET` | `/api/v1/planificacion/turnos-examen` | Listar turnos de examen. |

La agenda del aula devuelve una lista unificada con `tipo` (`CURSO` o `ASIGNACION`),
`referenciaId`, aula, asignatura, fecha y horario. Para cursos también informa
`cursoCodigo`; para asignaciones puntuales informa `cantidadEstudiantes` y `asignacionTipo`
(`CLASE` o `EXAMEN`; en los cursos viene `null`). Cada curso
se expande en una ocurrencia por semana dentro de sus fechas de inicio y fin.

### Cursos, docentes, inscripciones y notas

| Método | Ruta | Actividad |
| --- | --- | --- |
| `POST` | `/api/v1/planificacion/cursos` | Crear curso/comisión. |
| `GET` | `/api/v1/planificacion/cursos?periodoId={id}` | Listar cursos; el filtro de período es opcional. `?docenteId=` responde `400 VALIDATION_ERROR`; los cursos de un docente se piden con `GET /api/v1/planificacion/docentes/{docenteId}/cursos` (I-14). |
| `GET` | `/api/v1/planificacion/cursos/{cursoId}` | Obtener curso con docentes e inscripciones. |
| `GET` | `/api/v1/planificacion/cursos/{cursoId}/docentes` | Listar docentes asignados al curso. |
| `GET` | `/api/v1/planificacion/cursos/{cursoId}/alumnos` | Listar alumnos inscriptos y su estado académico. |
| `PUT` | `/api/v1/planificacion/cursos/{cursoId}/estado` | Cambiar estado del curso. |
| `PUT` | `/api/v1/planificacion/cursos/{cursoId}/horario` | Cambiar día, aula y rango horario. |
| `POST` | `/api/v1/planificacion/cursos/{cursoId}/docentes` | Asignar docente externo y rol. |
| `PUT` | `/api/v1/planificacion/cursos/{cursoId}/docentes/{docenteId}` | Cambiar el rol de un docente del curso. Sólo administración. |
| `DELETE` | `/api/v1/planificacion/cursos/{cursoId}/docentes/{docenteId}` | Quitar un docente del curso (`204`). Sólo administración. |
| `POST` | `/api/v1/planificacion/cursos/{cursoId}/inscripciones` | Inscribir alumno. |
| `PUT` | `/api/v1/planificacion/cursos/{cursoId}/inscripciones/{alumnoId}` | Actualizar estado o resultado de inscripción. |
| `GET` | `/api/v1/planificacion/alumnos/{alumnoId}/inscripciones?periodoId={id}` | Listar inscripciones de un alumno. |
| `GET` | `/api/v1/planificacion/docentes/{docenteId}/cursos?periodoId={id}` | Cursos que dicta un docente con su rol (`TITULAR`, `ADJUNTO` o `AUXILIAR`); período opcional. |
| `GET` | `/api/v1/planificacion/cursos/{cursoId}/notas` | Listar notas del curso. |
| `GET` | `/api/v1/planificacion/cursos/{cursoId}/notas/{alumnoId}` | Consultar nota de un alumno. |
| `PUT` | `/api/v1/planificacion/cursos/{cursoId}/notas/{alumnoId}` | Cargar o corregir nota final. |

### Regularidad

| Método | Ruta | Actividad |
| --- | --- | --- |
| `GET` | `/api/v1/regularidad/cursos/{cursoId}` | Devuelve las condiciones de regularidad configuradas para un curso, sin recibir datos de alumno. |
| `PUT` | `/api/v1/regularidad/cursos/{cursoId}` | Crea o actualiza asistencia mínima y promedio mínimo del curso. |

## Catálogo de payloads de escritura

Los nombres siguientes son los campos JSON exactos aceptados hoy. Las fechas usan
`AAAA-MM-DD`, las horas `HH:mm:ss` (Spring también acepta `HH:mm`) y los identificadores
locales son números `Long`. `alumnoId` y `docenteId` son el userId de CORE/Backoffice: un UUID
como texto. Al inscribir (`POST …/inscripciones`) y al asignar un docente (`POST …/docentes`), un
id que no sea UUID responde 400 `VALIDATION_ERROR` con el detalle en `errors.alumnoId` o
`errors.docenteId` (W-59).

| Actividad | Body JSON | Respuesta exitosa |
| --- | --- | --- |
| Login local | `{ "email": "...", "password": "..." }` | `200`, usuario autenticado y cookie `JSESSIONID`. |
| Crear/editar carrera | `{ "codigo", "nombre", "facultad", "titulo" }` | `201` al crear, `200` al editar; la respuesta incluye `duracion`, calculada automáticamente según las materias de la carrera. |
| Crear plan | `{ "codigo", "nombre", "vigenciaDesde" }` | `201`; plan en estado `PLANIFICADO`, con `id`, `carreraId` y `cantidadAsignaturas` calculada. |
| Editar plan | `{ "codigo", "nombre", "vigenciaDesde", "estado": "PLANIFICADO|ACTIVO" }` | `200`; plan actualizado. |
| Crear asignatura | `{ "codigo", "nombre", "anio", "creditos", "cargaHoraria" }` | `201`; asignatura con `id`, `estado` y `planId`. |
| Crear correlatividad | `{ "correlativaId": 1, "tipo": "REGULAR|APROBADA" }` | `201`; relación creada. |
| Crear sede | `{ "nombre", "direccion" }` | `201`; sede con `id`, `backofficeSiteId` y `estado`. |
| Crear aula | `{ "codigo", "capacidadMaxima", "nombre"? }` | `201`; aula tipo `AULA`; capacidad de 1 a 100; si falta `nombre`, usa el código. |
| Asignar aula | `{ "aulaId", "asignaturaId", "fecha", "horaInicio", "horaFin", "cantidadEstudiantes", "tipo"? }` | `201`; asignación persistida. `tipo` es `CLASE` (por defecto) o `EXAMEN`; un examen se publica en CORE como `academic.exam-scheduled.v1`. |
| Crear período | `{ "anio", "numero", "fechaInicio", "fechaFin", "inscripcionDesde", "inscripcionHasta" }` | `201`; período creado. `numero` admite 1 o 2. |
| Crear turno de examen | `{ "nombre", "fechaInicio", "fechaFin", "inscripcionDesde", "inscripcionHasta" }` | `201`; turno creado. |
| Crear curso | `{ "codigo", "asignaturaId", "periodoId", "sedeId", "modalidad", "cupoMaximo", "fechaInicio", "fechaFin", "turno", "horaInicio", "horaFin", "diaSemana", "aulaId", "asistenciaMinima", "promedioMinimo" }` | `201`; crea el curso y sus condiciones de regularidad en una única transacción. `diaSemana` admite `MONDAY` a `SATURDAY`. |
| Cambiar estado de curso | `{ "estado": "PLANIFICADO|EN_CURSO|FINALIZADO|CANCELADO" }` | `200`; curso actualizado. |
| Cambiar horario de curso | `{ "aulaId", "diaSemana", "horaInicio", "horaFin" }` | `200`; curso actualizado después de revalidar aula y solapamiento, también con los otros cursos de sus docentes. `diaSemana` admite `MONDAY` a `SATURDAY`. |
| Asignar docente | `{ "docenteId", "rol": "TITULAR|ADJUNTO|AUXILIAR" }` | `201`; vínculo docente-curso. `400 BUSINESS_RULE_VIOLATION` si el curso está finalizado o cancelado, si el docente ya está en el curso, si se pide `TITULAR` y el curso ya tiene uno ("El curso ya tiene un docente titular") o si el docente ya dicta otro curso activo el mismo día en un horario y fechas que se cruzan ("El docente … ya dicta el curso … el … de … a …"). |
| Cambiar rol de docente | `{ "rol": "TITULAR|ADJUNTO|AUXILIAR" }` | `200`; `{ id, docenteId, rol }`. Un solo `TITULAR` por curso; el mismo rol responde sin cambios. `404` si el docente no está en el curso. |
| Quitar docente | sin body | `204`. Se puede quitar al único titular. Las notas ya cargadas no se pierden: el resultado es de la inscripción. `404` si el docente no está en el curso. |
| Inscribir alumno | `{ "alumnoId" }` | `201`; inscripción en estado `INSCRIPTO`. |
| Cambiar inscripción | `{ "estado", "notaFinal"?, "fechaResultado"? }` | `200`; inscripción actualizada. `APROBADO` exige `notaFinal`; `DESAPROBADO` la admite nula (cursada desaprobada sin nota). Para `APROBADO`/`DESAPROBADO` sin `fechaResultado` se usa la fecha actual. |
| Cargar nota final | `{ "notaFinal", "estado": "APROBADO|DESAPROBADO", "fechaResultado"? }` | `200`; nota publicada. Si falta fecha se usa la fecha actual. |
| Editar regularidad | `{ "asistenciaMinima", "promedioMinimo" }` | `200`; devuelve `{ id, cursoId, codigo, asistenciaMinima, promedioMinimo }`. |

Las consultas devuelven listas de los DTO de respuesta anteriores. El detalle de curso
devuelve `{ "curso", "docentes", "inscripciones" }`; el listado de inscripciones de un
alumno anida un resumen completo del curso. Todos los endpoints de negocio
usan JSON.

Salvo health, Swagger y login, todas las rutas anteriores requieren sesión local o JWT de CORE.
Quién puede usar cada una está en `INTEGRACION_CORE.md`, "Permisos por ruta".

## Reglas de negocio consolidadas

- Carreras: el código debe ser único sin distinguir mayúsculas/minúsculas; eliminar es
  una desactivación lógica y se rechaza con cursos planificados o en curso. Una carrera
  inactiva no admite planes ni asignaturas nuevas.
- Planes: nacen `PLANIFICADO` y el código es único en la carrera. Para pasar a `ACTIVO`
  necesitan asignaturas y una vigencia que no sea de un año futuro. Un plan activo no
  vuelve a planificado ni se elimina. Pueden convivir varios planes activos y el borrador
  de un plan futuro.
- Códigos nuevos de carrera, plan, asignatura y curso: formato `ARQ-001` o
  `ARQ1-001`.
- Correlatividades: una asignatura no puede ser correlativa de sí misma y ambas deben
  pertenecer al mismo plan. Una materia sólo puede configurarse una vez como correlativa
  de otra; repetirla con el mismo tipo o con un tipo distinto responde HTTP 400 con
  `BUSINESS_RULE_VIOLATION`. Se rechazan los ciclos, directos o indirectos, y las
  correlativas de un año posterior al de la asignatura.
- Aulas: sólo ubicaciones de tipo `AULA` pueden asignarse; la cantidad de estudiantes o
  el cupo del curso no puede superar su capacidad.
- Ocupación: no se permiten horarios superpuestos para la misma aula, tampoco entre
  tipos distintos. Las asignaciones puntuales comparan fecha y hora; los cursos comparan
  día de semana y período, y la agenda expande cada ocurrencia semanal dentro del rango.
  Un curso cancelado libera el aula. Las reservas puntuales no aceptan fechas pasadas y
  deben estar entre las 07:00 y las 23:00.
- Cursos y reservas: sólo admiten asignaturas de planes `ACTIVO` de carreras no inactivas.
- Cursos: la fecha final debe ser posterior a la inicial y ambas deben caer dentro del
  período académico, que no puede haber finalizado; el código es único en el período; el
  horario está entre las 07:00 y las 23:00; el día de cursada (`diaSemana`) va de `MONDAY`
  a `SATURDAY` (los cursos no se dictan los domingos: `SUNDAY` responde HTTP 400 con
  `BUSINESS_RULE_VIOLATION`, al crear y al cambiar el horario) y debe ocurrir entre las
  fechas; el aula debe pertenecer a la sede elegida. La hora de inicio debe corresponder
  al turno: `MAÑANA` antes de las 13:00, `TARDE` de 13:00 a 18:00 y `NOCHE` desde las 18:00.
- Estados de curso: `PLANIFICADO` pasa a `EN_CURSO`, desde su fecha de inicio, o a
  `CANCELADO`; `EN_CURSO` pasa a `FINALIZADO` o `CANCELADO`. Un curso finalizado o
  cancelado no se reabre ni admite cambios de horario, docentes o inscripciones.
- Inscripciones: no se aceptan en cursos cancelados o finalizados, fuera de la ventana
  del período, duplicadas, por encima del cupo, sin cumplir correlatividades, si el
  alumno ya aprobó la materia o si ya la cursa en otra comisión del período. Un alumno
  dado de baja debe volver a inscribirse: se reactiva su inscripción existente.
- Correlatividad `REGULAR`: admite antecedente `REGULAR` o `APROBADO`.
  Correlatividad `APROBADA`: exige antecedente `APROBADO`.
- Resultados: una nota está entre 0 y 10. Los estados finales son `APROBADO` o
  `DESAPROBADO`. `APROBADO` necesita nota; `DESAPROBADO` puede no tenerla (cierre de un acta
  de CURSADA desaprobada). La fecha de resultado no puede ser futura; si falta en un estado
  final se usa la fecha actual del servidor. No se cargan notas a una inscripción en `BAJA`
  ni en un curso cancelado.
- Períodos y turnos: todo rango termina después de comenzar y no puede superponerse con
  otro del mismo tipo. El período comienza en el año indicado y es único por año y número;
  el nombre del turno es único. La inscripción debe cerrar antes o el mismo día del inicio
  del período, y antes del inicio del turno de examen.
- Regularidad: la asistencia mínima debe estar entre 0 y 100 y el promedio mínimo
  entre 0 y 10. Ambos valores pertenecen al curso y no a un alumno.

Enums expuestos: `EstadoAcademico = ACTIVA | BORRADOR | INACTIVA`,
`EstadoPlanEstudio = PLANIFICADO | ACTIVO`,
`EstadoCurso = PLANIFICADO | EN_CURSO | FINALIZADO | CANCELADO`,
`EstadoInscripcionCurso = INSCRIPTO | CURSANDO | BAJA | REGULAR | LIBRE | APROBADO | DESAPROBADO`,
`ModalidadCurso = PRESENCIAL | VIRTUAL | HIBRIDA`,
`TurnoCurso = MAÑANA | TARDE | NOCHE`,
`diaSemana = MONDAY | TUESDAY | WEDNESDAY | THURSDAY | FRIDAY | SATURDAY` (`java.time.DayOfWeek` sin `SUNDAY`),
`RolDocenteCurso = TITULAR | ADJUNTO | AUXILIAR`
y `TipoUbicacion = AULA | AUDITORIO | COMEDOR | BIBLIOTECA`.

## Errores actuales

Los errores de aplicación responden `application/problem+json` con `type`, `title`,
`status`, `detail`, `instance`, `code` y `correlationId`. Los errores de validación
agregan `errors`, un objeto por campo.

| Caso | HTTP | `code` |
| --- | --- | --- |
| Recurso inexistente (la ruta existe, el id no) | `404` | `RESOURCE_NOT_FOUND` |
| Ruta inexistente | `404` | `ROUTE_NOT_FOUND` |
| Método HTTP no soportado por la ruta | `405` | `METHOD_NOT_ALLOWED` (con header `Allow`) |
| `Content-Type` no soportado | `415` | `UNSUPPORTED_MEDIA_TYPE` |
| Otro error de protocolo HTTP | `4xx` | `BAD_REQUEST` |
| Regla de negocio | `400` | `BUSINESS_RULE_VIOLATION` |
| Validación de DTO, JSON mal formado o parámetro inválido | `400` | `VALIDATION_ERROR` |
| Credenciales de login incorrectas | `401` | `INVALID_CREDENTIALS` |
| Sin sesión/token | `401` | `UNAUTHORIZED` |
| Sin rol requerido | `403` | `FORBIDDEN` |
| Duplicado concurrente rechazado por la base | `409` | `DATA_CONFLICT` |
| Error de persistencia | `500` | `DATA_ACCESS_ERROR` |
| Error inesperado | `500` | `INTERNAL_ERROR` |

## Formato obligatorio de códigos

Los códigos nuevos de carreras, planes de estudio, asignaturas y cursos deben cumplir
la expresión regular `^[A-Z]{3}[0-9]?-[0-9]{3}$`. Se aceptan exactamente estos dos
formatos:

- Tres letras mayúsculas, guion y tres dígitos: `ARQ-001`.
- Tres letras mayúsculas, un dígito, guion y tres dígitos: `ARQ1-001`.

Los `POST` correspondientes y la actualización de carreras responden HTTP 400 cuando
el código no respeta el formato. Los módulos consumidores deben usar el `id` como
referencia entre entidades; el código es el identificador legible que debe mostrarse
junto al nombre en selectores y listados.

### Resolución de relaciones para formularios

Para crear cursos y asignaciones, los clientes deben obtener los registros reales y
mostrar opciones legibles, conservando el `id` como valor enviado:

- Asignaturas: recorrer `GET /api/v1/academica/carreras`, luego los planes de cada carrera
  y finalmente `GET /api/v1/academica/planes/{planId}/asignaturas`. Mostrar
  `codigo - nombre`; enviar `asignaturaId`.
- Períodos: usar `GET /api/v1/planificacion/periodos`; enviar `periodoId`.
- Sedes: usar `GET /api/v1/planificacion/sedes`; enviar `sedeId`.
- Aulas: consultar `GET /api/v1/planificacion/sedes/{sedeId}/aulas`, mostrar
  `codigo - nombre` y enviar `aulaId`. En cursos, el aula debe pertenecer a la sede
  seleccionada.

`POST /api/v1/planificacion/cursos` recibe `asignaturaId`, `periodoId`, `sedeId` y
`aulaId`. `POST /api/v1/planificacion/asignaciones` recibe `asignaturaId` y `aulaId`.

## Situación de los requerimientos del Portal de Docencia

| Requerimiento | Estado actual | Uso o extensión recomendada |
| --- | --- | --- |
| Mostrar las materias/cursos de un alumno | Implementado. | Usar `GET /api/v1/planificacion/alumnos/{alumnoId}/inscripciones?periodoId={id}`. Devuelve cada inscripción junto con el curso, la asignatura y el período. |
| Mostrar los cursos del docente ("Mis cursos") | Implementado (I-14). | `GET /api/v1/academic/planificacion/docentes/{docenteId}/cursos?periodoId={id}`. Devuelve `[{ docenteId, rol, curso: { id, codigo, asignatura{id,codigo,nombre}, periodo{…}, sedeId, sedeNombre, aulaId, aulaNombre, estado, turno, diaSemana, horaInicio, horaFin, inscriptosActivos, … } }]`, ordenado por período desc y código; sin cursos, `[]`. No hay que recorrer el listado de cursos. |
| Mostrar correlatividades | Implementado. | Usar `GET /api/v1/academica/asignaturas/{asignaturaId}/correlatividades`. La regla también se valida al inscribir al alumno. |
| Determinar si una asignatura pertenece a un plan/carrera | No existe una consulta puntual. | Usar `GET /api/v1/academica/carreras/{carreraId}/planes` y luego `GET /api/v1/academica/planes/{planId}/asignaturas`. Si no se conoce el ID de la carrera, obtenerlo con `GET /api/v1/academica/carreras`. Para filtrar cursos de un plan, comparar los `asignaturaId` del listado de cursos con los IDs de esas asignaturas. |
| Mostrar el nombre de la asignatura en el listado de cursos | El listado devuelve solamente `asignaturaId`. El detalle de un curso ya trae el nombre. | Ampliar la respuesta de `GET /api/v1/planificacion/cursos` con `asignatura: { id, codigo, nombre }`; es preferible a hacer un detalle por cada curso. |

Las filas marcadas como pendientes describen propuestas que todavía no están implementadas.

## Carreras, planes y asignaturas

Estas consultas ya existen en Gestión Académica:

| Método | Ruta | Devuelve |
| --- | --- | --- |
| `GET` | `/api/v1/academica/carreras` | Carreras con `id`, `codigo`, `nombre`, `facultad`, `duracion`, `titulo`, `estado` y `ultimoPlanActivo`. Sirve para encontrar el `carreraId`. |
| `GET` | `/api/v1/academica/carreras/{carreraId}/planes` | Planes de esa carrera con `id`, `codigo`, `nombre`, `vigenciaDesde`, `cantidadAsignaturas`, `estado` y `carreraId`. |
| `GET` | `/api/v1/academica/planes/{planId}/asignaturas` | Asignaturas de ese plan con `id`, `codigo`, `nombre`, `anio`, `creditos`, `cargaHoraria`, `estado` y `planId`. |

La duración no se recibe al crear o editar una carrera. Se deriva de la cantidad de
asignaturas asociadas a sus planes: cinco materias completan un cuatrimestre y diez,
un año. Una fracción de cuatrimestre se redondea al cuatrimestre necesario.

Para comprobar si una asignatura pertenece a una carrera, consultar los planes de la
carrera y buscar su `id` en las asignaturas de cada plan. Si ya se conoce el `planId`,
alcanza con la última consulta. `GET /api/v1/planificacion/cursos` devuelve `asignaturaId`,
que puede compararse con esos IDs para identificar los cursos correspondientes.
Actualmente no hay una consulta directa por par `carreraId`/`asignaturaId` ni un
filtro `planId` en el listado de cursos. Estas rutas usan los permisos de lectura
académica indicados en el alcance de este contrato.

## Cursos

Los nombres de sede y aula se consultan desde sus tablas relacionadas. No se duplican
en `cursos`; las respuestas muestran el nombre vigente junto a `sedeId` y `aulaId`.

### Listar cursos

`GET /api/v1/planificacion/cursos?periodoId={id}`

El filtro `periodoId` es opcional. La respuesta incluye `sedeNombre` y `aulaNombre` junto a sus IDs. `aulaNombre` puede ser `null` si no hay aula asociada:

```json
[
  {
    "id": 42,
    "codigo": "DDA2-001",
    "asignaturaId": 15,
    "periodoId": 8,
    "sedeId": 2,
    "sedeNombre": "Sede Centro",
    "modalidad": "PRESENCIAL",
    "turno": "TARDE",
    "horaInicio": "14:00:00",
    "horaFin": "18:00:00",
    "diaSemana": "MONDAY",
    "aulaId": 4,
    "aulaNombre": "Laboratorio 4",
    "estado": "EN_CURSO",
    "cupoMaximo": 45,
    "fechaInicio": "2026-08-10",
    "fechaFin": "2026-11-30",
    "inscriptosActivos": 30
  }
]
```

Actualmente no admite `planId` y tampoco incluye el nombre de la asignatura. Para obtener cursos de un plan con el contrato actual, el Portal debe obtener las asignaturas de ese plan y filtrar por `asignaturaId`.

### Consultar detalle de curso

`GET /api/v1/planificacion/cursos/{cursoId}`

El curso incluye datos de asignatura y período de forma anidada, y los nombres de sede y aula. El detalle también contiene las asignaciones docentes e inscripciones:

```json
{
  "curso": {
    "id": 42,
    "codigo": "DDA2-001",
    "asignatura": {
      "id": 15,
      "codigo": "DDA2-002",
      "nombre": "Desarrollo de Aplicaciones II"
    },
    "periodo": {
      "id": 8,
      "anio": 2026,
      "numero": 2,
      "fechaInicio": "2026-08-01",
      "fechaFin": "2026-11-30",
      "inscripcionDesde": "2026-07-01",
      "inscripcionHasta": "2026-07-31"
    },
    "sedeId": 2,
    "sedeNombre": "Sede Centro",
    "modalidad": "PRESENCIAL",
    "turno": "TARDE",
    "horaInicio": "14:00:00",
    "horaFin": "18:00:00",
    "diaSemana": "MONDAY",
    "aulaId": 4,
    "aulaNombre": "Laboratorio 4",
    "estado": "EN_CURSO",
    "cupoMaximo": 45,
    "fechaInicio": "2026-08-10",
    "fechaFin": "2026-11-30",
    "inscriptosActivos": 30
  },
  "docentes": [
    { "id": 3, "docenteId": "00000000-0000-4000-a000-000000000123", "rol": "TITULAR" }
  ],
  "inscripciones": [
    {
      "id": 71,
      "alumnoId": "00000000-0000-4000-9000-000000000456",
      "fechaInscripcion": "2026-07-15",
      "estado": "CURSANDO",
      "notaFinal": null,
      "fechaResultado": null
    }
  ]
}
```

El DTO de detalle refleja los datos que devuelve el endpoint. Los identificadores de alumno y docente son referencias a los módulos propietarios de esas identidades; este servicio no replica sus datos personales.

### Consultar docentes y alumnos de un curso

La edición del curso puede consultar las dos colecciones sin ejecutar operaciones de alta o modificación:

- `GET /api/v1/planificacion/cursos/{cursoId}/docentes` devuelve una lista de objetos
  `{ id, docenteId, rol }`, ordenada por el ID interno de la asignación.
- `GET /api/v1/planificacion/cursos/{cursoId}/alumnos` devuelve una lista de objetos
  `{ id, alumnoId, fechaInscripcion, estado, notaFinal, fechaResultado }`, ordenada por
  `alumnoId`.

Ambas consultas responden `404` si el curso no existe. Las operaciones de escritura se
mantienen disponibles para los módulos responsables, pero la pantalla de edición del
frontend usa estas rutas sólo para mostrar docentes y alumnos.

### Crear un curso

`POST /api/v1/planificacion/cursos`

```json
{
  "codigo": "DDA2-001",
  "asignaturaId": 15,
  "periodoId": 8,
  "sedeId": 2,
  "modalidad": "PRESENCIAL",
  "turno": "TARDE",
  "horaInicio": "14:00",
  "horaFin": "18:00",
  "diaSemana": "MONDAY",
  "aulaId": 4,
  "cupoMaximo": 45,
  "fechaInicio": "2026-08-10",
  "fechaFin": "2026-11-30",
  "asistenciaMinima": 75,
  "promedioMinimo": 6
}
```

### Consultar y editar condiciones de regularidad

`GET /api/v1/regularidad/cursos/{cursoId}` no recibe `alumnoId` y responde:

```json
{
  "id": 7,
  "cursoId": 42,
  "codigo": "DDA2-001",
  "asistenciaMinima": 75.00,
  "promedioMinimo": 6.00
}
```

`PUT /api/v1/regularidad/cursos/{cursoId}` recibe solamente `asistenciaMinima` y
`promedioMinimo`. Las correlativas no se duplican en esta tabla: se obtienen con el
endpoint ya existente de correlatividades de la asignatura.

### Actualizar el único horario del curso

`PUT /api/v1/planificacion/cursos/{cursoId}/horario`

Recibe `aulaId`, `diaSemana`, `horaInicio` y `horaFin`. Reemplaza esos campos en `Curso` y devuelve el curso actualizado. `diaSemana` debe ser de `MONDAY` a `SATURDAY`; un domingo se rechaza con `400 BUSINESS_RULE_VIOLATION`.

## Inscripciones y resultados

### Listar inscripciones de un alumno

`GET /api/v1/planificacion/alumnos/{alumnoId}/inscripciones?periodoId={id}`

El filtro `periodoId` es opcional. La respuesta se ordena por período descendente y, dentro del
período, por código de curso. Cada elemento incluye el estado y resultado de la inscripción, y el
curso con su asignatura y período. Este es el endpoint que debe usar el Portal de Alumnos para
mostrar las materias de un alumno.

### Inscribir alumno

`POST /api/v1/planificacion/cursos/{cursoId}/inscripciones`

El endpoint existente recibe el identificador del alumno en el cuerpo. Responde con `201 Created` y el DTO de inscripción.
`alumnoId` tiene que ser un UUID (el userId de CORE): si no lo es, responde 400 `VALIDATION_ERROR`
con `errors.alumnoId` y no se inscribe a nadie.

```json
{
  "alumnoId": "00000000-0000-4000-9000-000000000456"
}
```

### Actualizar situación o resultado de una inscripción

`PUT /api/v1/planificacion/cursos/{cursoId}/inscripciones/{alumnoId}`

El formato existente usa `notaFinal` y `fechaResultado`:

```json
{
  "estado": "APROBADO",
  "notaFinal": 8.0,
  "fechaResultado": "2026-09-30"
}
```

Respuesta:

```json
{
  "id": 71,
  "alumnoId": "00000000-0000-4000-9000-000000000456",
  "fechaInscripcion": "2026-07-15",
  "estado": "APROBADO",
  "notaFinal": 8.0,
  "fechaResultado": "2026-09-30"
}
```

Los valores admitidos para `estado` son `INSCRIPTO`, `CURSANDO`, `BAJA`, `REGULAR`, `LIBRE`, `APROBADO` y `DESAPROBADO`. `notaFinal` puede ser nula o estar entre 0 y 10.

Para `APROBADO` la `notaFinal` es obligatoria. Para `DESAPROBADO` puede omitirse o ser `null`:
así se cierra una cursada desaprobada sin nota numérica (acta de CURSADA del módulo de actas, I-19).
Si un estado final llega sin `fechaResultado`, se usa la fecha actual del servidor; si es un
reintento del mismo resultado (mismo estado y nota), se conserva la fecha ya registrada. La fecha
nunca puede ser futura. Publica `academic.course-result.published.v1` todo cambio de estado, nota o
fecha que entra en `APROBADO`, `DESAPROBADO`, `LIBRE` o `BAJA`, cambia dentro de esos estados o sale
de ellos. Repetir la misma petición no lo vuelve a publicar.

```json
{ "estado": "DESAPROBADO", "notaFinal": null }
```

Un `APROBADO` sin nota o una fecha futura responden `400` con `BUSINESS_RULE_VIOLATION`.

### Notas finales para el portal docente

La nota pertenece a `InscripcionCurso`: cada inscripción ya identifica un `cursoId` y un
`alumnoId` único y guarda `notaFinal`, `estado` y `fechaResultado`. Se usa el nombre
compartido entre módulos, `alumnoId`, para el identificador del alumno; se conserva
como `String` y no se reemplaza por el ID local de la inscripción.

`GET /api/v1/planificacion/cursos/{cursoId}/notas` lista los alumnos inscriptos en el curso,
incluidos los que todavía tienen `notaFinal: null`. Responde con una lista de objetos
`{ alumnoId, notaFinal, estado, fechaResultado }` ordenada por `alumnoId`.

`GET /api/v1/planificacion/cursos/{cursoId}/notas/{alumnoId}` consulta un alumno inscripto.

`PUT /api/v1/planificacion/cursos/{cursoId}/notas/{alumnoId}` carga o corrige su nota final:

```json
{
  "notaFinal": 8.5,
  "estado": "APROBADO",
  "fechaResultado": "2026-10-12"
}
```

La nota debe estar entre 0 y 10, y el estado debe ser `APROBADO` o `DESAPROBADO`.
Si se omite `fechaResultado`, se usa la fecha actual del servidor. La inscripción debe
existir y no estar dada de baja. Una modificación publica el evento
`academic.course-result.published.v1` en CORE (cuando está habilitado); repetir la misma
petición sin cambios no lo publica otra vez.

La lectura `GET …/notas/{alumnoId}` la pueden hacer la administración, el docente asignado
al curso, el propio alumno (`sub` = `alumnoId`) y el servicio de Docencia. La carga
`PUT …/notas/{alumnoId}` y `PUT …/inscripciones/{alumnoId}` la pueden hacer la administración,
el docente asignado al curso y el servicio de Docencia (G2) con su token de servicio por el
gateway, si su claim `service` está en `CORE_DOCENCIA_SERVICES` (por defecto `teacher`). Por
`PUT …/inscripciones/{alumnoId}` el servicio sólo puede informar `REGULAR`, `LIBRE`, `APROBADO`
o `DESAPROBADO`; `BAJA`, `INSCRIPTO` y `CURSANDO` responden `400 BUSINESS_RULE_VIOLATION`.
Ver "Permisos por ruta" en `INTEGRACION_CORE.md`.

#### Fuente de verdad de la nota final (I-22)

El módulo de actas (G2) es dueño del acta: su armado, su cierre y su detalle. Gestión
Académica (G9) es la fuente de verdad del **resultado oficial de la cursada**: `estado`,
`notaFinal` y `fechaResultado` de cada inscripción. Con ese estado se validan
correlatividades y reinscripciones, y G9 publica `academic.course-result.published.v1` en
CORE (I-03). G9 es el único productor de ese hecho: G2 no publica un evento propio de resultado.

- G2 usa su token de servicio (`service=teacher`) y llama **siempre por el gateway**; la base es
  `https://core-api-production-e458.up.railway.app/api/v1/academic`. Un `401` con code
  `INVALID_GATEWAY_SIGNATURE` indica una llamada que no pasó por el gateway, no un token vencido.
- Para "Mis cursos", G2 usa `GET …/planificacion/docentes/{docenteId}/cursos`; un `403` o `404`
  sobre un curso puntual no debe abortar el listado.
- Al cerrar un acta, G2 informa cada resultado a G9 por el gateway:
  `PUT /api/v1/academic/planificacion/cursos/{cursoId}/notas/{alumnoId}` con
  `{ "notaFinal", "estado": "APROBADO|DESAPROBADO", "fechaResultado"? }`, o
  `PUT …/inscripciones/{alumnoId}` para `LIBRE`, `REGULAR` o `DESAPROBADO` sin nota.
  `cursoId` es el id de curso de G9 y `alumnoId` el `userId` de CORE. Repetir la misma
  petición no cambia nada ni republica el evento: G2 puede reintentar sin riesgo. Una
  rectificación del acta se informa con un nuevo `PUT`.
- El Portal de Alumnos (G1) muestra estado y nota desde G9, con el JWT del alumno:
  `GET /api/v1/academic/planificacion/alumnos/{alumnoId}/inscripciones` (historial) o
  `GET …/cursos/{cursoId}/notas/{alumnoId}`. Lo que G2 expone en `/results` es detalle del
  acta y no reemplaza este dato.
- Si los dos valores difieren, vale el de G9 y G2 debe reenviar el resultado.

Para listar las inscripciones de un alumno se usa `GET /api/v1/planificacion/alumnos/{alumnoId}/inscripciones`; cada elemento incluye el mismo resumen de curso con sede y aula.

## Correlatividades

### Consultar correlatividades de una asignatura

`GET /api/v1/academica/asignaturas/{asignaturaId}/correlatividades`

Recibe el identificador en la ruta y devuelve un único objeto con las condiciones que
deben cumplir las materias correlativas. Las materias se agrupan por `tipo`:

```json
{
  "asignaturaId": 15,
  "condiciones": [
    {
      "tipo": "REGULAR",
      "materiasCorrelativas": [
        { "id": 13, "codigo": "MAT-013", "nombre": "Matemática II" }
      ]
    },
    {
      "tipo": "APROBADA",
      "materiasCorrelativas": [
        { "id": 11, "codigo": "ALG-011", "nombre": "Álgebra" },
        { "id": 12, "codigo": "PRG-012", "nombre": "Programación II" }
      ]
    }
  ]
}
```

Si la asignatura no tiene correlativas, `condiciones` es una lista vacía. Cada elemento
de `materiasCorrelativas` contiene el `id`, `codigo` y `nombre` vigentes de la asignatura
requerida, y la lista se ordena por `id`. `APROBADA` requiere que la asignatura
correlativa esté aprobada; `REGULAR` admite que esté regular o aprobada. El endpoint
lo pueden leer la administración, `STUDENT` y `TEACHER`. La misma validación se
ejecuta al crear una inscripción.

## Calendario: turnos de examen

### Listar períodos académicos

`GET /api/v1/planificacion/periodos`

```json
[
  {
    "id": 8,
    "anio": 2026,
    "numero": 2,
    "fechaInicio": "2026-08-01",
    "fechaFin": "2026-11-30",
    "inscripcionDesde": "2026-07-01",
    "inscripcionHasta": "2026-07-31"
  }
]
```

### Listar turnos

`GET /api/v1/planificacion/turnos-examen`

La respuesta actual contiene `nombre` (no `titulo`) y las fechas del turno y de su período de inscripción:

```json
[
  {
    "id": 7,
    "nombre": "Turno final diciembre",
    "fechaInicio": "2026-12-01",
    "fechaFin": "2026-12-15",
    "inscripcionDesde": "2026-11-10",
    "inscripcionHasta": "2026-11-25"
  }
]
```

## Evento de notificación de resultado

> **Obsoleto.** El evento oficial del resultado de cursada es `academic.course-result.published.v1`,
> publicado por M9 en CORE (`POST /internal/v1/events`, `source` = `academic`); ver "Publicación" en
> `INTEGRACION_CORE.md`. El JSON siguiente es el formato legado del publicador Rabbit propio
> (`ANALYTICS_QUEUE_ENABLED`, exchange `academica.eventos`), que está apagado y no puede usarse con el
> RabbitMQ de CORE. Docencia (G2) no publica un evento propio de resultado: informa el resultado a M9
> con los `PUT` de "Fuente de verdad de la nota final (I-22)" y M9 lo publica.

Al publicar un resultado final (`APROBADO` o `DESAPROBADO`; `fechaResultado` siempre viene informada), el servicio construye este evento. Si `ANALYTICS_QUEUE_ENABLED=true`, lo publica como JSON en RabbitMQ después de confirmar la transacción. Los reintentos del mismo alumno y curso conservan `eventId` para que Analítica pueda deduplicarlos. En una cursada desaprobada sin nota, `payload.notaFinal` es `null` y `aprobado` es `false`. Sólo se publica cuando cambia el estado, la nota o la fecha.

```json
{
  "eventId": "acad-res-00000000-0000-4000-9000-000000000456-curso-42",
  "sourceModule": "academica",
  "eventType": "resultado.publicado",
  "occurredAt": "2026-09-30T14:30:00Z",
  "payload": {
    "alumnoId": "00000000-0000-4000-9000-000000000456",
    "cursoId": 42,
    "materia": "BDD-310",
    "comision": "B1",
    "docente": "00000000-0000-4000-a000-000000000012",
    "sede": "Sede Montserrat",
    "cuatrimestre": "2026-2Q",
    "notaFinal": 8.0,
    "estado": "APROBADO",
    "aprobado": true,
    "fechaResultado": "2026-09-30"
  }
}
```

El exchange, cola y routing key se configuran con `ANALYTICS_QUEUE_EXCHANGE`,
`ANALYTICS_QUEUE_NAME` y `ANALYTICS_QUEUE_ROUTING_KEY`, respectivamente. Por defecto:
`academica.eventos`, `analitica.resultados` y `resultado.publicado`.

## Entidades y referencias para desarrollo local

Los módulos pueden copiar estos modelos mínimos para desarrollar con datos locales. Los IDs de `asignaturaId`, `periodoId`, `sedeId`, `cursoId`, `alumnoId` y `docenteId` son referencias de integración. En producción, cada módulo debe tratar como fuente de verdad los datos del servicio propietario.

| Entidad | Campos del modelo actual relevantes para integración |
| --- | --- |
| `Curso` | `id: Long`, `codigo: String`, `asignaturaId: Long`, `periodoId: Long`, `sedeId: Long`, `modalidad: ModalidadCurso`, `estado: EstadoCurso`, `cupoMaximo: int`, `fechaInicio: LocalDate`, `fechaFin: LocalDate`, `turno: TurnoCurso`, `horaInicio: LocalTime`, `horaFin: LocalTime`, `diaSemana: DayOfWeek`, `aulaId: Long?`; las respuestas incluyen `sedeNombre: String` y `aulaNombre: String?` |
| `InscripcionCurso` | `id: Long`, `cursoId: Long`, `alumnoId: String`, `fechaInscripcion: LocalDate`, `estado: EstadoInscripcionCurso`, `notaFinal: BigDecimal?`, `fechaResultado: LocalDate?` |
| `Asignatura` | `id: Long`, `codigo: String`, `nombre: String`, `anio: int`, `creditos: int`, `cargaHoraria: int`, `estado: EstadoAcademico`, `planId: Long` |
| `Correlatividad` | `id: Long`, `asignaturaId: Long`, `correlativaId: Long`, `tipo: Correlatividad.Tipo` |
| `RegularidadCurso` | `id: Long`, `cursoId: Long` único, `codigo: String`, `asistenciaMinima: BigDecimal`, `promedioMinimo: BigDecimal` |
| `PeriodoAcademico` | `id: Long`, `anio: int`, `numero: int`, `fechaInicio: LocalDate`, `fechaFin: LocalDate`, `inscripcionDesde: LocalDate`, `inscripcionHasta: LocalDate` |
| `TurnoExamen` | `id: Long`, `nombre: String`, `fechaInicio: LocalDate`, `fechaFin: LocalDate`, `inscripcionDesde: LocalDate`, `inscripcionHasta: LocalDate` |
| `CursoDocente` | `id: Long`, `cursoId: Long`, `docenteId: String`, `rol: RolDocenteCurso` |
| `Sede` | `id: Long`, `backofficeSiteId: UUID?`, `nombre: String`, `direccion: String`, `estado: String` |
| `Aula` | `id: Long`, `backofficeLocationId: UUID?`, `codigo: String`, `nombre: String`, `tipo: TipoUbicacion`, `capacidadMaxima: int`, `sedeId: Long`, `estado: String` |

Enumeraciones usadas por estos modelos:

- `EstadoCurso`: `PLANIFICADO`, `EN_CURSO`, `FINALIZADO`, `CANCELADO`.
- `TurnoCurso`: `TARDE`, `MAÑANA`, `NOCHE`. En `POST /api/v1/planificacion/cursos`, los tres campos son obligatorios y `horaFin` debe ser posterior a `horaInicio`. Los cursos anteriores a esta ampliación pueden devolver `null` en esos campos hasta completar sus datos.
- `EstadoInscripcionCurso`: `INSCRIPTO`, `CURSANDO`, `BAJA`, `REGULAR`, `LIBRE`, `APROBADO`, `DESAPROBADO`.
- `diaSemana` (`DayOfWeek`): `MONDAY`, `TUESDAY`, `WEDNESDAY`, `THURSDAY`, `FRIDAY`, `SATURDAY`. M9 rechaza `SUNDAY` al crear o reprogramar un curso, y la base tiene el check `ck_cursos_dia_semana` (migración 11).
- `RolDocenteCurso`: `TITULAR`, `ADJUNTO`, `AUXILIAR`.
- `Correlatividad.Tipo`: `REGULAR`, `APROBADA`.
- `ModalidadCurso` y `EstadoAcademico`: replicar los valores del servicio antes de intercambiar esos campos.

Para mantener los ejemplos en sincronía, los campos de respuesta reflejan los DTOs del backend. El modelo local de otro módulo puede ser más pequeño, pero debe conservar el significado y los identificadores compartidos.
