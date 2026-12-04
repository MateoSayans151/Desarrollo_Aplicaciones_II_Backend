package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Excepciones.RecursoNoEncontradoException;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto;
import ar.edu.universidad.gestionacademica.Repositorios.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Docentes de un curso: un solo TITULAR, sin superposición horaria del docente entre cursos activos,
 * cambio de rol y baja del docente (PUT/DELETE /cursos/{cursoId}/docentes/{docenteId}).
 */
class CursoServicioDocentesTest {
    private static final String DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d0d0";
    private static final String OTRO_DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d1d1";
    private static final Set<EstadoCurso> SIN_DICTADO = Set.of(EstadoCurso.CANCELADO, EstadoCurso.FINALIZADO);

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

    private final LocalDate inicio = LocalDate.now().plusDays(1);
    private final LocalDate fin = inicio.plusDays(90);

    private Aula aula() {
        return Aula.builder().id(3L).sede(Sede.builder().id(2L).build())
                .tipo(TipoUbicacion.AULA).capacidadMaxima(50).build();
    }

    private Curso curso(Long id, String codigo, EstadoCurso estado, DayOfWeek dia, int desde, int hasta) {
        return Curso.builder().id(id).codigo(codigo).estado(estado).cupoMaximo(45)
                .fechaInicio(inicio).fechaFin(fin).turno(TurnoCurso.MAÑANA)
                .diaSemana(dia).horaInicio(LocalTime.of(desde, 0)).horaFin(LocalTime.of(hasta, 0))
                .aula(aula()).sede(Sede.builder().id(2L).build())
                .asignatura(Asignatura.builder().id(15L).build())
                .periodo(PeriodoAcademico.builder().id(8L).build()).build();
    }

    private Curso cursoDelLunes() {
        return curso(42L, "DDA-001", EstadoCurso.PLANIFICADO, DayOfWeek.MONDAY, 8, 10);
    }

    private void mockearGuardado() {
        when(cursoDocentes.save(any(CursoDocente.class))).thenAnswer(invocation -> {
            CursoDocente asignacion = invocation.getArgument(0);
            asignacion.setId(70L);
            return asignacion;
        });
    }

    private CursoDocente asignacion(Curso curso, String docenteId, RolDocenteCurso rol) {
        return CursoDocente.builder().id(5L).curso(curso).docenteId(docenteId).rol(rol).build();
    }

    // ---- Un solo TITULAR por curso ----

    @Test
    void noAsignaUnSegundoTitular() {
        when(cursos.findById(42L)).thenReturn(Optional.of(cursoDelLunes()));
        when(cursoDocentes.existsByCursoIdAndRol(42L, RolDocenteCurso.TITULAR)).thenReturn(true);

        assertThatThrownBy(() -> servicio.asignarDocente(42L,
                new CursoDto.CrearCursoDocenteDto(DOCENTE, RolDocenteCurso.TITULAR)))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessage("El curso ya tiene un docente titular");
        verify(cursoDocentes, never()).save(any());
    }

    @Test
    void asignaUnAdjuntoAunqueElCursoTengaTitular() {
        when(cursos.findById(42L)).thenReturn(Optional.of(cursoDelLunes()));
        when(cursoDocentes.existsByCursoIdAndRol(42L, RolDocenteCurso.TITULAR)).thenReturn(true);
        mockearGuardado();

        var respuesta = servicio.asignarDocente(42L, new CursoDto.CrearCursoDocenteDto(DOCENTE, RolDocenteCurso.ADJUNTO));

        assertThat(respuesta.id()).isEqualTo(70L);
        assertThat(respuesta.docenteId()).isEqualTo(DOCENTE);
        assertThat(respuesta.rol()).isEqualTo(RolDocenteCurso.ADJUNTO);
    }

    @Test
    void noPasaATitularSiOtroDocenteYaLoEs() {
        Curso curso = cursoDelLunes();
        CursoDocente adjunto = asignacion(curso, DOCENTE, RolDocenteCurso.ADJUNTO);
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(cursoDocentes.findByCursoIdAndDocenteId(42L, DOCENTE)).thenReturn(Optional.of(adjunto));
        when(cursoDocentes.existsByCursoIdAndRolAndIdNot(42L, RolDocenteCurso.TITULAR, 5L)).thenReturn(true);

        assertThatThrownBy(() -> servicio.actualizarRolDocente(42L, DOCENTE,
                new CursoDto.ActualizarRolDocenteDto(RolDocenteCurso.TITULAR)))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessage("El curso ya tiene un docente titular");
        assertThat(adjunto.getRol()).isEqualTo(RolDocenteCurso.ADJUNTO);
    }

