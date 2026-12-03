# Base local de desarrollo

Desde `Backend/Backend`, crear e iniciar PostgreSQL:

```powershell
docker compose up -d
```

El contenedor queda disponible en `localhost:5432`, con base `gestion_academica`,
usuario `gestion_academica` y clave `gestion_academica_dev`.

Supabase sigue siendo el comportamiento predeterminado: no actives el perfil `local`
y conservá las variables `DB_*` de Supabase en `.env`. Para ejecutar contra Docker,
configurá las variables `LOCAL_DB_*` de `.env.docker.example` (sin reemplazar las de
Supabase) y arrancá explícitamente con el perfil `local`:

```powershell
./mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

Al crear el volumen por primera vez, PostgreSQL ejecuta en orden los scripts de `init/`:

1. `01-schema-and-data.sql` crea las tablas y el usuario administrador.
2. `02-datos-prueba.sql` carga los datos de prueba: carreras, planes 2025 y 2026 activos y
   un plan 2027 planificado, asignaturas, correlatividades, sedes, aulas, períodos, turnos,
   cursos, inscripciones y reservas.

No hace falta aplicar migraciones: el esquema inicial ya es el vigente.
Para reinicializar los datos de desarrollo se debe bajar el compose con su volumen y
volver a levantarlo:

```powershell
docker compose down -v
docker compose up -d
```

Usuario de prueba: `admin@universidad.edu.ar` / `CambiarEstaClave123!`.

Las columnas para vincular sedes y aulas con Backoffice ya están en el esquema
de volúmenes nuevos. Para una base existente, aplicar manualmente
`docker/migrations/02-backoffice-sites-and-locations.sql`.

El campo `asignaturas.anio` ahora es numerico, en concordancia con la entidad
`Asignatura`. Para una base existente, aplicar manualmente
`docker/migrations/03-asignatura-anio-integer.sql`. La migracion requiere que
los valores almacenados sean niveles numericos.

Para una base existente, aplicar `docker/migrations/04-curso-turno-y-horas.sql`
antes de iniciar el backend actualizado. Agrega `turno`, `hora_inicio` y
`hora_fin` a `cursos`. Los cursos existentes quedan con valores nulos hasta
que se conozcan sus horarios; la API exige los tres campos al crear cursos nuevos.

Después de la migración 04, aplicar `docker/migrations/05-curso-dia-y-aula.sql`.
Agrega `dia_semana` y `aula_id` a `cursos`, traslada el único horario existente
de cada curso y elimina `horarios_curso`. Si algún curso tiene más de un horario,
la migración se detiene sin modificar los datos.

Luego aplicar `docker/migrations/06-regularidad-por-curso.sql`. Crea
`regularidades_curso`, vinculada de forma única a `cursos`, y genera una configuración
de 75% de asistencia mínima y promedio 6.0 para cada curso que todavía no tenga una.
La migración es idempotente y también sincroniza el código almacenado con el del curso.

Por último aplicar `docker/migrations/07-plan-estados-y-correlatividad-unica.sql`.
Reemplaza el check de `planes_estudio.estado` por `PLANIFICADO`/`ACTIVO`, convierte los
valores anteriores y deja una única correlatividad por par de asignaturas, conservando
la más exigente. Es idempotente y también debe aplicarse en Supabase.

Después aplicar `docker/migrations/11-cursos-sin-domingo.sql` (I-21). Primero lista los cursos
cuyo `dia_semana` no va de `MONDAY` a `SATURDAY`, incluidos los `CANCELADO`: un solo curso así
hace que el Portal de Alumnos rechace toda la oferta del período. Si la lista está vacía, agrega
el check `ck_cursos_dia_semana`; si no, emite un WARNING y no cambia nada. La migración no
corrige datos: hay que decidir el día real de cada curso, actualizarlo a mano y volver a
correrla. Es idempotente. Los volúmenes nuevos ya traen el check desde `init/01-schema-and-data.sql`.

Después aplicar `docker/migrations/12-ids-semilla-uuid.sql` (I-36). Los ids de alumno y docente
tienen que ser el UUID de CORE/Backoffice; los datos de prueba viejos usaban `alumno-1001` o
`docente-2001`. La migración funciona así:
- Primero lista los ids que no son UUID y muestra qué va a hacer con cada uno.
- Sólo corrige el patrón de prueba: `alumno-N` pasa a `00000000-0000-4000-9000-` + N con 12
  dígitos, y `docente-N` a `00000000-0000-4000-a000-…`.
- Saltea los conflictos con la restricción única y deja los demás formatos para revisar a mano.
- No toca los eventos históricos y es idempotente. Al final, la verificación tiene que dar todo 0.

Los volúmenes nuevos ya traen esos UUID desde `init/02-datos-prueba.sql`.

`init/02-datos-prueba.sql` también puede ejecutarse a mano en Supabase, sobre tablas académicas
vacías y después de la migración 07. No modifica `usuarios` y usa fechas fijas de 2025 a 2027.

### Cambios de esquema

El período académico ahora incluye `inscripcionDesde` e `inscripcionHasta`.
Si el volumen `postgres_data` ya existía antes de este cambio y es sólo de
desarrollo, recrealo con los comandos anteriores. Esto borra los datos locales;
no lo uses para una base con información que debas conservar.
