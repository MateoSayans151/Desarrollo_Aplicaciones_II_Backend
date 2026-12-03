package ar.edu.universidad.gestionacademica.Integracion.Core;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Integracion.Analitica.EventoResultadoPublicado;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Repositorios.EventoPublicadoRepositorio;
import ar.edu.universidad.gestionacademica.Repositorios.InscripcionCursoRepositorio;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** I-03: academic.course-result.published.v1 al outbox de CORE. */
class PublicadorResultadosCursadaTest {
    private static final String URL = "https://core.test/internal/v1/events";
    private static final Clock RELOJ = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneOffset.UTC);
    private static final UUID SEDE_BACKOFFICE = UUID.fromString("5b1f7c2e-3a4d-4e8f-9a0b-1c2d3e4f5a6b");
    private static final String ALUMNO = "8f14e45f-ceea-467a-9575-1d4b2c3a7e90";
    private static final LocalDate DIA_DEL_CAMBIO = LocalDate.of(2026, 12, 2);

    private final EventoPublicadoRepositorio outbox = mock(EventoPublicadoRepositorio.class);
    private final InscripcionCursoRepositorio inscripciones = mock(InscripcionCursoRepositorio.class);
    private final CursoDocenteRepositorio cursoDocentes = mock(CursoDocenteRepositorio.class);
    private final ObjectMapper json = new ObjectMapper();

    private InscripcionCurso inscripcion;

    @BeforeEach
    void inscripcion() {
        Carrera carrera = Carrera.builder().id(3L).build();
        PlanEstudio plan = PlanEstudio.builder().id(4L).carrera(carrera).build();
        Curso curso = Curso.builder().id(42L).codigo("DDA2-A")
                .asignatura(Asignatura.builder().id(15L).codigo("DDA2").nombre("Desarrollo de Aplicaciones II")
                        .plan(plan).build())
                .periodo(PeriodoAcademico.builder().id(8L).anio(2026).numero(2).build())
                .sede(Sede.builder().id(2L).nombre("Sede Centro").backofficeSiteId(SEDE_BACKOFFICE).build())
                .build();
        inscripcion = InscripcionCurso.builder().id(7L).curso(curso).alumnoId(ALUMNO)
                .fechaInscripcion(LocalDate.of(2026, 7, 15)).estado(EstadoInscripcionCurso.APROBADO)
                .notaFinal(new BigDecimal("8.50")).fechaResultado(LocalDate.of(2026, 11, 30)).build();
        when(inscripciones.findByCursoIdAndAlumnoId(42L, ALUMNO)).thenReturn(Optional.of(inscripcion));
        when(cursoDocentes.findByCursoIdOrderById(42L)).thenReturn(List.of(
                CursoDocente.builder().id(1L).curso(curso).docenteId("docente-12").rol(RolDocenteCurso.TITULAR).build(),
                CursoDocente.builder().id(2L).curso(curso).docenteId("auxiliar-2").rol(RolDocenteCurso.AUXILIAR).build()));
    }

    @Test
    void registraElResultadoAprobadoConElEnvelopeDeCore() throws Exception {
        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        JsonNode sobre = guardado();
        assertThat(sobre.get("eventType").asText()).isEqualTo("academic.course-result.published.v1");
        assertThat(sobre.get("source").asText()).isEqualTo("academic");
        assertThat(sobre.get("specVersion").asText()).isEqualTo("1.0");
        assertThat(sobre.get("subject").asText()).isEqualTo("course/42/student/" + ALUMNO);
        assertThat(sobre.get("actor").get("id").asText()).isEqualTo("academic-service");
        JsonNode data = sobre.get("data");
        assertThat(data.get("courseId").isTextual()).isTrue();
        assertThat(data.get("courseId").asText()).isEqualTo("42");
        assertThat(data.get("courseCode").asText()).isEqualTo("DDA2-A");
        assertThat(data.get("subjectId").asText()).isEqualTo("15");
        assertThat(data.get("subjectCode").asText()).isEqualTo("DDA2");
        assertThat(data.get("subjectName").asText()).isEqualTo("Desarrollo de Aplicaciones II");
        assertThat(data.get("termId").asText()).isEqualTo("8");
        assertThat(data.get("siteId").asText()).isEqualTo(SEDE_BACKOFFICE.toString());
        assertThat(data.get("academicSiteId").asText()).isEqualTo("2");
        assertThat(data.get("siteName").asText()).isEqualTo("Sede Centro");
        assertThat(data.get("studentId").asText()).isEqualTo(ALUMNO);
        assertThat(data.get("enrollmentId").asText()).isEqualTo("7");
        assertThat(data.get("status").asText()).isEqualTo("APROBADO");
        assertThat(data.get("finalGrade").isNumber()).isTrue();
        assertThat(data.get("finalGrade").asDouble()).isEqualTo(8.5);
        assertThat(data.get("passed").asBoolean()).isTrue();
        assertThat(data.get("resultDate").asText()).isEqualTo("2026-11-30");
    }

    @Test
    void sumaPeriodIdCareerIdPlanIdYDocentes() throws Exception {
        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        JsonNode data = guardado().get("data");
        assertThat(data.get("periodId").isTextual()).isTrue();
        assertThat(data.get("periodId").asText()).isEqualTo("8");
        assertThat(data.get("termId").asText()).isEqualTo("8");
        assertThat(data.get("careerId").isTextual()).isTrue();
        assertThat(data.get("careerId").asText()).isEqualTo("3");
        assertThat(data.get("planId").asText()).isEqualTo("4");
        JsonNode teachers = data.get("teachers");
        assertThat(teachers.isArray()).isTrue();
        assertThat(teachers.size()).isEqualTo(2);
        assertThat(teachers.get(0).get("teacherId").asText()).isEqualTo("docente-12");
        assertThat(teachers.get(0).get("role").asText()).isEqualTo("TITULAR");
        assertThat(teachers.get(1).get("teacherId").asText()).isEqualTo("auxiliar-2");
        assertThat(teachers.get(1).get("role").asText()).isEqualTo("AUXILIAR");
    }

    @Test
    void sinDocentesViajaUnaListaVacia() throws Exception {
        when(cursoDocentes.findByCursoIdOrderById(42L)).thenReturn(List.of());

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        JsonNode teachers = guardado().get("data").get("teachers");
        assertThat(teachers.isArray()).isTrue();
        assertThat(teachers.size()).isZero();
    }

    @Test
    void unaCursadaDesaprobadaSinNotaViajaConFinalGradeNull() throws Exception {
        inscripcion.setEstado(EstadoInscripcionCurso.DESAPROBADO);
        inscripcion.setNotaFinal(null);

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.DESAPROBADO));

        JsonNode data = guardado().get("data");
        assertThat(data.get("status").asText()).isEqualTo("DESAPROBADO");
        assertThat(data.has("finalGrade")).isTrue();
        assertThat(data.get("finalGrade").isNull()).isTrue();
        assertThat(data.get("passed").asBoolean()).isFalse();
    }

    @Test
    void libreViajaSinNotaYConLaFechaDelCambio() throws Exception {
        inscripcion.setEstado(EstadoInscripcionCurso.LIBRE);
        inscripcion.setNotaFinal(null);
        inscripcion.setFechaResultado(null);

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.LIBRE));

        JsonNode data = guardado().get("data");
        assertThat(data.get("status").asText()).isEqualTo("LIBRE");
        assertThat(data.get("finalGrade").isNull()).isTrue();
        assertThat(data.get("passed").asBoolean()).isFalse();
        assertThat(data.get("resultDate").asText()).isEqualTo("2026-12-02");
    }

    @Test
    void bajaViajaSinNotaYConLaFechaDelCambio() throws Exception {
        inscripcion.setEstado(EstadoInscripcionCurso.BAJA);
        inscripcion.setNotaFinal(null);
        inscripcion.setFechaResultado(null);

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.INSCRIPTO, EstadoInscripcionCurso.BAJA));

        JsonNode data = guardado().get("data");
        assertThat(data.get("status").asText()).isEqualTo("BAJA");
        assertThat(data.get("finalGrade").isNull()).isTrue();
        assertThat(data.get("passed").asBoolean()).isFalse();
        assertThat(data.get("resultDate").asText()).isEqualTo("2026-12-02");
    }

    @Test
    void unaRectificacionViajaConElEstadoNuevoSinNotaYConLaFechaDelCambio() throws Exception {
        inscripcion.setEstado(EstadoInscripcionCurso.REGULAR);
        inscripcion.setNotaFinal(null);
        inscripcion.setFechaResultado(null);

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.APROBADO, EstadoInscripcionCurso.REGULAR));

        JsonNode data = guardado().get("data");
        assertThat(data.get("status").asText()).isEqualTo("REGULAR");
        assertThat(data.get("finalGrade").isNull()).isTrue();
        assertThat(data.get("passed").asBoolean()).isFalse();
        assertThat(data.get("resultDate").asText()).isEqualTo("2026-12-02");
    }

    @Test
    void finalGradeSoloViajaEnAprobadoODesaprobado() {
        inscripcion.setEstado(EstadoInscripcionCurso.LIBRE);
        inscripcion.setNotaFinal(new BigDecimal("4"));

        Map<String, Object> data = PublicadorResultadosCursada.data(inscripcion, List.of(), DIA_DEL_CAMBIO);

        assertThat(data).containsEntry("finalGrade", null);
        // La fecha de resultado registrada gana sobre la del cambio.
        assertThat(data).containsEntry("resultDate", "2026-11-30");
    }

    @Test
    void elDataTieneExactamenteLosCamposAcordados() {
        Map<String, Object> data = PublicadorResultadosCursada.data(inscripcion, List.of(), null);

        assertThat(data.keySet()).containsExactly("courseId", "courseCode", "subjectId", "subjectCode",
                "subjectName", "termId", "periodId", "careerId", "planId", "siteId", "academicSiteId", "siteName",
                "studentId", "enrollmentId", "status", "finalGrade", "passed", "resultDate", "teachers");
    }

    @Test
    void unaAsignaturaSinPlanViajaConCareerIdYPlanIdNull() {
        inscripcion.getCurso().getAsignatura().setPlan(null);

        Map<String, Object> data = PublicadorResultadosCursada.data(inscripcion, List.of(), null);

        assertThat(data).containsEntry("careerId", null).containsEntry("planId", null);
    }

    @Test
    void unaSedeSinSincronizarConBackofficeViajaConSiteIdNull() throws Exception {
        inscripcion.getCurso().getSede().setBackofficeSiteId(null);

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        JsonNode data = guardado().get("data");
        assertThat(data.get("siteId").isNull()).isTrue();
        assertThat(data.get("academicSiteId").asText()).isEqualTo("2");
    }

    @Test
    void conElFlagDeResultadosApagadoNoRegistraNada() {
        listener(true, false).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        verifyNoInteractions(outbox);
        verify(inscripciones, never()).findByCursoIdAndAlumnoId(any(), any());
    }

    @Test
    void conLaPublicacionGeneralApagadaNoRegistraNada() {
        listener(false, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        verifyNoInteractions(outbox);
        verify(inscripciones, never()).findByCursoIdAndAlumnoId(any(), any());
    }

    @Test
    void sinLaInscripcionNoRegistraNada() {
        when(inscripciones.findByCursoIdAndAlumnoId(42L, ALUMNO)).thenReturn(Optional.empty());

        listener(true, true).registrar(cambio(EstadoInscripcionCurso.CURSANDO, EstadoInscripcionCurso.APROBADO));

        verifyNoInteractions(outbox);
    }

    /** El outbox se escribe en la misma transacción que el resultado. */
    @Test
    void escuchaElCambioDeResultadoAntesDelCommit() throws Exception {
        TransactionalEventListener anotacion = PublicadorResultadosCursada.class
                .getMethod("registrar", CambioResultadoCursada.class)
                .getAnnotation(TransactionalEventListener.class);

        assertThat(anotacion).isNotNull();
        assertThat(anotacion.phase()).isEqualTo(TransactionPhase.BEFORE_COMMIT);
        assertThat(anotacion.fallbackExecution()).isFalse();
    }

    /** El evento legado de Analítica (Rabbit) ya no dispara academic.course-result.published.v1. */
    @Test
    void yaNoEscuchaElEventoLegado() {
        assertThatThrownBy(() -> PublicadorResultadosCursada.class.getMethod("registrar", EventoResultadoPublicado.class))
                .isInstanceOf(NoSuchMethodException.class);
    }

    private PublicadorResultadosCursada listener(boolean publicacion, boolean resultados) {
        var propiedades = new PropiedadesEventosCore(publicacion, URL, Duration.ofSeconds(15), 3, resultados);
        return new PublicadorResultadosCursada(new PublicadorEventosCore(propiedades, outbox, json, RELOJ),
                inscripciones, cursoDocentes);
    }

    private JsonNode guardado() throws Exception {
        ArgumentCaptor<EventoPublicado> guardado = ArgumentCaptor.forClass(EventoPublicado.class);
        verify(outbox).save(guardado.capture());
        assertThat(guardado.getValue().getTipo()).isEqualTo(PublicadorEventosCore.RESULTADO_CURSADA);
        assertThat(guardado.getValue().getEstado()).isEqualTo(EventoPublicado.PENDIENTE);
        return json.readTree(guardado.getValue().getSobre());
    }

    private static CambioResultadoCursada cambio(EstadoInscripcionCurso anterior, EstadoInscripcionCurso nuevo) {
        return new CambioResultadoCursada(42L, ALUMNO, 7L, anterior, nuevo, DIA_DEL_CAMBIO);
    }
}
