package ar.edu.universidad.gestionacademica.Controllers;

import ar.edu.universidad.gestionacademica.BusinessLogic.ConsultasInternasServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.EstructuraAcademicaServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.PlanificacionServicio;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto.CursoDetalleAcademicoRespuestaDto;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto.CursoRespuestaDto;
import ar.edu.universidad.gestionacademica.Modelos.InternoDto.PaginaResultadosCursadaDto;
import ar.edu.universidad.gestionacademica.Modelos.PlanificacionDto.PeriodoRespuestaDto;
import ar.edu.universidad.gestionacademica.Modelos.PlanificacionDto.SedeRespuestaDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static ar.edu.universidad.gestionacademica.Modelos.EstructuraAcademicaDto.*;

/**
 * Rutas backend a backend para otros módulos (Backoffice en el alta de alumnos, Analítica en el
 * tablero académico). Se llaman directo, sin pasar por el gateway, con el token de servicio de
 * CORE; qué servicios entran lo define {@code CORE_INTERNAL_ALLOWED_SERVICES}. Sólo lectura.
 * Devuelven lo mismo que sus equivalentes de /api/v1, salvo resultados-cursada, que es propia.
 */
@RestController
@RequestMapping("/internal/v1")
@RequiredArgsConstructor
public class InternoController {
    private final EstructuraAcademicaServicio servicio;
    private final PlanificacionServicio planificacion;
    private final CursoServicio cursos;
    private final ConsultasInternasServicio consultas;

    @GetMapping("/carreras")
    public List<CarreraRespuestaDto> carreras() { return servicio.listarCarreras(); }

    @GetMapping("/carreras/con-ultimo-plan-activo")
    public List<CarreraRespuestaDto> carrerasConUltimoPlanActivo() { return servicio.listarCarreras(); }

    @GetMapping("/carreras/{carreraId}/planes")
    public List<PlanRespuestaDto> planes(@PathVariable Long carreraId) { return servicio.listarPlanes(carreraId); }

    @GetMapping("/planes/{planId}/asignaturas")
    public List<AsignaturaRespuestaDto> asignaturas(@PathVariable Long planId) {
        return servicio.listarAsignaturas(planId);
    }

    /** = GET /api/v1/planificacion/periodos */
    @GetMapping("/periodos")
    public List<PeriodoRespuestaDto> periodos() { return planificacion.listarPeriodos(); }

    /** = GET /api/v1/planificacion/sedes */
    @GetMapping("/sedes")
    public List<SedeRespuestaDto> sedes() { return planificacion.listarSedes(); }

    /** = GET /api/v1/planificacion/cursos?periodoId= */
    @GetMapping("/cursos")
    public List<CursoRespuestaDto> listarCursos(@RequestParam(required = false) Long periodoId) {
        return cursos.listar(periodoId);
    }

    /** = GET /api/v1/planificacion/cursos/{cursoId}: curso, docentes e inscripciones. */
    @GetMapping("/cursos/{cursoId}")
    public CursoDetalleAcademicoRespuestaDto detalleCurso(@PathVariable Long cursoId) {
        return cursos.detalle(cursoId);
    }

    /**
     * Backfill de academic.course-result.published.v1 (I-03): {@code {"items": [...], "nextCursor": ...}},
     * un item por inscripción (cualquier estado) con el mismo formato que el {@code data} del evento,
     * por id de inscripción ascendente. periodId (alias periodoId) y courseId (alias cursoId) filtran;
     * cursor es el nextCursor de la página anterior; limit 1..500 (100 por defecto).
     */
    @GetMapping("/resultados-cursada")
    public PaginaResultadosCursadaDto resultadosCursada(@RequestParam(required = false) Long periodId,
                                                        @RequestParam(required = false) Long periodoId,
                                                        @RequestParam(required = false) Long courseId,
                                                        @RequestParam(required = false) Long cursoId,
                                                        @RequestParam(required = false) String cursor,
                                                        @RequestParam(required = false) Integer limit) {
        return consultas.resultadosCursada(
                ConsultasInternasServicio.parametroConAlias("periodId", periodId, "periodoId", periodoId),
                ConsultasInternasServicio.parametroConAlias("courseId", courseId, "cursoId", cursoId),
                cursor, limit);
    }
}
