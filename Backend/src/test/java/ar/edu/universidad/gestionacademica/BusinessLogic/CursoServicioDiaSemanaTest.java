package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto;
import ar.edu.universidad.gestionacademica.Repositorios.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * I-21 (TEST-INT): los cursos se dictan de lunes a sábado. Un curso en domingo hacía que el
 * Portal de Alumnos (M1) invalidara toda la oferta del período, así que M9 lo rechaza al crear
 * y al cambiar el horario.
 */
class CursoServicioDiaSemanaTest {
    private final CursoRepositorio cursos = mock(CursoRepositorio.class);
    private final AsignaturaRepositorio asignaturas = mock(AsignaturaRepositorio.class);
    private final PeriodoAcademicoRepositorio periodos = mock(PeriodoAcademicoRepositorio.class);
    private final SedeRepositorio sedes = mock(SedeRepositorio.class);
    private final AulaRepositorio aulas = mock(AulaRepositorio.class);
    private final AsignacionAulaRepositorio asignaciones = mock(AsignacionAulaRepositorio.class);
    private final CursoDocenteRepositorio cursoDocentes = mock(CursoDocenteRepositorio.class);
    private final InscripcionCursoRepositorio inscripciones = mock(InscripcionCursoRepositorio.class);
    private final CorrelatividadRepositorio correlatividades = mock(CorrelatividadRepositorio.class);
    private final RegularidadCursoRepositorio regularidades = mock(RegularidadCursoRepositorio.class);
    private final ApplicationEventPublisher eventos = mock(ApplicationEventPublisher.class);

    private final CursoServicio servicio = new CursoServicio(cursos, asignaturas, periodos, sedes, aulas,
            asignaciones, cursoDocentes, inscripciones, correlatividades, regularidades, eventos);

    // Fechas relativas a hoy: el período nunca está finalizado y un rango de 90 días contiene
    // todos los días de la semana, así que sólo la regla del domingo puede rechazar el curso.
    private final LocalDate inicio = LocalDate.now().plusDays(1);
    private final LocalDate fin = inicio.plusDays(90);

    private CursoDto.CrearCursoDto crearCursoDto(DayOfWeek dia) {
        return new CursoDto.CrearCursoDto("DDA-001", 15L, 8L, 2L, ModalidadCurso.PRESENCIAL,
                45, inicio, fin, TurnoCurso.TARDE, LocalTime.of(14, 0), LocalTime.of(18, 0), dia, 3L,
                new BigDecimal("75"), new BigDecimal("6"));
    }

    private void mockearAltaDeCurso() {
        when(periodos.findById(8L)).thenReturn(Optional.of(PeriodoAcademico.builder().id(8L)
                .fechaInicio(inicio).fechaFin(inicio.plusDays(120)).build()));
        when(asignaturas.findById(15L)).thenReturn(Optional.of(Asignatura.builder().id(15L)
                .plan(PlanEstudio.builder().estado(EstadoPlanEstudio.ACTIVO)
                        .carrera(Carrera.builder().build()).build()).build()));
        when(sedes.findById(2L)).thenReturn(Optional.of(Sede.builder().id(2L).build()));
        when(aulas.findById(3L)).thenReturn(Optional.of(aulaDeLaSede()));
        when(cursos.save(any(Curso.class))).thenAnswer(invocation -> {
            Curso curso = invocation.getArgument(0);
            curso.setId(42L);
            return curso;
        });
    }

    private Aula aulaDeLaSede() {
        return Aula.builder().id(3L).sede(Sede.builder().id(2L).build())
                .tipo(TipoUbicacion.AULA).capacidadMaxima(50).build();
    }

    private Curso cursoPlanificadoLosLunes() {
        return Curso.builder().id(42L).codigo("DDA-001").estado(EstadoCurso.PLANIFICADO)
                .cupoMaximo(45).fechaInicio(inicio).fechaFin(fin)
                .turno(TurnoCurso.TARDE).horaInicio(LocalTime.of(14, 0)).horaFin(LocalTime.of(18, 0))
                .diaSemana(DayOfWeek.MONDAY).aula(aulaDeLaSede())
                .sede(Sede.builder().id(2L).build())
                .asignatura(Asignatura.builder().id(15L).build())
                .periodo(PeriodoAcademico.builder().id(8L).build()).build();
    }

    @Test
    void rechazaCrearUnCursoEnDomingo() {
        mockearAltaDeCurso();

        assertThatThrownBy(() -> servicio.crear(crearCursoDto(DayOfWeek.SUNDAY)))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessageContaining("lunes a sábado");
        verify(cursos, never()).save(any());
        verify(regularidades, never()).save(any());
    }

    @Test
    void permiteCrearUnCursoEnSabado() {
        mockearAltaDeCurso();

        var creado = servicio.crear(crearCursoDto(DayOfWeek.SATURDAY));

        assertThat(creado.diaSemana()).isEqualTo(DayOfWeek.SATURDAY);
        verify(cursos).save(any(Curso.class));
    }

    @Test
    void rechazaCambiarElHorarioADomingo() {
        Curso curso = cursoPlanificadoLosLunes();
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(aulas.findById(3L)).thenReturn(Optional.of(aulaDeLaSede()));

        assertThatThrownBy(() -> servicio.actualizarHorario(42L, new CursoDto.ActualizarHorarioCursoDto(
                3L, DayOfWeek.SUNDAY, LocalTime.of(14, 0), LocalTime.of(18, 0))))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessageContaining("lunes a sábado");
        assertThat(curso.getDiaSemana()).isEqualTo(DayOfWeek.MONDAY);
    }

    @Test
    void permiteCambiarElHorarioASabado() {
        Curso curso = cursoPlanificadoLosLunes();
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(aulas.findById(3L)).thenReturn(Optional.of(aulaDeLaSede()));

        var actualizado = servicio.actualizarHorario(42L, new CursoDto.ActualizarHorarioCursoDto(
                3L, DayOfWeek.SATURDAY, LocalTime.of(14, 0), LocalTime.of(18, 0)));

        assertThat(actualizado.diaSemana()).isEqualTo(DayOfWeek.SATURDAY);
        assertThat(curso.getDiaSemana()).isEqualTo(DayOfWeek.SATURDAY);
    }
}
