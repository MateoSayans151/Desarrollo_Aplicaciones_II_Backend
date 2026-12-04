package ar.edu.universidad.gestionacademica.Repositorios;

import ar.edu.universidad.gestionacademica.Entidades.Curso;
import ar.edu.universidad.gestionacademica.Entidades.CursoDocente;
import ar.edu.universidad.gestionacademica.Entidades.EstadoCurso;
import ar.edu.universidad.gestionacademica.Entidades.RolDocenteCurso;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CursoDocenteRepositorio extends JpaRepository<CursoDocente, Long> {
    List<CursoDocente> findByCursoIdOrderById(Long cursoId);

    // Docentes de varios cursos de una vez (backfill de resultados de cursada, I-03): sin N+1.
    @Query("select cd from CursoDocente cd where cd.curso.id in :cursoIds order by cd.curso.id, cd.id")
    List<CursoDocente> findByCursoIdIn(@Param("cursoIds") Collection<Long> cursoIds);
    boolean existsByCursoIdAndDocenteId(Long cursoId, String docenteId);
    Optional<CursoDocente> findByCursoIdAndDocenteId(Long cursoId, String docenteId);

    // Un solo TITULAR por curso: ¿hay otra asignación (distinta de idExcluido) con ese rol?
    boolean existsByCursoIdAndRol(Long cursoId, RolDocenteCurso rol);
    boolean existsByCursoIdAndRolAndIdNot(Long cursoId, RolDocenteCurso rol, Long idExcluido);

    /**
     * Cursos (distintos de cursoId) que el docente ya dicta y se superponen con el horario dado: mismo día,
     * horas que se cruzan (horario contiguo no choca), fechas que se cruzan y estado activo (se pasan los
     * excluidos: CANCELADO y FINALIZADO). Un curso sin día, horas o fechas no matchea (comparar con null
     * en SQL no es verdadero). Ordenados por código: el primero es el que se informa.
     */
    @Query("""
            select c from CursoDocente cd join cd.curso c
            where cd.docenteId = :docenteId and c.id <> :cursoId
              and c.estado not in :estadosExcluidos
              and c.diaSemana = :diaSemana
              and c.horaInicio < :horaFin and c.horaFin > :horaInicio
              and c.fechaInicio <= :fechaFin and c.fechaFin >= :fechaInicio
            order by c.codigo
            """)
    List<Curso> findCursosEnConflictoHorario(@Param("docenteId") String docenteId, @Param("cursoId") Long cursoId,
                                             @Param("estadosExcluidos") Collection<EstadoCurso> estadosExcluidos,
                                             @Param("diaSemana") DayOfWeek diaSemana,
                                             @Param("horaInicio") LocalTime horaInicio,
                                             @Param("horaFin") LocalTime horaFin,
                                             @Param("fechaInicio") LocalDate fechaInicio,
                                             @Param("fechaFin") LocalDate fechaFin);

    // "Mis cursos" del docente (I-14): curso, asignatura, período, sede y aula en la misma consulta
    // (sin N+1), del período más reciente al más antiguo y por código de curso.
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.periodo", "curso.sede", "curso.aula"})
    List<CursoDocente> findByDocenteIdOrderByCursoPeriodoAnioDescCursoPeriodoNumeroDescCursoCodigoAsc(String docenteId);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.periodo", "curso.sede", "curso.aula"})
    List<CursoDocente> findByDocenteIdAndCursoPeriodoIdOrderByCursoCodigoAsc(String docenteId, Long periodoId);
}
