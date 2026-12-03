package ar.edu.universidad.gestionacademica.Repositorios;

import ar.edu.universidad.gestionacademica.Entidades.CursoDocente;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface CursoDocenteRepositorio extends JpaRepository<CursoDocente, Long> {
    List<CursoDocente> findByCursoIdOrderById(Long cursoId);

    // Docentes de varios cursos de una vez (backfill de resultados de cursada, I-03): sin N+1.
    @Query("select cd from CursoDocente cd where cd.curso.id in :cursoIds order by cd.curso.id, cd.id")
    List<CursoDocente> findByCursoIdIn(@Param("cursoIds") Collection<Long> cursoIds);
    boolean existsByCursoIdAndDocenteId(Long cursoId, String docenteId);

    // "Mis cursos" del docente (I-14): curso, asignatura, período, sede y aula en la misma consulta
    // (sin N+1), del período más reciente al más antiguo y por código de curso.
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.periodo", "curso.sede", "curso.aula"})
    List<CursoDocente> findByDocenteIdOrderByCursoPeriodoAnioDescCursoPeriodoNumeroDescCursoCodigoAsc(String docenteId);
    @EntityGraph(attributePaths = {"curso", "curso.asignatura", "curso.periodo", "curso.sede", "curso.aula"})
    List<CursoDocente> findByDocenteIdAndCursoPeriodoIdOrderByCursoCodigoAsc(String docenteId, Long periodoId);
}
