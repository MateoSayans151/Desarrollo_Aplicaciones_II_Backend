package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Integracion.Analitica.EventoResultadoPublicado;
import ar.edu.universidad.gestionacademica.Integracion.Core.CambioResultadoCursada;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto;
import ar.edu.universidad.gestionacademica.Repositorios.*;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/**
 * I-19 (TEST-INT): cierre de un acta de CURSADA desaprobada que M2 empuja por
 * PUT /api/v1/planificacion/cursos/{cursoId}/inscripciones/{alumnoId} con estado=DESAPROBADO y notaFinal=null.
 */
class CursoServicioResultadoCursadaTest {
    private static ValidatorFactory fabricaValidadores;
    private static Validator validador;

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

    private InscripcionCurso inscripcion;

    @BeforeAll
    static void crearValidador() {
        fabricaValidadores = Validation.buildDefaultValidatorFactory();
        validador = fabricaValidadores.getValidator();
    }

    @AfterAll
    static void cerrarValidador() {
        fabricaValidadores.close();
    }

    @BeforeEach
    void inscripcionCursando() {
        Curso curso = Curso.builder().id(42L).codigo("DDA2-A").estado(EstadoCurso.EN_CURSO)
                .asignatura(Asignatura.builder().id(15L).codigo("DDA2").build())
                .periodo(PeriodoAcademico.builder().id(8L).anio(2026).numero(2).build())
                .sede(Sede.builder().id(2L).nombre("Sede Centro").build()).build();
        inscripcion = InscripcionCurso.builder().id(7L).curso(curso).alumnoId("core-alumno-1")
                .fechaInscripcion(LocalDate.now().minusMonths(3)).estado(EstadoInscripcionCurso.CURSANDO).build();
        when(inscripciones.findByCursoIdAndAlumnoId(42L, "core-alumno-1")).thenReturn(Optional.of(inscripcion));
        when(cursoDocentes.findByCursoIdOrderById(42L)).thenReturn(List.of(
                CursoDocente.builder().docenteId("docente-12").rol(RolDocenteCurso.TITULAR).build()));
    }

    private static CursoDto.ActualizarInscripcionCursoDto dto(EstadoInscripcionCurso estado, String nota,
                                                              LocalDate fecha) {
        return new CursoDto.ActualizarInscripcionCursoDto(estado, nota == null ? null : new BigDecimal(nota), fecha);
    }

