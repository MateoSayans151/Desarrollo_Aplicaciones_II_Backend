-- I-36 (TEST-INT): los ids de alumno y docente tienen que ser UUID.
--
-- En todo el sistema el id de alumno/docente es el userId de CORE/Backoffice (un UUID). Los
-- datos de prueba viejos de M9 (init/02-datos-prueba.sql antes de I-36) usaban 'alumno-1001',
-- 'docente-2001', etc. Docencia (G2) busca a cada alumno del padrón en Backoffice
-- (GET /internal/v1/users/{userId}, que exige UUID), recibe 400 y aborta todo el padrón/acta.
--
-- Columnas que guardan ids de persona en M9:
--   * inscripciones_curso.alumno_id  (VARCHAR(100), UNIQUE (curso_id, alumno_id))
--   * curso_docentes.docente_id      (VARCHAR(100), UNIQUE (curso_id, docente_id))
--
-- Mapeo (el mismo que usa hoy init/02-datos-prueba.sql; el número queda en los últimos 12 dígitos):
--   'alumno-<N>'  -> '00000000-0000-4000-9000-' || lpad(N, 12, '0')   ej. alumno-1001  -> 00000000-0000-4000-9000-000000001001
--   'docente-<N>' -> '00000000-0000-4000-a000-' || lpad(N, 12, '0')   ej. docente-2001 -> 00000000-0000-4000-a000-000000002001
-- Sólo se corrigen ids con ese patrón exacto (minúsculas, N de 1 a 12 dígitos), alumno-<N> en
-- alumno_id y docente-<N> en docente_id. Los UUID no se tocan. Cualquier otro formato sólo se lista
-- en el diagnóstico ("FORMATO DESCONOCIDO") para revisarlo a mano: no sabemos a qué usuario real
-- corresponde.
--
-- Conflictos: si en el mismo curso ya hay otra fila que terminaría con el mismo UUID (la persona
-- ya está inscripta/asignada con ese UUID, o hay dos ids semilla que dan el mismo UUID, como
-- 'alumno-1001' y 'alumno-01001'), esa fila NO se corrige (el UPDATE fallaría por la UNIQUE) y
-- queda marcada "CONFLICTO" en el diagnóstico y en la verificación. Qué hacer: comparar las dos
-- filas del curso, quedarse con la que tenga el dato correcto (estado y nota en inscripciones,
-- rol en curso_docentes), borrar la otra y volver a correr este script, por ejemplo:
--   DELETE FROM inscripciones_curso WHERE id = <fila_id>;
--   DELETE FROM curso_docentes      WHERE id = <fila_id>;
--
-- NO se modifican eventos_publicados.sobre ni eventos_recibidos.payload: son el histórico de lo
-- que se publicó/recibió en CORE. El paso 1b sólo lista los eventos del outbox que todavía no se
-- enviaron y mencionan un id semilla (se van a enviar con el id viejo; decidir a mano).
--
-- Los UUID resultantes no existen como usuarios en Backoffice: Backoffice va a responder 404 (no
-- 400) para esos alumnos/docentes de demo.
--
-- Es idempotente y segura para producción (Railway/Supabase): corrige sólo el patrón semilla, en
-- una transacción, con las tablas bloqueadas contra escrituras mientras dura. Se puede correr
-- varias veces; la segunda no cambia nada.
-- Cómo correrla: primero sólo el paso 1 (1a y 1b, cada consulta por separado en el editor de
-- Supabase, que muestra sólo el último resultado); si no hay CONFLICTO o ya se resolvieron,
-- correr el archivo completo. El último resultado (paso 3) tiene que dar todo 0.

-- 1a. Diagnóstico: ids de alumno/docente que no son UUID, con el UUID destino y la acción.
WITH ids AS (
    SELECT 'inscripciones_curso' AS tabla, 'alumno_id' AS columna, i.id AS fila_id, i.curso_id,
           i.alumno_id AS id_actual,
           CASE WHEN i.alumno_id ~ '^alumno-[0-9]{1,12}$'
                THEN '00000000-0000-4000-9000-' || lpad(substring(i.alumno_id FROM '^alumno-([0-9]{1,12})$'), 12, '0')
           END AS uuid_destino
    FROM inscripciones_curso i
    UNION ALL
    SELECT 'curso_docentes', 'docente_id', d.id, d.curso_id,
           d.docente_id,
           CASE WHEN d.docente_id ~ '^docente-[0-9]{1,12}$'
                THEN '00000000-0000-4000-a000-' || lpad(substring(d.docente_id FROM '^docente-([0-9]{1,12})$'), 12, '0')
           END
    FROM curso_docentes d
), finales AS (
    SELECT tabla, fila_id, curso_id, lower(COALESCE(uuid_destino, id_actual)) AS id_final
    FROM ids
)
SELECT ids.tabla, ids.columna, ids.fila_id, ids.curso_id, c.codigo AS curso_codigo,
       ids.id_actual, ids.uuid_destino,
       CASE
           WHEN ids.uuid_destino IS NULL THEN 'FORMATO DESCONOCIDO: revisar a mano (no se corrige)'
           WHEN EXISTS (SELECT 1 FROM finales f
                        WHERE f.tabla = ids.tabla AND f.curso_id = ids.curso_id
                          AND f.id_final = ids.uuid_destino AND f.fila_id <> ids.fila_id)
               THEN 'CONFLICTO: el UUID destino ya está en el curso (ver comentario inicial)'
           ELSE 'SE CORRIGE'
       END AS accion
