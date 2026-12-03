package ar.edu.universidad.gestionacademica.Repositorios;

import ar.edu.universidad.gestionacademica.Entidades.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.Collection;

public interface InscripcionCursoRepositorio extends JpaRepository<InscripcionCurso, Long> {
    List<InscripcionCurso> findByCursoIdOrderByAlumnoId(Long cursoId);
    Optional<InscripcionCurso> findByCursoIdAndAlumnoId(Long cursoId, String alumnoId);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.periodo", "curso.sede", "curso.aula"})
    List<InscripcionCurso> findByAlumnoIdOrderByCursoPeriodoIdDescCursoCodigoAsc(String alumnoId);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.periodo", "curso.sede", "curso.aula"})
    List<InscripcionCurso> findByAlumnoIdAndCursoPeriodoIdOrderByCursoCodigoAsc(String alumnoId, Long periodoId);
    boolean existsByAlumnoIdAndCursoAsignaturaIdAndEstadoIn(String alumnoId, Long asignaturaId,
                                                            Collection<EstadoInscripcionCurso> estados);
    boolean existsByAlumnoIdAndCursoPeriodoIdAndCursoAsignaturaIdAndEstadoNotIn(
            String alumnoId, Long periodoId, Long asignaturaId, Collection<EstadoInscripcionCurso> estados);
    long countByCursoIdAndEstadoNot(Long cursoId, EstadoInscripcionCurso estado);

    // Backfill de /internal/v1/resultados-cursada (I-03): keyset por id de inscripción ascendente
    // (id > desdeId), el tamaño de página lo fija el Pageable. Curso, asignatura, plan, carrera,
    // período y sede en la misma consulta (sin N+1); los docentes se cargan aparte, en lote.
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.asignatura.plan",
            "curso.asignatura.plan.carrera", "curso.periodo", "curso.sede"})
    List<InscripcionCurso> findResultadosByIdGreaterThanOrderByIdAsc(Long desdeId, Pageable pagina);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.asignatura.plan",
            "curso.asignatura.plan.carrera", "curso.periodo", "curso.sede"})
    List<InscripcionCurso> findResultadosByCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(Long periodoId, Long desdeId,
                                                                                      Pageable pagina);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.asignatura.plan",
            "curso.asignatura.plan.carrera", "curso.periodo", "curso.sede"})
    List<InscripcionCurso> findResultadosByCursoIdAndIdGreaterThanOrderByIdAsc(Long cursoId, Long desdeId,
                                                                              Pageable pagina);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.asignatura.plan",
            "curso.asignatura.plan.carrera", "curso.periodo", "curso.sede"})
    List<InscripcionCurso> findResultadosByCursoIdAndCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(
            Long cursoId, Long periodoId, Long desdeId, Pageable pagina);
}