    @Test
    void aceptaCursadaDesaprobadaSinNotaNiFechaYPublicaElResultadoConFechaDeHoy() {
        var respuesta = servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.DESAPROBADO, null, null));

        assertThat(respuesta.estado()).isEqualTo(EstadoInscripcionCurso.DESAPROBADO);
        assertThat(respuesta.notaFinal()).isNull();
        assertThat(respuesta.fechaResultado()).isEqualTo(LocalDate.now());
        assertThat(inscripcion.getFechaResultado()).isEqualTo(LocalDate.now());

        assertThat(publicados(EventoResultadoPublicado.class)).hasSize(1);
        var publicado = publicados(EventoResultadoPublicado.class).get(0);
        assertThat(publicado.evento().eventType()).isEqualTo("resultado.publicado");
        assertThat(publicado.evento().payload().alumnoId()).isEqualTo("core-alumno-1");
        assertThat(publicado.evento().payload().estado()).isEqualTo(EstadoInscripcionCurso.DESAPROBADO);
        assertThat(publicado.evento().payload().notaFinal()).isNull();
        assertThat(publicado.evento().payload().aprobado()).isFalse();
        assertThat(publicado.evento().payload().fechaResultado()).isEqualTo(LocalDate.now());
        // I-03: además, el evento de dominio que se convierte en academic.course-result.published.v1.
        assertThat(publicados(CambioResultadoCursada.class)).singleElement().satisfies(cambio -> {
            assertThat(cambio.cursoId()).isEqualTo(42L);
            assertThat(cambio.alumnoId()).isEqualTo("core-alumno-1");
            assertThat(cambio.inscripcionId()).isEqualTo(7L);
            assertThat(cambio.estadoAnterior()).isEqualTo(EstadoInscripcionCurso.CURSANDO);
            assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.DESAPROBADO);
        });
    }

    @Test
    void aceptaCursadaDesaprobadaConNotaYFechaInformadas() {
        var fecha = LocalDate.now().minusDays(2);

        var respuesta = servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.DESAPROBADO, "2.50", fecha));

        assertThat(respuesta.notaFinal()).isEqualByComparingTo("2.50");
        assertThat(respuesta.fechaResultado()).isEqualTo(fecha);
        verify(eventos, times(1)).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void aprobadoSinNotaSigueRechazandoseComoReglaDeNegocio() {
        assertThatThrownBy(() -> servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.APROBADO, null, LocalDate.now())))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessageContaining("APROBADO requiere nota final");

        assertThat(inscripcion.getEstado()).isEqualTo(EstadoInscripcionCurso.CURSANDO);
        verifyNoInteractions(eventos);
    }

    @Test
    void aprobadoConNotaYSinFechaUsaLaFechaDeHoy() {
        var respuesta = servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.APROBADO, "8", null));

        assertThat(respuesta.estado()).isEqualTo(EstadoInscripcionCurso.APROBADO);
        assertThat(respuesta.fechaResultado()).isEqualTo(LocalDate.now());
        verify(eventos, times(1)).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void laMismaPeticionRepetidaNoRepublicaElResultado() {
        var desaprobado = dto(EstadoInscripcionCurso.DESAPROBADO, null, null);

        servicio.actualizarInscripcion(42L, "core-alumno-1", desaprobado);
        servicio.actualizarInscripcion(42L, "core-alumno-1", desaprobado);

        verify(eventos, times(1)).publishEvent(any(EventoResultadoPublicado.class));
        assertThat(inscripcion.getEstado()).isEqualTo(EstadoInscripcionCurso.DESAPROBADO);
    }

    @Test
    void laMismaPeticionConFechaExplicitaRepetidaNoRepublicaElResultado() {
        var aprobado = dto(EstadoInscripcionCurso.APROBADO, "8.0", LocalDate.now().minusDays(1));

        servicio.actualizarInscripcion(42L, "core-alumno-1", aprobado);
        servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.APROBADO, "8.00", LocalDate.now().minusDays(1)));

        verify(eventos, times(1)).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void unReintentoSinFechaConservaLaFechaYaRegistradaYNoRepublica() {
        var fechaOriginal = LocalDate.now().minusDays(3);
        inscripcion.setEstado(EstadoInscripcionCurso.DESAPROBADO);
        inscripcion.setFechaResultado(fechaOriginal);

        var respuesta = servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.DESAPROBADO, null, null));

        assertThat(respuesta.fechaResultado()).isEqualTo(fechaOriginal);
        verifyNoInteractions(eventos);
    }

    @Test
    void unCambioDeResultadoSiRepublica() {
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.DESAPROBADO, null, null));
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.DESAPROBADO, "3", null));

        verify(eventos, times(2)).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void rechazaUnaFechaDeResultadoFutura() {
        assertThatThrownBy(() -> servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.DESAPROBADO, null, LocalDate.now().plusDays(1))))
                .isInstanceOf(ReglaNegocioException.class)
                .hasMessageContaining("no puede ser futura");

        assertThat(inscripcion.getEstado()).isEqualTo(EstadoInscripcionCurso.CURSANDO);
        verifyNoInteractions(eventos);
    }

    @Test
    void regularYLibreSiguenPasandoSinNotaYSinPublicarElEventoLegado() {
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.REGULAR, null, null));
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.LIBRE, null, null));

        assertThat(inscripcion.getEstado()).isEqualTo(EstadoInscripcionCurso.LIBRE);
        assertThat(inscripcion.getFechaResultado()).isNull();
        verify(eventos, never()).publishEvent(any(EventoResultadoPublicado.class));
        // CURSANDO→REGULAR no es un resultado; REGULAR→LIBRE sí (I-03).
        assertThat(publicados(CambioResultadoCursada.class)).singleElement().satisfies(cambio -> {
            assertThat(cambio.estadoAnterior()).isEqualTo(EstadoInscripcionCurso.REGULAR);
            assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.LIBRE);
        });
    }

    // ---- I-03: academic.course-result.published.v1 en cada cambio de resultado ----

    @Test
    void cursandoALibrePublicaElCambioDeResultado() {
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.LIBRE, null, null));

        assertThat(publicados(CambioResultadoCursada.class)).singleElement()
                .satisfies(cambio -> assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.LIBRE));
        verify(eventos, never()).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void darDeBajaPublicaElCambioDeResultado() {
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.BAJA, null, null));

        assertThat(publicados(CambioResultadoCursada.class)).singleElement().satisfies(cambio -> {
            assertThat(cambio.estadoAnterior()).isEqualTo(EstadoInscripcionCurso.CURSANDO);
            assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.BAJA);
        });
        verify(eventos, never()).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void cambiarLaNotaDeUnAprobadoPublicaAmbosEventos() {
        inscripcion.setEstado(EstadoInscripcionCurso.APROBADO);
        inscripcion.setNotaFinal(new BigDecimal("8"));
        inscripcion.setFechaResultado(LocalDate.now().minusDays(1));

        servicio.actualizarInscripcion(42L, "core-alumno-1",
                dto(EstadoInscripcionCurso.APROBADO, "9", LocalDate.now().minusDays(1)));

        assertThat(publicados(CambioResultadoCursada.class)).singleElement().satisfies(cambio -> {
            assertThat(cambio.estadoAnterior()).isEqualTo(EstadoInscripcionCurso.APROBADO);
            assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.APROBADO);
        });
        assertThat(publicados(EventoResultadoPublicado.class)).hasSize(1);
    }

    @Test
    void unaRectificacionDeAprobadoARegularPublicaElCambioPeroNoElEventoLegado() {
        inscripcion.setEstado(EstadoInscripcionCurso.APROBADO);
        inscripcion.setNotaFinal(new BigDecimal("8"));
        inscripcion.setFechaResultado(LocalDate.now().minusDays(1));

        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.REGULAR, null, null));

        assertThat(inscripcion.getNotaFinal()).isNull();
        assertThat(inscripcion.getFechaResultado()).isNull();
        assertThat(publicados(CambioResultadoCursada.class)).singleElement().satisfies(cambio -> {
            assertThat(cambio.estadoAnterior()).isEqualTo(EstadoInscripcionCurso.APROBADO);
            assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.REGULAR);
        });
        verify(eventos, never()).publishEvent(any(EventoResultadoPublicado.class));
    }

    @Test
    void inscriptoACursandoNoPublicaNada() {
        inscripcion.setEstado(EstadoInscripcionCurso.INSCRIPTO);

        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.CURSANDO, null, null));

        verifyNoInteractions(eventos);
    }

    @Test
    void repetirElMismoCambioNoRepublicaElCambioDeResultado() {
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.LIBRE, null, null));
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.LIBRE, null, null));
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.BAJA, null, null));
        servicio.actualizarInscripcion(42L, "core-alumno-1", dto(EstadoInscripcionCurso.BAJA, null, null));

        assertThat(publicados(CambioResultadoCursada.class)).extracting(CambioResultadoCursada::estadoNuevo)
                .containsExactly(EstadoInscripcionCurso.LIBRE, EstadoInscripcionCurso.BAJA);
    }

    @Test
    void cargarNotaPublicaElCambioDeResultadoUnaSolaVez() {
        var nota = new CursoDto.CargarNotaFinalDto(new BigDecimal("7"), EstadoInscripcionCurso.APROBADO,
                LocalDate.now().minusDays(1));

        servicio.cargarNota(42L, "core-alumno-1", nota);
        servicio.cargarNota(42L, "core-alumno-1", nota);

        assertThat(publicados(CambioResultadoCursada.class)).singleElement().satisfies(cambio -> {
            assertThat(cambio.estadoAnterior()).isEqualTo(EstadoInscripcionCurso.CURSANDO);
            assertThat(cambio.estadoNuevo()).isEqualTo(EstadoInscripcionCurso.APROBADO);
        });
        assertThat(publicados(EventoResultadoPublicado.class)).hasSize(1);
    }

    /** Los ApplicationEvent publicados del tipo pedido, en orden. */
    private <T> List<T> publicados(Class<T> tipo) {
        return mockingDetails(eventos).getInvocations().stream()
                .filter(invocacion -> invocacion.getMethod().getName().equals("publishEvent"))
                .map(invocacion -> (Object) invocacion.getArgument(0))
                .filter(tipo::isInstance)
                .map(tipo::cast)
                .toList();
    }

    @Test
    void elDtoAceptaNotaNulaPeroSigueExigiendoElRangoDeCeroADiez() {
        assertThat(validador.validate(dto(EstadoInscripcionCurso.DESAPROBADO, null, null))).isEmpty();
        assertThat(validador.validate(dto(EstadoInscripcionCurso.DESAPROBADO, "10", null))).isEmpty();
        assertThat(validador.validate(dto(EstadoInscripcionCurso.DESAPROBADO, "10.5", null)))
                .anyMatch(violacion -> violacion.getPropertyPath().toString().equals("notaFinal"));
        assertThat(validador.validate(dto(EstadoInscripcionCurso.DESAPROBADO, "-1", null)))
                .anyMatch(violacion -> violacion.getPropertyPath().toString().equals("notaFinal"));
    }
}
