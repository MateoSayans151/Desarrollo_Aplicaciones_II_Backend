package ar.edu.universidad.gestionacademica.Repositorios;

import ar.edu.universidad.gestionacademica.Entidades.Curso;
import ar.edu.universidad.gestionacademica.Entidades.EstadoCurso;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;

public interface CursoRepositorio extends JpaRepository<Curso, Long> {
    /**
     * W-51: lee el curso con SELECT ... FOR UPDATE para serializar las inscripciones concurrentes al mismo
     * curso (el control de cupo cuenta y después inserta). Sin fetch joins a propósito: Postgres no admite
     * FOR UPDATE sobre el lado nullable de un outer join. Requiere una transacción activa.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Curso c where c.id = :id")
    Optional<Curso> findByIdParaInscribir(@Param("id") Long id);

    @Override
    @EntityGraph(attributePaths = {"asignatura", "periodo", "sede", "aula"})
    List<Curso> findAll();
    @EntityGraph(attributePaths = {"asignatura", "periodo", "sede", "aula"})
    List<Curso> findByPeriodoIdOrderByCodigo(Long periodoId);
    boolean existsByPeriodoIdAndCodigo(Long periodoId, String codigo);
    boolean existsByAsignaturaPlanId(Long planId);
    boolean existsByAsignaturaPlanCarreraIdAndEstadoIn(Long carreraId, Collection<EstadoCurso> estados);
    boolean existsByAulaIdAndDiaSemanaAndPeriodoIdAndEstadoNotAndHoraInicioLessThanAndHoraFinGreaterThan(
            Long aulaId, DayOfWeek diaSemana, Long periodoId, EstadoCurso estadoExcluido,
            LocalTime horaFin, LocalTime horaInicio);
    boolean existsByAulaIdAndDiaSemanaAndPeriodoIdAndEstadoNotAndHoraInicioLessThanAndHoraFinGreaterThanAndIdNot(
            Long aulaId, DayOfWeek diaSemana, Long periodoId, EstadoCurso estadoExcluido,
            LocalTime horaFin, LocalTime horaInicio, Long id);

    @Query("""
            select count(c) from Curso c
            where c.aula.id = :aulaId
              and c.diaSemana = :diaSemana
              and c.fechaInicio <= :fecha
              and c.fechaFin >= :fecha
              and c.horaInicio < :horaFin
              and c.horaFin > :horaInicio
              and c.estado <> :estadoExcluido
            """)
    long countOcupacionesEnFecha(@Param("aulaId") Long aulaId,
                                 @Param("diaSemana") DayOfWeek diaSemana,
                                 @Param("fecha") LocalDate fecha,
                                 @Param("horaInicio") LocalTime horaInicio,
                                 @Param("horaFin") LocalTime horaFin,
                                 @Param("estadoExcluido") EstadoCurso estadoExcluido);

    @EntityGraph(attributePaths = {"asignatura", "aula"})
    @Query("""
            select c from Curso c
            where c.aula.id = :aulaId
              and c.fechaInicio <= :hasta
              and c.fechaFin >= :desde
              and c.estado <> :estadoExcluido
            order by c.fechaInicio, c.horaInicio
            """)
    List<Curso> findOcupacionesEnRango(@Param("aulaId") Long aulaId,
                                       @Param("desde") LocalDate desde,
                                       @Param("hasta") LocalDate hasta,
                                       @Param("estadoExcluido") EstadoCurso estadoExcluido);
}
