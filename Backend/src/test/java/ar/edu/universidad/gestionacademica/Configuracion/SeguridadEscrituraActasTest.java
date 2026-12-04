package ar.edu.universidad.gestionacademica.Configuracion;

import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.EstructuraAcademicaServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.PlanificacionServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.RegularidadServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.UsuarioServicio;
import ar.edu.universidad.gestionacademica.Controllers.CursoController;
import ar.edu.universidad.gestionacademica.Controllers.EstructuraAcademicaController;
import ar.edu.universidad.gestionacademica.Controllers.InscripcionAlumnoController;
import ar.edu.universidad.gestionacademica.Controllers.PlanificacionController;
import ar.edu.universidad.gestionacademica.Controllers.RegularidadController;
import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Seguridad.AccesoAcademico;
import ar.edu.universidad.gestionacademica.Seguridad.ConvertidorJwtCore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static ar.edu.universidad.gestionacademica.Modelos.CursoDto.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * I-14 / I-22: el servicio de Docencia (G2) llama por el gateway con su token de servicio. Sólo los
 * servicios de core.docencia.services (por defecto "teacher", el claim real de su token) entran, y sólo
 * a las lecturas de los portales, a los datos de un curso y a los dos PUT de resultado final.
 */
@WebMvcTest({CursoController.class, RegularidadController.class, EstructuraAcademicaController.class,
        PlanificacionController.class, InscripcionAlumnoController.class})
@Import({ConfiguracionSeguridad.class, ManejadorErrores.class, AccesoAcademico.class})
class SeguridadEscrituraActasTest {
    private static final String ALUMNO = "8b0c1f6e-0000-0000-0000-00000000a1a1";
    private static final String NOTA = "{\"notaFinal\":8,\"estado\":\"APROBADO\"}";
    private static final String DESAPROBADO_SIN_NOTA = "{\"estado\":\"DESAPROBADO\",\"notaFinal\":null}";

    /** Lo que lee el Portal de Docencia: catálogos de los portales y datos de un curso. */
    private static final List<String> LECTURAS = List.of(
            "/api/v1/academica/carreras", "/api/v1/academica/carreras/3/planes",
            "/api/v1/academica/planes/4/asignaturas", "/api/v1/academica/asignaturas/15/correlatividades",
            "/api/v1/planificacion/periodos", "/api/v1/planificacion/turnos-examen",
            "/api/v1/planificacion/cursos", "/api/v1/planificacion/cursos?periodoId=8",
            "/api/v1/planificacion/sedes", "/api/v1/planificacion/sedes/2/aulas",
            "/api/v1/planificacion/aulas/4/agenda?fecha=2026-12-01",
            "/api/v1/planificacion/asignaturas/15/agenda?desde=2026-12-01&hasta=2026-12-31",
            "/api/v1/regularidad/cursos/42",
            "/api/v1/planificacion/cursos/42", "/api/v1/planificacion/cursos/42/docentes",
            "/api/v1/planificacion/cursos/42/alumnos", "/api/v1/planificacion/cursos/42/notas",
            "/api/v1/planificacion/cursos/42/notas/" + ALUMNO);

    @Autowired
    private MockMvc mvc;
    @MockBean
    private CursoServicio cursos;
    @MockBean
    private RegularidadServicio regularidades;
    @MockBean
    private EstructuraAcademicaServicio estructura;
    @MockBean
    private PlanificacionServicio planificacion;
    @MockBean
    private UsuarioServicio usuarios;
    @MockBean
    private CursoDocenteRepositorio docentes;

    @Test
    void elServicioDeDocenciaLeeLosCatalogosYLosDatosDeUnCurso() throws Exception {
        for (String ruta : LECTURAS) {
            mvc.perform(get(ruta).with(servicio("teacher"))).andExpect(status().isOk());
        }
        verify(cursos).detalle(42L);
        verify(cursos).listarAlumnos(42L);
        verify(cursos).listarNotas(42L);
        verify(cursos).consultarNota(42L, ALUMNO);
    }