    @Test
    void cambiaElRolYPasaATitularSiNoHayOtro() {
        Curso curso = cursoDelLunes();
        CursoDocente adjunto = asignacion(curso, DOCENTE, RolDocenteCurso.ADJUNTO);
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(cursoDocentes.findByCursoIdAndDocenteId(42L, DOCENTE)).thenReturn(Optional.of(adjunto));

        var respuesta = servicio.actualizarRolDocente(42L, " " + DOCENTE + " ",
                new CursoDto.ActualizarRolDocenteDto(RolDocenteCurso.TITULAR));

        assertThat(respuesta.id()).isEqualTo(5L);
        assertThat(respuesta.docenteId()).isEqualTo(DOCENTE);
        assertThat(respuesta.rol()).isEqualTo(RolDocenteCurso.TITULAR);
        assertThat(adjunto.getRol()).isEqualTo(RolDocenteCurso.TITULAR);
        // El cambio de rol no revisa superposición horaria.
        verify(cursoDocentes, never()).findCursosEnConflictoHorario(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void elMismoRolRespondeSinCambios() {
        Curso curso = cursoDelLunes();
        CursoDocente titular = asignacion(curso, DOCENTE, RolDocenteCurso.TITULAR);
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(cursoDocentes.findByCursoIdAndDocenteId(42L, DOCENTE)).thenReturn(Optional.of(titular));

        var respuesta = servicio.actualizarRolDocente(42L, DOCENTE,
                new CursoDto.ActualizarRolDocenteDto(RolDocenteCurso.TITULAR));

        assertThat(respuesta.rol()).isEqualTo(RolDocenteCurso.TITULAR);
        verify(cursoDocentes, never()).existsByCursoIdAndRolAndIdNot(any(), any(), any());
    }

    @Test
    void sePuedeQuitarAlUnicoTitular() {
        Curso curso = cursoDelLunes();
        CursoDocente titular = asignacion(curso, DOCENTE, RolDocenteCurso.TITULAR);
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(cursoDocentes.findByCursoIdAndDocenteId(42L, DOCENTE)).thenReturn(Optional.of(titular));

        servicio.quitarDocente(42L, DOCENTE);

        verify(cursoDocentes).delete(titular);
        verifyNoInteractions(eventos);
    }

    // ---- 404 / 400 de PUT y DELETE ----

    @Test
    void quitarOCambiarElRolDeUnDocenteNoAsignadoEsNoEncontrado() {
        when(cursos.findById(42L)).thenReturn(Optional.of(cursoDelLunes()));
        when(cursoDocentes.findByCursoIdAndDocenteId(42L, OTRO_DOCENTE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servicio.quitarDocente(42L, OTRO_DOCENTE))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .hasMessage("El docente no está asignado al curso");
        assertThatThrownBy(() -> servicio.actualizarRolDocente(42L, OTRO_DOCENTE,
                new CursoDto.ActualizarRolDocenteDto(RolDocenteCurso.AUXILIAR)))
                .isInstanceOf(RecursoNoEncontradoException.class)
                .hasMessage("El docente no está asignado al curso");
        verify(cursoDocentes, never()).delete(any());
    }

    @Test
    void quitarOCambiarElRolEnUnCursoInexistenteEsNoEncontrado() {
        when(cursos.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servicio.quitarDocente(99L, DOCENTE))
                .isInstanceOf(RecursoNoEncontradoException.class).hasMessage("Curso no encontrado");
        assertThatThrownBy(() -> servicio.actualizarRolDocente(99L, DOCENTE,
                new CursoDto.ActualizarRolDocenteDto(RolDocenteCurso.AUXILIAR)))
                .isInstanceOf(RecursoNoEncontradoException.class).hasMessage("Curso no encontrado");
    }

    @Test
    void enUnCursoCanceladoOFinalizadoNoSeQuitaNiSeCambiaElRol() {
        for (EstadoCurso estado : List.of(EstadoCurso.CANCELADO, EstadoCurso.FINALIZADO)) {
            Curso curso = curso(42L, "DDA-001", estado, DayOfWeek.MONDAY, 8, 10);
            CursoDocente titular = asignacion(curso, DOCENTE, RolDocenteCurso.TITULAR);
            when(cursos.findById(42L)).thenReturn(Optional.of(curso));
            when(cursoDocentes.findByCursoIdAndDocenteId(42L, DOCENTE)).thenReturn(Optional.of(titular));

            assertThatThrownBy(() -> servicio.quitarDocente(42L, DOCENTE))
                    .isInstanceOf(ReglaNegocioException.class)
                    .hasMessage("Un curso finalizado o cancelado no se puede modificar");
            assertThatThrownBy(() -> servicio.actualizarRolDocente(42L, DOCENTE,
                    new CursoDto.ActualizarRolDocenteDto(RolDocenteCurso.ADJUNTO)))
                    .isInstanceOf(ReglaNegocioException.class)
                    .hasMessage("Un curso finalizado o cancelado no se puede modificar");
            assertThat(titular.getRol()).isEqualTo(RolDocenteCurso.TITULAR);
        }
        verify(cursoDocentes, never()).delete(any());
    }

    // ---- Superposición horaria del docente ----

    @Test
    void noAsignaAUnDocenteQueYaDictaOtroCursoEnEseHorario() {
        Curso curso = cursoDelLunes();
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(cursoDocentes.findCursosEnConflictoHorario(DOCENTE, 42L, SIN_DICTADO, DayOfWeek.MONDAY,
                LocalTime.of(8, 0), LocalTime.of(10, 0), inicio, fin)).thenReturn(List.of(
                curso(50L, "ARQ-001", EstadoCurso.EN_CURSO, DayOfWeek.MONDAY, 9, 11),
                curso(51L, "BDD-001", EstadoCurso.PLANIFICADO, DayOfWeek.MONDAY, 7, 9)));

        assertThatThrownBy(() -> servicio.asignarDocente(42L,
                new CursoDto.CrearCursoDocenteDto(DOCENTE, RolDocenteCurso.ADJUNTO)))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessage("El docente " + DOCENTE + " ya dicta el curso ARQ-001 el Lunes de 09:00 a 11:00");
        verify(cursoDocentes, never()).save(any());
    }

    @Test
    void sinSuperposicionAsigna() {
        // Otro día, horario contiguo (08-10 vs 10-12), fechas que no se cruzan u otro curso CANCELADO:
        // la consulta no devuelve nada y la asignación se guarda con los parámetros del curso propio.
        when(cursos.findById(42L)).thenReturn(Optional.of(cursoDelLunes()));
        mockearGuardado();

        servicio.asignarDocente(42L, new CursoDto.CrearCursoDocenteDto(DOCENTE, RolDocenteCurso.TITULAR));

        verify(cursoDocentes).findCursosEnConflictoHorario(DOCENTE, 42L, SIN_DICTADO, DayOfWeek.MONDAY,
                LocalTime.of(8, 0), LocalTime.of(10, 0), inicio, fin);
        verify(cursoDocentes).save(any(CursoDocente.class));
    }

    @Test
    void unCursoSinHorarioNoBuscaSuperposiciones() {
        Curso sinHorario = cursoDelLunes();
        sinHorario.setDiaSemana(null);
        sinHorario.setHoraInicio(null);
        sinHorario.setHoraFin(null);
        when(cursos.findById(42L)).thenReturn(Optional.of(sinHorario));
        mockearGuardado();

        servicio.asignarDocente(42L, new CursoDto.CrearCursoDocenteDto(DOCENTE, RolDocenteCurso.TITULAR));

        verify(cursoDocentes, never()).findCursosEnConflictoHorario(any(), any(), any(), any(), any(), any(), any(), any());
        verify(cursoDocentes).save(any(CursoDocente.class));
    }

    /**
     * La regla de superposición vive en la consulta JPQL (findCursosEnConflictoHorario); acá se replica
     * en memoria con los mismos predicados para documentar los casos límite que no son conflicto.
     */
    @Test
    void losCasosLimiteNoSonSuperposicion() {
        Curso propio = cursoDelLunes();
        assertThat(seSuperponen(propio, curso(50L, "ARQ-001", EstadoCurso.EN_CURSO, DayOfWeek.MONDAY, 9, 11))).isTrue();
        assertThat(seSuperponen(propio, curso(50L, "ARQ-001", EstadoCurso.EN_CURSO, DayOfWeek.TUESDAY, 8, 10))).isFalse();
        assertThat(seSuperponen(propio, curso(50L, "ARQ-001", EstadoCurso.EN_CURSO, DayOfWeek.MONDAY, 10, 12))).isFalse();
        assertThat(seSuperponen(propio, curso(50L, "ARQ-001", EstadoCurso.CANCELADO, DayOfWeek.MONDAY, 8, 10))).isFalse();
        assertThat(seSuperponen(propio, curso(50L, "ARQ-001", EstadoCurso.FINALIZADO, DayOfWeek.MONDAY, 8, 10))).isFalse();
        Curso otroCuatrimestre = curso(50L, "ARQ-001", EstadoCurso.PLANIFICADO, DayOfWeek.MONDAY, 8, 10);
        otroCuatrimestre.setFechaInicio(fin.plusDays(1));
        otroCuatrimestre.setFechaFin(fin.plusDays(90));
        assertThat(seSuperponen(propio, otroCuatrimestre)).isFalse();
    }

    private static boolean seSuperponen(Curso propio, Curso otro) {
        return !SIN_DICTADO.contains(otro.getEstado())
                && otro.getDiaSemana() == propio.getDiaSemana()
                && propio.getHoraInicio().isBefore(otro.getHoraFin()) && propio.getHoraFin().isAfter(otro.getHoraInicio())
                && !propio.getFechaInicio().isAfter(otro.getFechaFin()) && !propio.getFechaFin().isBefore(otro.getFechaInicio());
    }

    @Test
    void elCambioDeHorarioNoPuedeChocarConOtroCursoDeUnDocenteAsignado() {
        Curso curso = cursoDelLunes();
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(aulas.findById(3L)).thenReturn(Optional.of(aula()));
        when(cursoDocentes.findByCursoIdOrderById(42L)).thenReturn(List.of(
                asignacion(curso, OTRO_DOCENTE, RolDocenteCurso.TITULAR),
                asignacion(curso, DOCENTE, RolDocenteCurso.ADJUNTO)));
        when(cursoDocentes.findCursosEnConflictoHorario(eq(DOCENTE), eq(42L), anyCollection(), eq(DayOfWeek.SATURDAY),
                eq(LocalTime.of(9, 0)), eq(LocalTime.of(11, 0)), eq(inicio), eq(fin))).thenReturn(List.of(
                curso(60L, "SIS-002", EstadoCurso.EN_CURSO, DayOfWeek.SATURDAY, 10, 12)));

        assertThatThrownBy(() -> servicio.actualizarHorario(42L, new CursoDto.ActualizarHorarioCursoDto(
                3L, DayOfWeek.SATURDAY, LocalTime.of(9, 0), LocalTime.of(11, 0))))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessage("El docente " + DOCENTE + " ya dicta el curso SIS-002 el Sábado de 10:00 a 12:00");
        assertThat(curso.getDiaSemana()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(curso.getHoraInicio()).isEqualTo(LocalTime.of(8, 0));
    }

    @Test
    void elCambioDeHorarioSinChoquesSeAplica() {
        Curso curso = cursoDelLunes();
        when(cursos.findById(42L)).thenReturn(Optional.of(curso));
        when(aulas.findById(3L)).thenReturn(Optional.of(aula()));
        when(cursoDocentes.findByCursoIdOrderById(42L)).thenReturn(List.of(
                asignacion(curso, DOCENTE, RolDocenteCurso.TITULAR)));

        var actualizado = servicio.actualizarHorario(42L, new CursoDto.ActualizarHorarioCursoDto(
                3L, DayOfWeek.TUESDAY, LocalTime.of(10, 0), LocalTime.of(12, 0)));

        assertThat(actualizado.diaSemana()).isEqualTo(DayOfWeek.TUESDAY);
        verify(cursoDocentes).findCursosEnConflictoHorario(DOCENTE, 42L, SIN_DICTADO, DayOfWeek.TUESDAY,
                LocalTime.of(10, 0), LocalTime.of(12, 0), inicio, fin);
    }
}
