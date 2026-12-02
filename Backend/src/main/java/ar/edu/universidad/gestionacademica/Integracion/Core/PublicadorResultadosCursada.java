package ar.edu.universidad.gestionacademica.Integracion.Core;

import ar.edu.universidad.gestionacademica.Entidades.Asignatura;
import ar.edu.universidad.gestionacademica.Entidades.Curso;
import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.InscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.Sede;
import ar.edu.universidad.gestionacademica.Integracion.Analitica.EventoResultadoPublicado;
import ar.edu.universidad.gestionacademica.Modelos.EventoNotificacionDto;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * academic.course-result.published.v1 (I-03): M9 es la fuente de verdad del resultado oficial de la
 * cursada y el único productor de este evento. Lo dispara {@code CursoServicio} cuando un
 * resultado final (APROBADO o DESAPROBADO) cambia; repetir el mismo PUT no lo vuelve a publicar.
 * <p>
 * Corre en BEFORE_COMMIT: la transacción del cambio sigue abierta, así que la fila del outbox se
 * confirma junto con el resultado (o se descarta con él), y si no se puede guardar el cambio se
 * revierte. Sin transacción no se ejecuta: no hay outbox sin atomicidad.
 * <p>
 * {@code data}: todos los ids viajan como texto. courseId, subjectId, termId, enrollmentId y
 * academicSiteId son ids de M9 (los mismos de /internal/v1/resultados-cursada y de
 * academic.term-defined.v1 / academic.exam-scheduled.v1); siteId es el UUID de Backoffice, como en
 * academic.exam-scheduled.v1 (null si la sede no está sincronizada); studentId es el userId de CORE.
 * finalGrade es número o null (una cursada desaprobada puede cerrarse sin nota).
 */
@Component
public class PublicadorResultadosCursada {
    private static final Logger log = LoggerFactory.getLogger(PublicadorResultadosCursada.class);

    private final PublicadorEventosCore publicador;
    private final InscripcionCursoRepositorio inscripciones;

    public PublicadorResultadosCursada(PublicadorEventosCore publicador, InscripcionCursoRepositorio inscripciones) {
        this.publicador = publicador;
        this.inscripciones = inscripciones;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void registrar(EventoResultadoPublicado evento) {
        if (!publicador.resultadosCursadaHabilitados()) return;
        EventoNotificacionDto.Payload resultado = evento.evento().payload();
        Optional<InscripcionCurso> inscripcion =
                inscripciones.findByCursoIdAndAlumnoId(resultado.cursoId(), resultado.alumnoId());
        if (inscripcion.isEmpty()) {
            log.warn("No se publica {}: no existe la inscripción del alumno {} en el curso {}",
                    PublicadorEventosCore.RESULTADO_CURSADA, resultado.alumnoId(), resultado.cursoId());
            return;
        }
        publicador.registrar(PublicadorEventosCore.RESULTADO_CURSADA,
                "course/" + resultado.cursoId() + "/student/" + resultado.alumnoId(),
                data(inscripcion.get(), resultado));
    }

    /** Estado, nota y fecha salen del evento (lo que cambió); el resto, de la inscripción. */
    static Map<String, Object> data(InscripcionCurso inscripcion, EventoNotificacionDto.Payload resultado) {
        Curso curso = inscripcion.getCurso();
        Asignatura asignatura = curso.getAsignatura();
        Sede sede = curso.getSede();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("courseId", String.valueOf(curso.getId()));
        data.put("courseCode", curso.getCodigo());
        data.put("subjectId", String.valueOf(asignatura.getId()));
        data.put("subjectCode", asignatura.getCodigo());
        data.put("subjectName", asignatura.getNombre());
        data.put("termId", String.valueOf(curso.getPeriodo().getId()));
        data.put("siteId", sede.getBackofficeSiteId() == null ? null : sede.getBackofficeSiteId().toString());
        data.put("academicSiteId", String.valueOf(sede.getId()));
        data.put("siteName", sede.getNombre());
        data.put("studentId", inscripcion.getAlumnoId());
        data.put("enrollmentId", String.valueOf(inscripcion.getId()));
        data.put("status", resultado.estado().name());
        data.put("finalGrade", resultado.notaFinal());
        data.put("passed", resultado.estado() == EstadoInscripcionCurso.APROBADO);
        data.put("resultDate", resultado.fechaResultado() == null ? null : resultado.fechaResultado().toString());
        return data;
    }
}