    @Test
    void elServicioDeDocenciaCargaLaNotaFinalYElResultadoDeLaCursada() throws Exception {
        when(cursos.cargarNota(eq(42L), eq(ALUMNO), any())).thenReturn(new NotaFinalCursoRespuestaDto(
                ALUMNO, new BigDecimal("8.00"), EstadoInscripcionCurso.APROBADO, LocalDate.of(2026, 12, 1)));
        when(cursos.actualizarInscripcion(eq(42L), eq(ALUMNO), any())).thenReturn(new InscripcionCursoRespuestaDto(
                71L, ALUMNO, LocalDate.of(2026, 8, 1), EstadoInscripcionCurso.DESAPROBADO, null, LocalDate.of(2026, 12, 1)));

        mvc.perform(put("/api/v1/planificacion/cursos/42/notas/" + ALUMNO).with(servicio("teacher"))
                        .contentType(MediaType.APPLICATION_JSON).content(NOTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("APROBADO"));
        mvc.perform(put("/api/v1/planificacion/cursos/42/inscripciones/" + ALUMNO).with(servicio("teacher"))
                        .contentType(MediaType.APPLICATION_JSON).content(DESAPROBADO_SIN_NOTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DESAPROBADO"));
    }

    @Test
    void elServicioDeDocenciaSoloInformaResultadosNoDaDeBajaNiReinscribe() throws Exception {
        for (String estado : List.of("BAJA", "INSCRIPTO", "CURSANDO")) {
            mvc.perform(put("/api/v1/planificacion/cursos/42/inscripciones/" + ALUMNO).with(servicio("teacher"))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"" + estado + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        }
        verify(cursos, never()).actualizarInscripcion(any(), any(), any());
        for (String estado : List.of("REGULAR", "LIBRE")) {
            mvc.perform(put("/api/v1/planificacion/cursos/42/inscripciones/" + ALUMNO).with(servicio("teacher"))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"" + estado + "\"}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void elServicioDeDocenciaNoHaceNadaAdministrativoNiEditaLaRegularidad() throws Exception {
        for (RequestBuilder pedido : escriturasAdministrativas("teacher")) {
            mvc.perform(pedido).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(get("/api/v1/planificacion/asignaciones").with(servicio("teacher")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/planificacion/alumnos/" + ALUMNO + "/inscripciones").with(servicio("teacher")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/carreras").with(servicio("teacher"))).andExpect(status().isForbidden());
        verifyNoInteractions(regularidades, planificacion);
        verify(cursos, never()).crear(any());
        verify(cursos, never()).inscribirAlumno(any(), any());
        verify(cursos, never()).actualizarEstado(any(), any());
        verify(cursos, never()).asignarDocente(any(), any());
        verify(cursos, never()).actualizarRolDocente(any(), any(), any());
        verify(cursos, never()).quitarDocente(any(), any());
        verify(cursos, never()).actualizarHorario(any(), any());
        verify(estructura, never()).crearCarrera(any());
    }

    @Test
    void otroServicioNoLeeNiCargaResultadosEnApiV1() throws Exception {
        for (String ruta : LECTURAS) {
            mvc.perform(get(ruta).with(servicio("backoffice"))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(put("/api/v1/planificacion/cursos/42/notas/" + ALUMNO).with(servicio("backoffice"))
                        .contentType(MediaType.APPLICATION_JSON).content(NOTA))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/planificacion/cursos/42/inscripciones/" + ALUMNO).with(servicio("backoffice"))
                        .contentType(MediaType.APPLICATION_JSON).content(DESAPROBADO_SIN_NOTA))
                .andExpect(status().isForbidden());
        for (RequestBuilder pedido : escriturasAdministrativas("backoffice")) {
            mvc.perform(pedido).andExpect(status().isForbidden());
        }
        verify(cursos, never()).cargarNota(any(), any(), any());
        verify(cursos, never()).actualizarInscripcion(any(), any(), any());
        verify(cursos, never()).detalle(any());
    }

    private static List<RequestBuilder> escriturasAdministrativas(String nombre) {
        return List.of(
                put("/api/v1/regularidad/cursos/42").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"asistenciaMinima\":75,\"promedioMinimo\":6}"),
                post("/api/v1/planificacion/cursos").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"),
                post("/api/v1/planificacion/cursos/42/inscripciones").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"alumnoId\":\"" + ALUMNO + "\"}"),
                put("/api/v1/planificacion/cursos/42/estado").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"FINALIZADO\"}"),
                post("/api/v1/planificacion/cursos/42/docentes").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"docenteId\":\"8b0c1f6e-0000-0000-0000-00000000d0d0\",\"rol\":\"TITULAR\"}"),
                put("/api/v1/planificacion/cursos/42/docentes/8b0c1f6e-0000-0000-0000-00000000d0d0").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rol\":\"ADJUNTO\"}"),
                delete("/api/v1/planificacion/cursos/42/docentes/8b0c1f6e-0000-0000-0000-00000000d0d0").with(servicio(nombre)),
                put("/api/v1/planificacion/cursos/42/horario").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"),
                post("/api/v1/planificacion/periodos").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"),
                post("/api/v1/academica/carreras").with(servicio(nombre))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"));
    }

    /** Token de servicio de CORE: sub "service:<nombre>" y claim service. */
    private static JwtRequestPostProcessor servicio(String nombre) {
        return jwt().jwt(token -> {
            token.subject("service:" + nombre);
            token.claim("service", nombre);
        }).authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }
}
