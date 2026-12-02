package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ConsultasInternasServicioTest {
    private final InscripcionCursoRepositorio inscripciones = mock(InscripcionCursoRepositorio.class);
    private final ConsultasInternasServicio servicio = new ConsultasInternasServicio(inscripciones);

    @Test
    void devuelveUnaFilaPlanaPorInscripcionIncluidasLasBajas() {
        Curso curso = Curso.builder().id(5L).codigo("DDA-001")
                .asignatura(Asignatura.builder().id(15L).codigo("DDA-001").nombre("Desarrollo de Aplicaciones II").build())
                .periodo(PeriodoAcademico.builder().id(8L).build())
                .sede(Sede.builder().id(2L).build()).build();
        InscripcionCurso aprobada = InscripcionCurso.builder().id(31L).curso(curso).alumnoId("alu-1")
                .fechaInscripcion(LocalDate.of(2026, 3, 2)).estado(EstadoInscripcionCurso.APROBADO)
                .notaFinal(new BigDecimal("8.50")).fechaResultado(LocalDate.of(2026, 7, 10)).build();
        InscripcionCurso baja = InscripcionCurso.builder().id(32L).curso(curso).alumnoId("alu-2")
                .fechaInscripcion(LocalDate.of(2026, 3, 3)).estado(EstadoInscripcionCurso.BAJA).build();
        when(inscripciones.findResultadosByCursoPeriodoIdOrderByCursoCodigoAscAlumnoIdAsc(8L))
                .thenReturn(List.of(aprobada, baja));

        var resultados = servicio.resultadosCursada(8L, null);

        assertThat(resultados).hasSize(2);
        var primero = resultados.get(0);
        assertThat(primero.inscripcionId()).isEqualTo(31L);
        assertThat(primero.cursoId()).isEqualTo(5L);
        assertThat(primero.cursoCodigo()).isEqualTo("DDA-001");
        assertThat(primero.asignaturaId()).isEqualTo(15L);
        assertThat(primero.asignaturaNombre()).isEqualTo("Desarrollo de Aplicaciones II");
        assertThat(primero.periodoId()).isEqualTo(8L);
        assertThat(primero.sedeId()).isEqualTo(2L);
        assertThat(primero.alumnoId()).isEqualTo("alu-1");
        assertThat(primero.estado()).isEqualTo(EstadoInscripcionCurso.APROBADO);
        assertThat(primero.notaFinal()).isEqualByComparingTo("8.5");
        assertThat(primero.fechaResultado()).isEqualTo(LocalDate.of(2026, 7, 10));
        assertThat(resultados.get(1).estado()).isEqualTo(EstadoInscripcionCurso.BAJA);
        assertThat(resultados.get(1).notaFinal()).isNull();
    }

    @Test
    void eligeLaConsultaSegunLosFiltros() {
        servicio.resultadosCursada(null, null);
        servicio.resultadosCursada(null, 5L);
        servicio.resultadosCursada(8L, 5L);

        verify(inscripciones).findResultadosByOrderByCursoPeriodoIdDescCursoCodigoAscAlumnoIdAsc();
        verify(inscripciones).findResultadosByCursoIdOrderByAlumnoIdAsc(5L);
        verify(inscripciones).findResultadosByCursoIdAndCursoPeriodoIdOrderByAlumnoIdAsc(5L, 8L);
        verifyNoMoreInteractions(inscripciones);
    }
}
