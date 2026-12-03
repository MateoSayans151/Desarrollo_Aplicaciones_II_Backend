package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.CursoDocente;
import ar.edu.universidad.gestionacademica.Entidades.InscripcionCurso;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Integracion.Core.PublicadorResultadosCursada;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static ar.edu.universidad.gestionacademica.Modelos.InternoDto.PaginaResultadosCursadaDto;

/**
 * Consultas de sólo lectura para otros módulos (/internal/v1/**) que no tienen equivalente en
 * /api/v1. Hoy: el backfill de resultados de cursada que consume Analítica (I-03).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConsultasInternasServicio {
    public static final int LIMITE_POR_DEFECTO = 100;
    public static final int LIMITE_MINIMO = 1;
    public static final int LIMITE_MAXIMO = 500;
    private static final String PREFIJO_CURSOR = "enrollment:";

    private final InscripcionCursoRepositorio inscripciones;
    private final CursoDocenteRepositorio cursoDocentes;

    /**
     * Backfill de academic.course-result.published.v1: todas las inscripciones del filtro, en
     * cualquier estado (incluidas BAJA, CURSANDO, etc.: Analítica calcula sobre {@code status}),
     * paginadas por id de inscripción ascendente (keyset). Cada item es el mismo {@code data} del
     * evento. Un período o curso inexistente devuelve una página vacía.
     *
     * @param cursor opaco: el {@code nextCursor} de la página anterior, o null para la primera
     * @param limite 1..500; null = 100
     */
    public PaginaResultadosCursadaDto resultadosCursada(Long periodoId, Long cursoId, String cursor, Integer limite) {
        int tamanio = validarLimite(limite);
        long desdeId = cursor == null || cursor.isBlank() ? 0L : decodificarCursor(cursor);
        // Uno más que el límite para saber si hay otra página sin un count.
        Pageable pagina = PageRequest.of(0, tamanio + 1);
        List<InscripcionCurso> encontradas;
        if (cursoId != null && periodoId != null) {
            encontradas = inscripciones.findResultadosByCursoIdAndCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(
                    cursoId, periodoId, desdeId, pagina);
        } else if (cursoId != null) {
            encontradas = inscripciones.findResultadosByCursoIdAndIdGreaterThanOrderByIdAsc(cursoId, desdeId, pagina);
        } else if (periodoId != null) {
            encontradas = inscripciones.findResultadosByCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(
                    periodoId, desdeId, pagina);
        } else {
            encontradas = inscripciones.findResultadosByIdGreaterThanOrderByIdAsc(desdeId, pagina);
        }
        boolean hayMas = encontradas.size() > tamanio;
        List<InscripcionCurso> items = hayMas ? encontradas.subList(0, tamanio) : encontradas;
        Map<Long, List<CursoDocente>> docentes = docentesPorCurso(items);
        List<Map<String, Object>> datos = items.stream()
                .map(i -> PublicadorResultadosCursada.data(i,
                        docentes.getOrDefault(i.getCurso().getId(), List.of()), null))
                .toList();
        String siguiente = hayMas ? codificarCursor(items.get(items.size() - 1).getId()) : null;
        return new PaginaResultadosCursadaDto(datos, siguiente);
    }

    /**
     * Un parámetro con alias (periodId/periodoId, courseId/cursoId): vale el que venga; si vienen
     * los dos tienen que coincidir.
     */
    public static Long parametroConAlias(String nombre, Long valor, String nombreAlias, Long alias) {
        if (valor != null && alias != null && !valor.equals(alias)) {
            throw new ReglaNegocioException("Los parámetros " + nombre + " y " + nombreAlias
                    + " son equivalentes y no pueden tener valores distintos");
        }
        return valor != null ? valor : alias;
    }

    static int validarLimite(Integer limite) {
        if (limite == null) return LIMITE_POR_DEFECTO;
        if (limite < LIMITE_MINIMO || limite > LIMITE_MAXIMO) {
            throw new ReglaNegocioException("El parámetro limit debe estar entre " + LIMITE_MINIMO
                    + " y " + LIMITE_MAXIMO);
        }
        return limite;
    }

    static String codificarCursor(Long ultimoId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((PREFIJO_CURSOR + ultimoId).getBytes(StandardCharsets.UTF_8));
    }

    static long decodificarCursor(String cursor) {
        try {
            String texto = new String(Base64.getUrlDecoder().decode(cursor.trim()), StandardCharsets.UTF_8);
            if (texto.startsWith(PREFIJO_CURSOR)) {
                long id = Long.parseLong(texto.substring(PREFIJO_CURSOR.length()));
                if (id >= 0) return id;
            }
        } catch (IllegalArgumentException invalido) {
            // NumberFormatException es una IllegalArgumentException: cae acá también.
        }
        throw new ReglaNegocioException("El parámetro cursor no es válido: usá el nextCursor de la página anterior");
    }

    /** Docentes de todos los cursos de la página en una sola consulta. */
    private Map<Long, List<CursoDocente>> docentesPorCurso(List<InscripcionCurso> items) {
        Set<Long> cursoIds = items.stream().map(i -> i.getCurso().getId())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (cursoIds.isEmpty()) return Map.of();
        return cursoDocentes.findByCursoIdIn(cursoIds).stream()
                .collect(Collectors.groupingBy(cd -> cd.getCurso().getId(), LinkedHashMap::new, Collectors.toList()));
    }
}
