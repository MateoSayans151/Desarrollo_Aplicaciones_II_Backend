package ar.edu.universidad.gestionacademica.Integracion.Core;

import ar.edu.universidad.gestionacademica.Entidades.Asignatura;
import ar.edu.universidad.gestionacademica.Entidades.Curso;
import ar.edu.universidad.gestionacademica.Entidades.CursoDocente;
import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.InscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.PlanEstudio;
import ar.edu.universidad.gestionacademica.Entidades.Sede;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * academic.course-result.published.v1 (I-03): M9 es la fuente de verdad del resultado oficial de la
 * cursada y el único productor de este evento. Lo dispara {@link CambioResultadoCursada}, que
 * {@code CursoServicio} publica cada vez que se carga o cambia un resultado (APROBADO, DESAPROBADO,
 * LIBRE, BAJA), incluidas las rectificaciones y reinscripciones que dejan de serlo; repetir el mismo
 * cambio no lo vuelve a publicar.
 * <p>
 * Corre en BEFORE_COMMIT: la transacción del cambio sigue abierta, así que la fila del outbox se
 * confirma junto con el resultado (o se descarta con él), y si no se puede guardar el cambio se
 * revierte. Sin transacción no se ejecuta: no hay outbox sin atomicidad. Los valores salen de la
 * inscripción ya modificada (misma transacción, mismo contexto de persistencia).
 * <p>
 * {@code data} (el mismo formato que los items de GET /internal/v1/resultados-cursada, ver
 * {@link #data}): todos los ids viajan como texto. courseId, subjectId, termId/periodId, careerId,
 * planId, enrollmentId y academicSiteId son ids de M9; siteId es el UUID de Backoffice (null si la
 * sede no está sincronizada); studentId es el userId de CORE y teachers[].teacherId el de cada
 * docente asignado al curso.
 */
@Component
public class PublicadorResultadosCursada {
    private static final Logger log = LoggerFactory.getLogger(PublicadorResultadosCursada.class);

    private final PublicadorEventosCore publicador;
    private final InscripcionCursoRepositorio inscripciones;
    private final CursoDocenteRepositorio cursoDocentes;

    public PublicadorResultadosCursada(PublicadorEventosCore publicador, InscripcionCursoRepositorio inscripciones,
                                       CursoDocenteRepositorio cursoDocentes) {
        this.publicador = publicador;
        this.inscripciones = inscripciones;
        this.cursoDocentes = cursoDocentes;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void registrar(CambioResultadoCursada cambio) {
        if (!publicador.resultadosCursadaHabilitados()) return;
        Optional<InscripcionCurso> inscripcion =
                inscripciones.findByCursoIdAndAlumnoId(cambio.cursoId(), cambio.alumnoId());
        if (inscripcion.isEmpty()) {
            log.warn("No se publica {}: no existe la inscripción del alumno {} en el curso {}",
                    PublicadorEventosCore.RESULTADO_CURSADA, cambio.alumnoId(), cambio.cursoId());
            return;
        }
        publicador.registrar(PublicadorEventosCore.RESULTADO_CURSADA,
                "course/" + cambio.cursoId() + "/student/" + cambio.alumnoId(),
                data(inscripcion.get(), cursoDocentes.findByCursoIdOrderById(cambio.cursoId()),
                        cambio.fechaCambio()));
    }

    /**
     * El {@code data} del evento y cada item del backfill.
     *
     * @param docentes        los CursoDocente del curso de la inscripción (en el orden en que se listan)
     * @param fechaPorDefecto resultDate cuando la inscripción no tiene fecha de resultado (el día del
     *                        cambio en el evento; null en el backfill, donde no se conoce)
     */
    public static Map<String, Object> data(InscripcionCurso inscripcion, List<CursoDocente> docentes,
                                           LocalDate fechaPorDefecto) {
        Curso curso = inscripcion.getCurso();
        Asignatura asignatura = curso.getAsignatura();
        PlanEstudio plan = asignatura.getPlan();
        Sede sede = curso.getSede();
        String periodo = String.valueOf(curso.getPeriodo().getId());
        EstadoInscripcionCurso estado = inscripcion.getEstado();
        boolean resultadoFinal = estado == EstadoInscripcionCurso.APROBADO || estado == EstadoInscripcionCurso.DESAPROBADO;
        LocalDate fecha = inscripcion.getFechaResultado() != null ? inscripcion.getFechaResultado() : fechaPorDefecto;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("courseId", String.valueOf(curso.getId()));
        data.put("courseCode", curso.getCodigo());
        data.put("subjectId", String.valueOf(asignatura.getId()));
        data.put("subjectCode", asignatura.getCodigo());
        data.put("subjectName", asignatura.getNombre());
        data.put("termId", periodo);
        data.put("periodId", periodo);
        data.put("careerId", plan == null || plan.getCarrera() == null ? null : texto(plan.getCarrera().getId()));
        data.put("planId", plan == null ? null : texto(plan.getId()));
        data.put("siteId", sede.getBackofficeSiteId() == null ? null : sede.getBackofficeSiteId().toString());
        data.put("academicSiteId", String.valueOf(sede.getId()));
        data.put("siteName", sede.getNombre());
        data.put("studentId", inscripcion.getAlumnoId());
        data.put("enrollmentId", String.valueOf(inscripcion.getId()));
        data.put("status", estado.name());
        data.put("finalGrade", resultadoFinal ? inscripcion.getNotaFinal() : null);
        data.put("passed", estado == EstadoInscripcionCurso.APROBADO);
        data.put("resultDate", fecha == null ? null : fecha.toString());
        data.put("teachers", docentes(docentes));
        return data;
    }

    private static List<Map<String, Object>> docentes(List<CursoDocente> docentes) {
        List<Map<String, Object>> teachers = new ArrayList<>();
        if (docentes == null) return teachers;
        for (CursoDocente docente : docentes) {
            Map<String, Object> teacher = new LinkedHashMap<>();
            teacher.put("teacherId", docente.getDocenteId());
            teacher.put("role", docente.getRol() == null ? null : docente.getRol().name());
            teachers.add(teacher);
        }
        return teachers;
    }

    private static String texto(Long id) {
        return id == null ? null : id.toString();
    }
}
