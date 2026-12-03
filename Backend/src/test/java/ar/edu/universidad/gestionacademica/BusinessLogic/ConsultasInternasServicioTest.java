package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Integracion.Core.PublicadorResultadosCursada;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** I-03: backfill de academic.course-result.published.v1 por GET /internal/v1/resultados-cursada. */
class ConsultasInternasServicioTest {
    private final InscripcionCursoRepositorio inscripciones = mock(InscripcionCursoRepositorio.class);
    private final CursoDocenteRepositorio cursoDocentes = mock(CursoDocenteRepositorio.class);
    private final ConsultasInternasServicio servicio = new ConsultasInternasServicio(inscripciones, cursoDocentes);

    private final Curso curso = Curso.builder().id(5L).codigo("DDA-001")
            .asignatura(Asignatura.builder().id(15L).codigo("DDA-001").nombre("Desarrollo de Aplicaciones II")
                    .plan(PlanEstudio.builder().id(4L).carrera(Carrera.builder().id(3L).build()).build()).build())
            .periodo(PeriodoAcademico.builder().id(8L).build())
            .sede(Sede.builder().id(2L).nombre("Sede Centro").build()).build();

    private InscripcionCurso inscripcion(long id, EstadoInscripcionCurso estado) {
        return InscripcionCurso.builder().id(id).curso(curso).alumnoId("alu-" + id)
                .fechaInscripcion(LocalDate.of(2026, 3, 2)).estado(estado).build();
    }

    @Test
    void cadaItemEsElMismoDataDelEventoIncluidasLasBajas() {
        InscripcionCurso aprobada = inscripcion(31L, EstadoInscripcionCurso.APROBADO);
        aprobada.setNotaFinal(new BigDecimal("8.50"));
        aprobada.setFechaResultado(LocalDate.of(2026, 7, 10));
        InscripcionCurso baja = inscripcion(32L, EstadoInscripcionCurso.BAJA);
        InscripcionCurso cursando = inscripcion(33L, EstadoInscripcionCurso.CURSANDO);
        when(inscripciones.findResultadosByCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(eq(8L), eq(0L), any(Pageable.class)))
                .thenReturn(List.of(aprobada, baja, cursando));
        List<CursoDocente> docentes = List.of(
                CursoDocente.builder().id(1L).curso(curso).docenteId("docente-12").rol(RolDocenteCurso.TITULAR).build());
        when(cursoDocentes.findByCursoIdIn(anyCollection())).thenReturn(docentes);

        var pagina = servicio.resultadosCursada(8L, null, null, null);

        assertThat(pagina.nextCursor()).isNull();
        assertThat(pagina.items()).hasSize(3);
        Map<String, Object> primero = pagina.items().get(0);
        assertThat(primero).isEqualTo(PublicadorResultadosCursada.data(aprobada, docentes, null));
        assertThat(primero).containsEntry("enrollmentId", "31").containsEntry("courseId", "5")
                .containsEntry("periodId", "8").containsEntry("termId", "8")
                .containsEntry("careerId", "3").containsEntry("planId", "4")
                .containsEntry("status", "APROBADO").containsEntry("passed", true)
                .containsEntry("resultDate", "2026-07-10")
                .containsEntry("teachers", List.of(Map.of("teacherId", "docente-12", "role", "TITULAR")));
        assertThat((BigDecimal) primero.get("finalGrade")).isEqualByComparingTo("8.5");
        assertThat(primero).doesNotContainKeys("eventId", "occurredAt");
        assertThat(pagina.items().get(1)).containsEntry("status", "BAJA").containsEntry("finalGrade", null)
                .containsEntry("resultDate", null);
        assertThat(pagina.items().get(2)).containsEntry("status", "CURSANDO");
    }

