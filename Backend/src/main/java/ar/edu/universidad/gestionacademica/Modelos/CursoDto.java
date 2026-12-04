package ar.edu.universidad.gestionacademica.Modelos;

import ar.edu.universidad.gestionacademica.Entidades.*;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;

public final class CursoDto {
    private CursoDto() { }

    public record CrearCursoDto(
            @NotBlank
            @Pattern(regexp = "^[A-Z]{3}[0-9]?-[0-9]{3}$",
                     message = "debe tener el formato ARQ-001 o ARQ1-001")
            String codigo,
            @NotNull Long asignaturaId,
            @NotNull Long periodoId,
            @NotNull Long sedeId,
            @NotNull ModalidadCurso modalidad,
            @Positive int cupoMaximo,
            @NotNull LocalDate fechaInicio,
            @NotNull LocalDate fechaFin,
            @NotNull TurnoCurso turno,
            @NotNull LocalTime horaInicio,
            @NotNull LocalTime horaFin,
            @NotNull DayOfWeek diaSemana,
            @NotNull Long aulaId,
            @NotNull @DecimalMin("0.0") @DecimalMax("100.0") BigDecimal asistenciaMinima,
            @NotNull @DecimalMin("0.0") @DecimalMax("10.0") BigDecimal promedioMinimo) { }

    public record CursoRespuestaDto(Long id, String codigo, Long asignaturaId, Long periodoId, Long sedeId,
                                    ModalidadCurso modalidad, EstadoCurso estado, int cupoMaximo,
                                    LocalDate fechaInicio, LocalDate fechaFin, TurnoCurso turno,
                                    LocalTime horaInicio, LocalTime horaFin, DayOfWeek diaSemana,
                                    Long aulaId, long inscriptosActivos, String sedeNombre,
                                    String aulaNombre) { }

    public record ActualizarEstadoCursoDto(@NotNull EstadoCurso estado) { }

    /**
     * W-59: en UADEnet el id de alumno y de docente es el userId de CORE/Backoffice, un UUID canónico
     * (8-4-4-4-12 hex, mayúsculas o minúsculas). Al dar de alta una inscripción o asignar un docente se
     * rechaza cualquier otro texto (I-36: ids como 'alumno-1001' que Backoffice no reconoce). No se
     * normaliza a minúsculas: el alumno que se inscribe a sí mismo se compara tal cual con el sub del JWT.
     */
    public static final String USER_ID_CORE = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";

    public static final String DOCENTE_ID_INVALIDO = "docenteId tiene que ser el userId (UUID) de CORE/Backoffice";
    public static final String ALUMNO_ID_INVALIDO = "alumnoId tiene que ser el userId (UUID) de CORE/Backoffice";

    // @NotNull + @Pattern (y no @NotBlank): el vacío lo rechaza el patrón, así el campo tiene un único mensaje.
    public record CrearCursoDocenteDto(
            @NotNull(message = DOCENTE_ID_INVALIDO) @Pattern(regexp = USER_ID_CORE, message = DOCENTE_ID_INVALIDO)
            String docenteId,
            @NotNull RolDocenteCurso rol) { }
    /** Cambio de rol de un docente ya asignado (PUT /cursos/{cursoId}/docentes/{docenteId}). */
    public record ActualizarRolDocenteDto(@NotNull RolDocenteCurso rol) { }
    public record CursoDocenteRespuestaDto(Long id, String docenteId, RolDocenteCurso rol) { }

    public record CrearInscripcionCursoDto(
            @NotNull(message = ALUMNO_ID_INVALIDO) @Pattern(regexp = USER_ID_CORE, message = ALUMNO_ID_INVALIDO)
            String alumnoId) { }
    public record ActualizarInscripcionCursoDto(@NotNull EstadoInscripcionCurso estado,
                                                 @DecimalMin("0.0") @DecimalMax("10.0") BigDecimal notaFinal,
                                                 LocalDate fechaResultado) { }
    public record InscripcionCursoRespuestaDto(Long id, String alumnoId, LocalDate fechaInscripcion,
                                               EstadoInscripcionCurso estado, BigDecimal notaFinal,
                                               LocalDate fechaResultado) { }

    public record CargarNotaFinalDto(@NotNull @DecimalMin("0.0") @DecimalMax("10.0") BigDecimal notaFinal,
                                    @NotNull EstadoInscripcionCurso estado, LocalDate fechaResultado) { }
    public record NotaFinalCursoRespuestaDto(String alumnoId, BigDecimal notaFinal,
                                            EstadoInscripcionCurso estado, LocalDate fechaResultado) { }

    public record ActualizarHorarioCursoDto(@NotNull Long aulaId, @NotNull DayOfWeek diaSemana,
                                            @NotNull LocalTime horaInicio, @NotNull LocalTime horaFin) { }

    public record AsignaturaResumenDto(Long id, String codigo, String nombre) { }
    public record PeriodoResumenDto(Long id, int anio, int numero, LocalDate fechaInicio,
                                    LocalDate fechaFin, LocalDate inscripcionDesde,
                                    LocalDate inscripcionHasta) { }
    public record CursoAcademicoRespuestaDto(Long id, String codigo, AsignaturaResumenDto asignatura,
                                             PeriodoResumenDto periodo, Long sedeId, ModalidadCurso modalidad,
                                             EstadoCurso estado, int cupoMaximo, LocalDate fechaInicio,
                                             LocalDate fechaFin, TurnoCurso turno, LocalTime horaInicio,
                                             LocalTime horaFin, DayOfWeek diaSemana, Long aulaId,
                                             long inscriptosActivos, String sedeNombre,
                                             String aulaNombre) { }
    public record CursoDetalleAcademicoRespuestaDto(CursoAcademicoRespuestaDto curso,
                                                    List<CursoDocenteRespuestaDto> docentes,
                                                    List<InscripcionCursoRespuestaDto> inscripciones) { }

    public record InscripcionAlumnoRespuestaDto(Long id, String alumnoId, LocalDate fechaInscripcion,
                                                EstadoInscripcionCurso estado, BigDecimal notaFinal,
                                                LocalDate fechaResultado, CursoAcademicoRespuestaDto curso) { }
}
