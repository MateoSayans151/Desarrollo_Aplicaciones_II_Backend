package ar.edu.universidad.gestionacademica.Integracion.Core;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Integracion.Analitica.EventoResultadoPublicado;
import ar.edu.universidad.gestionacademica.Modelos.EventoNotificacionDto;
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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** I-03: academic.course-result.published.v1 al outbox de CORE. */
class PublicadorResultadosCursadaTest {
    private static final String URL = "https://core.test/internal/v1/events";
    private static final Clock RELOJ = Clock.fixed(Instant.parse("2026-12-02T15:00:00Z"), ZoneOffset.UTC);
    private static final UUID SEDE_BACKOFFICE = UUID.fromString("5b1f7c2e-3a4d-4e8f-9a0b-1c2d3e4f5a6b");
    private static final String ALUMNO = "8f14e45f-ceea-467a-9575-1d4b2c3a7e90";

    private final EventoPublicadoRepositorio outbox = mock(EventoPublicadoRepositorio.class);
    private final InscripcionCursoRepositorio inscripciones = mock(InscripcionCursoRepositorio.class);
    private final ObjectMapper json = new ObjectMapper();

    @BeforeEach
    void inscripcion() {
        Curso curso = Curso.builder().id(42L).codigo("DDA2-A")
                .asignatura(Asignatura.builder().id(15L).codigo("DDA2").nombre("Desarrollo de Aplicaciones II").build())
                .periodo(PeriodoAcademico.builder().id(8L).anio(2026).numero(2).build())
                .sede(Sede.builder().id(2L).nombre("Sede Centro").backofficeSiteId(SEDE_BACKOFFICE).build())
                .build();
        InscripcionCurso inscripcion = InscripcionCurso.builder().id(7L).curso(curso).alumnoId(ALUMNO)
                .fechaInscripcion(LocalDate.of(2026, 7, 15)).estado(EstadoInscripcionCurso.APROBADO).build();
        when(inscripciones.findByCursoIdAndAlumnoId(42L, ALUMNO)).thenReturn(Optional.of(inscripcion));
    }

    @Test
    void registraElResultadoAprobadoConElEnvelopeDeCore() throws Exception {
        listener(true, true).registrar(evento(EstadoInscripcionCurso.APROBADO, new BigDecimal("8.50")));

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
        assertThat(data.get("studentId").asText()).isEqualTo(ALUMNO);
        assertThat(data.get("enrollmentId").asText()).isEqualTo("7");
        assertThat(data.get("status").asText()).isEqualTo("APROBADO");
        assertThat(data.get("finalGrade").isNumber()).isTrue();
        assertThat(data.get("finalGrade").asDouble()).isEqualTo(8.5);
        assertThat(data.get("passed").asBoolean()).isTrue();
        assertThat(data.get("resultDate").asText()).isEqualTo("2026-11-30");
    }

    @Test
    void unaCursadaDesaprobadaSinNotaViajaConFinalGradeNull() throws Exception {
        listener(true, true).registrar(evento(EstadoInscripcionCurso.DESAPROBADO, null));

        JsonNode data = guardado().get("data");
        assertThat(data.get("status").asText()).isEqualTo("DESAPROBADO");
        assertThat(data.has("finalGrade")).isTrue();
        assertThat(data.get("finalGrade").isNull()).isTrue();
        assertThat(data.get("passed").asBoolean()).isFalse();
        assertThat(data.get("courseId").isTextual()).isTrue();
    }

    @Test
    void unaSedeSinSincronizarConBackofficeViajaConSiteIdNull() throws Exception {
        InscripcionCurso inscripcion = inscripciones.findByCursoIdAndAlumnoId(42L, ALUMNO).orElseThrow();
        inscripcion.getCurso().getSede().setBackofficeSiteId(null);

        listener(true, true).registrar(evento(EstadoInscripcionCurso.APROBADO, new BigDecimal("7")));

        JsonNode data = guardado().get("data");
        assertThat(data.get("siteId").isNull()).isTrue();
        assertThat(data.get("academicSiteId").asText()).isEqualTo("2");
    }

    @Test
    void conElFlagDeResultadosApagadoNoRegistraNada() {
        listener(true, false).registrar(evento(EstadoInscripcionCurso.APROBADO, new BigDecimal("8")));

        verifyNoInteractions(outbox);
        verify(inscripciones, never()).findByCursoIdAndAlumnoId(any(), any());
    }

    @Test
    void conLaPublicacionGeneralApagadaNoRegistraNada() {
        listener(false, true).registrar(evento(EstadoInscripcionCurso.APROBADO, new BigDecimal("8")));

        verifyNoInteractions(outbox);
        verify(inscripciones, never()).findByCursoIdAndAlumnoId(any(), any());
    }

    @Test
    void sinLaInscripcionNoRegistraNada() {
        when(inscripciones.findByCursoIdAndAlumnoId(42L, ALUMNO)).thenReturn(Optional.empty());

        listener(true, true).registrar(evento(EstadoInscripcionCurso.APROBADO, new BigDecimal("8")));

        verifyNoInteractions(outbox);
    }

    /** El outbox se escribe en la misma transacción que el resultado. */
    @Test
    void escuchaAntesDelCommit() throws Exception {
        TransactionalEventListener anotacion = PublicadorResultadosCursada.class
                .getMethod("registrar", EventoResultadoPublicado.class)
                .getAnnotation(TransactionalEventListener.class);

        assertThat(anotacion).isNotNull();
        assertThat(anotacion.phase()).isEqualTo(TransactionPhase.BEFORE_COMMIT);
        assertThat(anotacion.fallbackExecution()).isFalse();
    }

    private PublicadorResultadosCursada listener(boolean publicacion, boolean resultados) {
        var propiedades = new PropiedadesEventosCore(publicacion, URL, Duration.ofSeconds(15), 3, resultados);
        return new PublicadorResultadosCursada(new PublicadorEventosCore(propiedades, outbox, json, RELOJ), inscripciones);
    }

    private JsonNode guardado() throws Exception {
        ArgumentCaptor<EventoPublicado> guardado = ArgumentCaptor.forClass(EventoPublicado.class);
        verify(outbox).save(guardado.capture());
        assertThat(guardado.getValue().getTipo()).isEqualTo(PublicadorEventosCore.RESULTADO_CURSADA);
        assertThat(guardado.getValue().getEstado()).isEqualTo(EventoPublicado.PENDIENTE);
        return json.readTree(guardado.getValue().getSobre());
    }

    private static EventoResultadoPublicado evento(EstadoInscripcionCurso estado, BigDecimal nota) {
        var payload = new EventoNotificacionDto.Payload(ALUMNO, 42L, "DDA2", "DDA2-A", "docente-12", "Sede Centro",
                "2026-2Q", nota, estado, estado == EstadoInscripcionCurso.APROBADO, LocalDate.of(2026, 11, 30));
        return new EventoResultadoPublicado(new EventoNotificacionDto("acad-res-" + ALUMNO + "-curso-42",
                "academica", "resultado.publicado", Instant.parse("2026-12-02T15:00:00Z"), payload));
    }
}
