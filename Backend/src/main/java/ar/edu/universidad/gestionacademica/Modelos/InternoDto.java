package ar.edu.universidad.gestionacademica.Modelos;

import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Respuestas propias de /internal/v1/** que no tienen equivalente en /api/v1. */
public final class InternoDto {
    private InternoDto() { }

    /**
     * Una fila por inscripción a un curso, plana para que Analítica agregue sin más llamadas.
     * {@code notaFinal} y {@code fechaResultado} son null mientras no haya resultado final.
     */
    public record ResultadoCursadaDto(Long inscripcionId, Long cursoId, String cursoCodigo,
                                      Long asignaturaId, String asignaturaCodigo, String asignaturaNombre,
                                      Long periodoId, Long sedeId, String alumnoId,
                                      EstadoInscripcionCurso estado, BigDecimal notaFinal,
                                      LocalDate fechaInscripcion, LocalDate fechaResultado) { }
}
