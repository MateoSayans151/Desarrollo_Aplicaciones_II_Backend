package ar.edu.universidad.gestionacademica.Integracion.Core;

import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.InscripcionCurso;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Evento de dominio (I-03): cambió el resultado de cursada de una inscripción. Lo publica
 * {@code CursoServicio} en cada punto que modifica estado, nota o fecha de resultado de una
 * {@link InscripcionCurso}, y lo convierte en academic.course-result.published.v1
 * {@link PublicadorResultadosCursada} antes del commit.
 * <p>
 * Regla ({@link #debePublicarse}): se publica cuando cambia algo (estado, nota o fecha de resultado)
 * y el estado anterior o el nuevo es uno "con resultado" ({@link #ESTADOS_CON_RESULTADO}). Así viajan
 * los resultados nuevos (CURSANDO→LIBRE), las correcciones (APROBADO 8→9), las rectificaciones que
 * dejan de ser resultado (APROBADO→REGULAR) y las reinscripciones (BAJA→INSCRIPTO); no viajan los
 * avances sin resultado (INSCRIPTO→CURSANDO) ni los reintentos idénticos.
 *
 * @param cursoId        curso de la inscripción
 * @param alumnoId       alumno (userId de CORE)
 * @param inscripcionId  id de la inscripción (puede ser null si todavía no se persistió)
 * @param estadoAnterior estado antes del cambio (null si la inscripción es nueva)
 * @param estadoNuevo    estado después del cambio
 * @param fechaCambio    día del cambio: resultDate cuando la inscripción no tiene fecha de resultado
 */
public record CambioResultadoCursada(Long cursoId, String alumnoId, Long inscripcionId,
                                     EstadoInscripcionCurso estadoAnterior, EstadoInscripcionCurso estadoNuevo,
                                     LocalDate fechaCambio) {

    /** Estados que constituyen un resultado de cursada para Analítica. */
    public static final Set<EstadoInscripcionCurso> ESTADOS_CON_RESULTADO = Collections.unmodifiableSet(
            EnumSet.of(EstadoInscripcionCurso.APROBADO, EstadoInscripcionCurso.DESAPROBADO,
                    EstadoInscripcionCurso.LIBRE, EstadoInscripcionCurso.BAJA));

    /** Estado, nota y fecha de resultado de una inscripción en un momento dado. */
    public record Foto(EstadoInscripcionCurso estado, BigDecimal notaFinal, LocalDate fechaResultado) {
        public static Foto de(InscripcionCurso inscripcion) {
            return new Foto(inscripcion.getEstado(), inscripcion.getNotaFinal(), inscripcion.getFechaResultado());
        }
    }

    /**
     * @param antes   foto previa al cambio; null si la inscripción es nueva
     * @param despues foto posterior al cambio
     */
    public static boolean debePublicarse(Foto antes, Foto despues) {
        if (despues == null) return false;
        boolean cambio = antes == null
                || antes.estado() != despues.estado()
                || !mismaNota(antes.notaFinal(), despues.notaFinal())
                || !Objects.equals(antes.fechaResultado(), despues.fechaResultado());
        if (!cambio) return false;
        return (antes != null && conResultado(antes.estado())) || conResultado(despues.estado());
    }

    /** El evento a publicar para la inscripción ya modificada, si la regla lo pide. */
    public static Optional<CambioResultadoCursada> detectar(Foto antes, InscripcionCurso inscripcion) {
        if (inscripcion == null || !debePublicarse(antes, Foto.de(inscripcion))) return Optional.empty();
        return Optional.of(new CambioResultadoCursada(inscripcion.getCurso().getId(), inscripcion.getAlumnoId(),
                inscripcion.getId(), antes == null ? null : antes.estado(), inscripcion.getEstado(),
                LocalDate.now()));
    }

    private static boolean conResultado(EstadoInscripcionCurso estado) {
        return estado != null && ESTADOS_CON_RESULTADO.contains(estado);
    }

    private static boolean mismaNota(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }
}
