package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.Curso;
import ar.edu.universidad.gestionacademica.Entidades.InscripcionCurso;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static ar.edu.universidad.gestionacademica.Modelos.InternoDto.ResultadoCursadaDto;

/**
 * Consultas de sólo lectura para otros módulos (/internal/v1/**) que no tienen equivalente en
 * /api/v1. Hoy: los resultados de cursada que consume Analítica.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConsultasInternasServicio {
    private final InscripcionCursoRepositorio inscripciones;

    /**
     * Todas las inscripciones, incluidas las BAJA: Analítica necesita el denominador completo
     * (abandono, tasa de aprobación sobre inscriptos) y puede filtrar por {@code estado}.
     * Un período o curso inexistente devuelve una lista vacía.
     */
    public List<ResultadoCursadaDto> resultadosCursada(Long periodoId, Long cursoId) {
        List<InscripcionCurso> encontradas;
        if (cursoId != null && periodoId != null) {
            encontradas = inscripciones.findResultadosByCursoIdAndCursoPeriodoIdOrderByAlumnoIdAsc(cursoId, periodoId);
        } else if (cursoId != null) {
            encontradas = inscripciones.findResultadosByCursoIdOrderByAlumnoIdAsc(cursoId);
        } else if (periodoId != null) {
            encontradas = inscripciones.findResultadosByCursoPeriodoIdOrderByCursoCodigoAscAlumnoIdAsc(periodoId);
        } else {
            encontradas = inscripciones.findResultadosByOrderByCursoPeriodoIdDescCursoCodigoAscAlumnoIdAsc();
        }
        return encontradas.stream().map(ConsultasInternasServicio::resultado).toList();
    }

    private static ResultadoCursadaDto resultado(InscripcionCurso i) {
        Curso c = i.getCurso();
        return new ResultadoCursadaDto(i.getId(), c.getId(), c.getCodigo(),
                c.getAsignatura().getId(), c.getAsignatura().getCodigo(), c.getAsignatura().getNombre(),
                c.getPeriodo().getId(), c.getSede().getId(), i.getAlumnoId(),
                i.getEstado(), i.getNotaFinal(), i.getFechaInscripcion(), i.getFechaResultado());
    }
}