    @Test
    void cargaLosDocentesDeTodosLosCursosDeLaPaginaEnUnaSolaConsulta() {
        Curso otro = Curso.builder().id(6L).codigo("DDA-002").asignatura(curso.getAsignatura())
                .periodo(curso.getPeriodo()).sede(curso.getSede()).build();
        InscripcionCurso enOtro = InscripcionCurso.builder().id(40L).curso(otro).alumnoId("alu-40")
                .estado(EstadoInscripcionCurso.LIBRE).build();
        when(inscripciones.findResultadosByIdGreaterThanOrderByIdAsc(eq(0L), any(Pageable.class)))
                .thenReturn(List.of(inscripcion(31L, EstadoInscripcionCurso.APROBADO), enOtro));
        when(cursoDocentes.findByCursoIdIn(anyCollection())).thenReturn(List.of(
                CursoDocente.builder().curso(otro).docenteId("docente-7").rol(RolDocenteCurso.ADJUNTO).build()));

        var pagina = servicio.resultadosCursada(null, null, null, null);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(cursoDocentes, times(1)).findByCursoIdIn(ids.capture());
        assertThat(ids.getValue()).containsExactly(5L, 6L);
        verify(cursoDocentes, never()).findByCursoIdOrderById(any());
        assertThat(pagina.items().get(0).get("teachers")).isEqualTo(List.of());
        assertThat(pagina.items().get(1).get("teachers"))
                .isEqualTo(List.of(Map.of("teacherId", "docente-7", "role", "ADJUNTO")));
    }

    @Test
    void paginaPorIdAscendenteConLimitYNextCursor() {
        List<InscripcionCurso> tres = LongStream.rangeClosed(1, 3)
                .mapToObj(id -> inscripcion(id, EstadoInscripcionCurso.CURSANDO)).toList();
        when(inscripciones.findResultadosByCursoIdAndIdGreaterThanOrderByIdAsc(eq(5L), eq(0L), any(Pageable.class)))
                .thenReturn(tres);

        var pagina = servicio.resultadosCursada(null, 5L, null, 2);

        ArgumentCaptor<Pageable> pedido = ArgumentCaptor.forClass(Pageable.class);
        verify(inscripciones).findResultadosByCursoIdAndIdGreaterThanOrderByIdAsc(eq(5L), eq(0L), pedido.capture());
        assertThat(pedido.getValue().getPageNumber()).isZero();
        assertThat(pedido.getValue().getPageSize()).isEqualTo(3); // limit + 1 para saber si hay más
        assertThat(pagina.items()).extracting(item -> item.get("enrollmentId")).containsExactly("1", "2");
        assertThat(pagina.nextCursor()).isNotBlank();
        assertThat(ConsultasInternasServicio.decodificarCursor(pagina.nextCursor())).isEqualTo(2L);
    }

    @Test
    void elCursorRetomaDespuesDelUltimoIdYLaUltimaPaginaNoTraeNextCursor() {
        String cursor = ConsultasInternasServicio.codificarCursor(2L);
        when(inscripciones.findResultadosByCursoIdAndCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(
                eq(5L), eq(8L), eq(2L), any(Pageable.class)))
                .thenReturn(List.of(inscripcion(3L, EstadoInscripcionCurso.APROBADO)));

        var pagina = servicio.resultadosCursada(8L, 5L, cursor, 2);

        assertThat(pagina.items()).extracting(item -> item.get("enrollmentId")).containsExactly("3");
        assertThat(pagina.nextCursor()).isNull();
    }

    @Test
    void unaPaginaJustaDelTamanioDelLimitEsLaUltima() {
        when(inscripciones.findResultadosByIdGreaterThanOrderByIdAsc(eq(0L), any(Pageable.class)))
                .thenReturn(List.of(inscripcion(1L, EstadoInscripcionCurso.LIBRE), inscripcion(2L, EstadoInscripcionCurso.BAJA)));

        var pagina = servicio.resultadosCursada(null, null, null, 2);

        assertThat(pagina.items()).hasSize(2);
        assertThat(pagina.nextCursor()).isNull();
    }

