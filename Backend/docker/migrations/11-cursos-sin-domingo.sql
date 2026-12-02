-- I-21 (TEST-INT): los cursos se dictan de lunes a sábado.
--
-- El backend ya rechaza diaSemana = SUNDAY al crear un curso y al cambiar su horario
-- (400 BUSINESS_RULE_VIOLATION). El Portal de Alumnos (M1) sólo acepta MONDAY..SATURDAY y,
-- si un solo curso del período (aunque esté CANCELADO) trae otro valor, invalida toda la
-- oferta del período (502 UPSTREAM_INVALID). Esta migración:
--   1. lista los cursos que hoy violan la regla (incluidos los CANCELADO);
--   2. agrega el CHECK ck_cursos_dia_semana sólo si no queda ninguno.
--
-- NO corrige datos. Si el paso 1 devuelve filas, hay que decidir a mano cuál es el día real
-- de cada curso y corregirlo antes de volver a correr este script, por ejemplo:
--   UPDATE cursos SET dia_semana = 'SATURDAY' WHERE id = <id>;
-- (revisar antes que el aula esté libre ese día y horario en el período).
-- Mientras haya filas en domingo, el bloque del paso 2 sólo emite un WARNING y no agrega el CHECK.
--
-- Es idempotente: se puede correr varias veces, en Docker local o en la base de Railway/Supabase.
-- dia_semana puede ser NULL en cursos viejos (migración 05); el CHECK no los rechaza.

-- 1. Diagnóstico: cursos fuera de lunes a sábado, cualquiera sea su estado.
SELECT c.id, c.codigo, c.periodo_id, c.estado, c.dia_semana, c.hora_inicio, c.hora_fin, c.aula_id
FROM cursos c
WHERE c.dia_semana IS NOT NULL
  AND c.dia_semana NOT IN ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY')
ORDER BY c.periodo_id, c.codigo;

-- 2. CHECK de lunes a sábado, sólo si no hay filas que lo violen.
DO $$
DECLARE
    invalidos INTEGER;
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'cursos'::regclass
          AND conname = 'ck_cursos_dia_semana'
    ) THEN
        RAISE NOTICE 'ck_cursos_dia_semana ya existe; no hay nada que hacer';
        RETURN;
    END IF;

    SELECT count(*) INTO invalidos
    FROM cursos
    WHERE dia_semana IS NOT NULL
      AND dia_semana NOT IN ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY');

    IF invalidos > 0 THEN
        RAISE WARNING 'Hay % curso(s) fuera de lunes a sábado: corregí su dia_semana a mano y volvé a correr esta migración. El CHECK no se agregó.', invalidos;
        RETURN;
    END IF;

    ALTER TABLE cursos
        ADD CONSTRAINT ck_cursos_dia_semana
        CHECK (dia_semana IN ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'));
    RAISE NOTICE 'ck_cursos_dia_semana agregado';
END $$;

-- 3. Verificación: la primera consulta tiene que dar 0 y la segunda devolver el CHECK.
SELECT count(*) AS cursos_fuera_de_lunes_a_sabado
FROM cursos
WHERE dia_semana IS NOT NULL
  AND dia_semana NOT IN ('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY');

SELECT conname, pg_get_constraintdef(oid) AS definicion
FROM pg_constraint
WHERE conrelid = 'cursos'::regclass
  AND conname = 'ck_cursos_dia_semana';