FROM ids
JOIN cursos c ON c.id = ids.curso_id
WHERE ids.id_actual !~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
ORDER BY ids.tabla, ids.curso_id, ids.id_actual;

-- 1b. Informativo: eventos del outbox aún no enviados a CORE que mencionan un id semilla.
--     No se modifican (ver comentario inicial).
SELECT event_id, tipo, estado, creado_en, intentos
FROM eventos_publicados
WHERE estado <> 'ENVIADO'
  AND sobre ~ '"(alumno|docente)-[0-9]+"'
ORDER BY creado_en;

-- 2. Corrección: sólo ids con el patrón semilla y sin conflicto, en una transacción.
BEGIN;

-- Evita que entre el cálculo y el UPDATE se inscriba o asigne a alguien en los mismos cursos.
-- Las lecturas siguen funcionando; las escrituras esperan a que termine (es un instante).
LOCK TABLE inscripciones_curso, curso_docentes IN SHARE ROW EXCLUSIVE MODE;

WITH mapeo AS (
    SELECT i.id, i.curso_id,
           '00000000-0000-4000-9000-' || lpad(substring(i.alumno_id FROM '^alumno-([0-9]{1,12})$'), 12, '0') AS uuid_destino
    FROM inscripciones_curso i
    WHERE i.alumno_id ~ '^alumno-[0-9]{1,12}$'
), finales AS (
    SELECT i.id, i.curso_id, lower(COALESCE(m.uuid_destino, i.alumno_id)) AS id_final
    FROM inscripciones_curso i
    LEFT JOIN mapeo m ON m.id = i.id
)
UPDATE inscripciones_curso i
SET alumno_id = m.uuid_destino
FROM mapeo m
WHERE i.id = m.id
  AND NOT EXISTS (SELECT 1 FROM finales f
                  WHERE f.curso_id = m.curso_id AND f.id_final = m.uuid_destino AND f.id <> m.id);

WITH mapeo AS (
    SELECT d.id, d.curso_id,
           '00000000-0000-4000-a000-' || lpad(substring(d.docente_id FROM '^docente-([0-9]{1,12})$'), 12, '0') AS uuid_destino
    FROM curso_docentes d
    WHERE d.docente_id ~ '^docente-[0-9]{1,12}$'
), finales AS (
    SELECT d.id, d.curso_id, lower(COALESCE(m.uuid_destino, d.docente_id)) AS id_final
    FROM curso_docentes d
    LEFT JOIN mapeo m ON m.id = d.id
)
UPDATE curso_docentes d
SET docente_id = m.uuid_destino
FROM mapeo m
WHERE d.id = m.id
  AND NOT EXISTS (SELECT 1 FROM finales f
                  WHERE f.curso_id = m.curso_id AND f.id_final = m.uuid_destino AND f.id <> m.id);

COMMIT;

-- 3. Verificación: cuántos ids siguen sin ser UUID. Después de una corrida limpia todo da 0.
--    *_semilla_en_conflicto > 0: son los CONFLICTO del paso 1a (resolver y volver a correr).
--    *_no_uuid mayor que su *_semilla_en_conflicto: hay ids de otro formato, revisarlos a mano.
SELECT
    (SELECT count(*) FROM inscripciones_curso
     WHERE alumno_id !~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$') AS alumno_id_no_uuid,
    (SELECT count(*) FROM inscripciones_curso
     WHERE alumno_id ~ '^alumno-[0-9]{1,12}$') AS alumno_id_semilla_en_conflicto,
    (SELECT count(*) FROM curso_docentes
     WHERE docente_id !~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$') AS docente_id_no_uuid,
    (SELECT count(*) FROM curso_docentes
     WHERE docente_id ~ '^docente-[0-9]{1,12}$') AS docente_id_semilla_en_conflicto;