    @Test
    void sinResultadosDevuelveUnaPaginaVaciaSinConsultarDocentes() {
        var pagina = servicio.resultadosCursada(99L, null, null, null);

        assertThat(pagina.items()).isEmpty();
        assertThat(pagina.nextCursor()).isNull();
        verifyNoInteractions(cursoDocentes);
    }

    @Test
    void elLimitPorDefectoEsCienYElMaximoQuinientos() {
        servicio.resultadosCursada(null, null, null, null);
        servicio.resultadosCursada(null, null, null, 500);
        servicio.resultadosCursada(null, null, null, 1);

        ArgumentCaptor<Pageable> pedidos = ArgumentCaptor.forClass(Pageable.class);
        verify(inscripciones, times(3)).findResultadosByIdGreaterThanOrderByIdAsc(anyLong(), pedidos.capture());
        assertThat(pedidos.getAllValues()).extracting(Pageable::getPageSize).containsExactly(101, 501, 2);
    }

    @Test
    void unLimitFueraDeRangoEsUnaSolicitudInvalida() {
        for (Integer limite : List.of(0, -1, 501, 10_000)) {
            assertThatThrownBy(() -> servicio.resultadosCursada(null, null, null, limite))
                    .isInstanceOf(ReglaNegocioException.class)
                    .hasMessageContaining("limit");
        }
        verifyNoInteractions(inscripciones);
    }

    @Test
    void unCursorInvalidoEsUnaSolicitudInvalida() {
        String otroPrefijo = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("course:3".getBytes(StandardCharsets.UTF_8));
        String negativo = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("enrollment:-4".getBytes(StandardCharsets.UTF_8));
        String noNumerico = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("enrollment:abc".getBytes(StandardCharsets.UTF_8));
        for (String cursor : List.of("no es base64!", "12", otroPrefijo, negativo, noNumerico)) {
            assertThatThrownBy(() -> servicio.resultadosCursada(null, null, cursor, null))
                    .isInstanceOf(ReglaNegocioException.class)
                    .hasMessageContaining("cursor");
        }
        verifyNoInteractions(inscripciones);
    }

    @Test
    void eligeLaConsultaSegunLosFiltros() {
        servicio.resultadosCursada(null, null, null, null);
        servicio.resultadosCursada(null, 5L, null, null);
        servicio.resultadosCursada(8L, null, null, null);
        servicio.resultadosCursada(8L, 5L, null, null);

        verify(inscripciones).findResultadosByIdGreaterThanOrderByIdAsc(eq(0L), any(Pageable.class));
        verify(inscripciones).findResultadosByCursoIdAndIdGreaterThanOrderByIdAsc(eq(5L), eq(0L), any(Pageable.class));
        verify(inscripciones).findResultadosByCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(eq(8L), eq(0L), any(Pageable.class));
        verify(inscripciones).findResultadosByCursoIdAndCursoPeriodoIdAndIdGreaterThanOrderByIdAsc(
                eq(5L), eq(8L), eq(0L), any(Pageable.class));
        verifyNoMoreInteractions(inscripciones);
    }

    @Test
    void losAliasDeParametrosValenIgualQueElNombrePrincipal() {
        assertThat(ConsultasInternasServicio.parametroConAlias("periodId", 8L, "periodoId", null)).isEqualTo(8L);
        assertThat(ConsultasInternasServicio.parametroConAlias("periodId", null, "periodoId", 8L)).isEqualTo(8L);
        assertThat(ConsultasInternasServicio.parametroConAlias("periodId", 8L, "periodoId", 8L)).isEqualTo(8L);
        assertThat(ConsultasInternasServicio.parametroConAlias("periodId", null, "periodoId", null)).isNull();
        assertThatThrownBy(() -> ConsultasInternasServicio.parametroConAlias("periodId", 8L, "periodoId", 9L))
                .isInstanceOf(ReglaNegocioException.class);
    }
}
