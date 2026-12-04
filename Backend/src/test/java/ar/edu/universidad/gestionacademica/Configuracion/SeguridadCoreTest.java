package ar.edu.universidad.gestionacademica.Configuracion;

import ar.edu.universidad.gestionacademica.BusinessLogic.ConsultasInternasServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.EstructuraAcademicaServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.PlanificacionServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.UsuarioServicio;
import ar.edu.universidad.gestionacademica.Controllers.CursoController;
import ar.edu.universidad.gestionacademica.Controllers.EstructuraAcademicaController;
import ar.edu.universidad.gestionacademica.Controllers.InscripcionAlumnoController;
import ar.edu.universidad.gestionacademica.Controllers.InternoController;
import ar.edu.universidad.gestionacademica.Entidades.RolDocenteCurso;
import ar.edu.universidad.gestionacademica.Excepciones.RecursoNoEncontradoException;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto.CrearCursoDocenteDto;
import ar.edu.universidad.gestionacademica.Modelos.CursoDto.CrearInscripcionCursoDto;
import ar.edu.universidad.gestionacademica.Modelos.InternoDto.PaginaResultadosCursadaDto;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Seguridad.AccesoAcademico;
import ar.edu.universidad.gestionacademica.Seguridad.ConvertidorJwtCore;
import ar.edu.universidad.gestionacademica.Seguridad.CorrelationId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Autorización con el JWT de CORE: roles, permiso academic:manage, propiedad del recurso y tokens de servicio. */
@WebMvcTest({CursoController.class, EstructuraAcademicaController.class, InscripcionAlumnoController.class,
        InternoController.class})
@Import({ConfiguracionSeguridad.class, ManejadorErrores.class, AccesoAcademico.class})
class SeguridadCoreTest {
    private static final String ALUMNO = "8b0c1f6e-0000-0000-0000-00000000a1a1";
    private static final String DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d0d0";
    private static final String OTRO_ALUMNO = "8b0c1f6e-0000-0000-0000-00000000b2b2";

    @Autowired
    private MockMvc mvc;
    @MockBean
    private CursoServicio cursos;
    @MockBean
    private EstructuraAcademicaServicio estructura;
    @MockBean
    private UsuarioServicio usuarios;
    @MockBean
    private CursoDocenteRepositorio docentes;
    @MockBean
    private PlanificacionServicio planificacion;
    @MockBean
    private ConsultasInternasServicio consultas;

    /** Rutas internas que pide Analítica (I-16): las cinco nuevas y las tres de estructura. */
    private static final List<String> RUTAS_ANALITICA = List.of(
            "/internal/v1/periodos", "/internal/v1/sedes", "/internal/v1/cursos?periodoId=8",
            "/internal/v1/cursos/5", "/internal/v1/resultados-cursada?periodoId=8&cursoId=5",
            "/internal/v1/carreras", "/internal/v1/carreras/3/planes", "/internal/v1/planes/4/asignaturas");

    @Test
    void elAdministradorAcademicoDeCorePuedeEscribir() throws Exception {
        mvc.perform(put("/api/v1/planificacion/cursos/5/estado").with(usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN"))))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"CANCELADO\"}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/v1/planificacion/cursos/5/estado")
                        .with(usuario("admin-2", Map.of("roles", List.of("STAFF"), "permissions", List.of("academic:manage"))))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"CANCELADO\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void unAlumnoLeeCatalogosPeroNoLosModifica() throws Exception {
        mvc.perform(get("/api/v1/academica/carreras").with(alumno())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/planificacion/cursos").with(alumno())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/academica/carreras").with(alumno())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"codigo\":\"ARQ-001\",\"nombre\":\"x\",\"facultad\":\"x\",\"titulo\":\"x\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    /**
     * I-14: docenteId no filtra /planificacion/cursos. Antes se ignoraba y devolvía todos los cursos;
     * ahora responde 400 VALIDATION_ERROR señalando la ruta de los cursos del docente, para cualquiera
     * que pueda leer el listado. Sin docenteId (o sólo con periodoId) sigue igual.
     */
    @Test
    void elListadoDeCursosRechazaDocenteIdYSenalaLaRutaDelDocente() throws Exception {
        List<JwtRequestPostProcessor> lectores = List.of(
                usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN"))), docente(), servicio("teacher"));
        for (JwtRequestPostProcessor lector : lectores) {
            for (String ruta : List.of("/api/v1/planificacion/cursos?docenteId=" + DOCENTE,
                    "/api/v1/planificacion/cursos?docenteId=", "/api/v1/planificacion/cursos?periodoId=8&docenteId=x")) {
                mvc.perform(get(ruta).with(lector).header(CorrelationId.HEADER, "corr-i14"))
                        .andExpect(status().isBadRequest())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString(
                                "GET /api/v1/planificacion/docentes/{docenteId}/cursos")))
                        .andExpect(jsonPath("$.correlationId").value("corr-i14"));
            }
        }
        verify(cursos, never()).listar(any());

        for (JwtRequestPostProcessor lector : lectores) {
            mvc.perform(get("/api/v1/planificacion/cursos").with(lector)).andExpect(status().isOk());
            mvc.perform(get("/api/v1/planificacion/cursos?periodoId=8").with(lector)).andExpect(status().isOk());
        }
        verify(cursos, times(3)).listar(null);
        verify(cursos, times(3)).listar(8L);
    }

    @Test
    void unAlumnoSoloVeSusPropiasInscripciones() throws Exception {
        mvc.perform(get("/api/v1/planificacion/alumnos/" + ALUMNO + "/inscripciones").with(alumno()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/planificacion/alumnos/otro-alumno/inscripciones").with(alumno()))
                .andExpect(status().isForbidden());
    }

    @Test
    void unAlumnoSoloPuedeInscribirseASiMismo() throws Exception {
        mvc.perform(post("/api/v1/planificacion/cursos/5/inscripciones").with(alumno())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"alumnoId\":\"" + ALUMNO + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/planificacion/cursos/5/inscripciones").with(alumno())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"alumnoId\":\"" + OTRO_ALUMNO + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(cursos, never()).inscribirAlumno(5L, new CrearInscripcionCursoDto(OTRO_ALUMNO));
    }

    /**
     * W-59 (I-36): el alumnoId del alta de inscripción tiene que ser el userId (UUID) de CORE/Backoffice.
     * Un id inventado ('alumno-1001'), vacío o ausente se rechaza con 400 VALIDATION_ERROR antes de llegar
     * al servicio, sea quien sea el que inscribe. Un UUID en mayúsculas o minúsculas sigue pasando.
     */
    @Test
    void elAltaDeInscripcionRechazaUnAlumnoIdQueNoEsUuid() throws Exception {
        JwtRequestPostProcessor admin = usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")));
        List<String> cuerpos = List.of("{\"alumnoId\":\"alumno-1001\"}", "{\"alumnoId\":\"otro-alumno\"}",
                "{\"alumnoId\":\"\"}", "{}", "{\"alumnoId\":\"8b0c1f6e00000000000000000000a1a1\"}",
                "{\"alumnoId\":\"" + ALUMNO + "-x\"}", "{\"alumnoId\":\" " + ALUMNO + " \"}");
        for (JwtRequestPostProcessor quien : List.of(admin, alumno())) {
            for (String cuerpo : cuerpos) {
                mvc.perform(post("/api/v1/planificacion/cursos/5/inscripciones").with(quien)
                                .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                        .andExpect(status().isBadRequest())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.errors.alumnoId")
                                .value("alumnoId tiene que ser el userId (UUID) de CORE/Backoffice"));
            }
        }
        verify(cursos, never()).inscribirAlumno(any(), any());

        mvc.perform(post("/api/v1/planificacion/cursos/5/inscripciones").with(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"alumnoId\":\"" + OTRO_ALUMNO + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/planificacion/cursos/5/inscripciones").with(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alumnoId\":\"" + OTRO_ALUMNO.toUpperCase() + "\"}"))
                .andExpect(status().isCreated());
        verify(cursos).inscribirAlumno(5L, new CrearInscripcionCursoDto(OTRO_ALUMNO));
        verify(cursos).inscribirAlumno(5L, new CrearInscripcionCursoDto(OTRO_ALUMNO.toUpperCase()));
    }

    /** W-59: lo mismo al asignar un docente a un curso: docenteId tiene que ser el userId (UUID) de CORE. */
    @Test
    void laAsignacionDeDocenteRechazaUnDocenteIdQueNoEsUuid() throws Exception {
        JwtRequestPostProcessor admin = usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")));
        for (String docenteId : List.of("\"docente-123\"", "\"x\"", "\"\"", "null")) {
            mvc.perform(post("/api/v1/planificacion/cursos/5/docentes").with(admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"docenteId\":" + docenteId + ",\"rol\":\"TITULAR\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors.docenteId")
                            .value("docenteId tiene que ser el userId (UUID) de CORE/Backoffice"));
        }
        verify(cursos, never()).asignarDocente(any(), any());

        mvc.perform(post("/api/v1/planificacion/cursos/5/docentes").with(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"docenteId\":\"" + DOCENTE + "\",\"rol\":\"TITULAR\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/planificacion/cursos/5/docentes").with(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"docenteId\":\"" + DOCENTE.toUpperCase() + "\",\"rol\":\"ADJUNTO\"}"))
                .andExpect(status().isCreated());
        verify(cursos).asignarDocente(5L, new CrearCursoDocenteDto(DOCENTE, RolDocenteCurso.TITULAR));
        verify(cursos).asignarDocente(5L, new CrearCursoDocenteDto(DOCENTE.toUpperCase(), RolDocenteCurso.ADJUNTO));
    }

    @Test
    void unAlumnoNoVeLosDatosDeUnCursoPeroSiSuPropiaNota() throws Exception {
        mvc.perform(get("/api/v1/planificacion/cursos/5/alumnos").with(alumno())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/planificacion/cursos/5/notas/" + ALUMNO).with(alumno())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/planificacion/cursos/5/notas/otro-alumno").with(alumno())).andExpect(status().isForbidden());
    }

    @Test
    void unDocenteSoloOperaSobreLosCursosQueDicta() throws Exception {
        when(docentes.existsByCursoIdAndDocenteId(5L, DOCENTE)).thenReturn(true);

        mvc.perform(get("/api/v1/planificacion/cursos/5/alumnos").with(docente())).andExpect(status().isOk());
        mvc.perform(put("/api/v1/planificacion/cursos/5/notas/" + ALUMNO).with(docente())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"notaFinal\":8,\"estado\":\"APROBADO\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/planificacion/cursos/6/alumnos").with(docente())).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/planificacion/cursos/5/estado").with(docente())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"CANCELADO\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void lasRutasInternasSoloAceptanTokensDeServicio() throws Exception {
        when(estructura.listarCarreras()).thenReturn(List.of());

        mvc.perform(get("/internal/v1/carreras").with(usuario("svc", Map.of("service", "backoffice"))))
                .andExpect(status().isOk());
        mvc.perform(get("/internal/v1/carreras/3/planes").with(usuario("svc", Map.of("service", "backoffice"))))
                .andExpect(status().isOk());
        // Sólo backoffice y analytics: otro servicio (o el clientId en lugar del claim service) queda afuera.
        mvc.perform(get("/internal/v1/carreras").with(usuario("svc", Map.of("service", "backoffice-service"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/carreras").with(usuario("svc", Map.of("service", "teacher"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/carreras").with(alumno())).andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/carreras")).andExpect(status().isUnauthorized());
    }

    @Test
    void analiticaLeeLasRutasInternasDelTableroAcademico() throws Exception {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("courseId", "5");
        item.put("periodId", "8");
        item.put("studentId", ALUMNO);
        item.put("enrollmentId", "31");
        item.put("status", "APROBADO");
        item.put("finalGrade", new BigDecimal("8.50"));
        item.put("resultDate", "2026-07-10");
        item.put("teachers", List.of(Map.of("teacherId", DOCENTE, "role", "TITULAR")));
        when(consultas.resultadosCursada(8L, 5L, null, null))
                .thenReturn(new PaginaResultadosCursadaDto(List.of(item), "c2lndWllbnRl"));

        for (String ruta : RUTAS_ANALITICA) {
            mvc.perform(get(ruta).with(servicio("analytics"))).andExpect(status().isOk());
            mvc.perform(get(ruta).with(servicio("backoffice"))).andExpect(status().isOk());
        }
        mvc.perform(get("/internal/v1/resultados-cursada?periodoId=8&cursoId=5").with(servicio("analytics")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].enrollmentId").value("31"))
                .andExpect(jsonPath("$.items[0].courseId").value("5"))
                .andExpect(jsonPath("$.items[0].periodId").value("8"))
                .andExpect(jsonPath("$.items[0].studentId").value(ALUMNO))
                .andExpect(jsonPath("$.items[0].status").value("APROBADO"))
                .andExpect(jsonPath("$.items[0].finalGrade").value(8.5))
                .andExpect(jsonPath("$.items[0].resultDate").value("2026-07-10"))
                .andExpect(jsonPath("$.items[0].teachers[0].teacherId").value(DOCENTE))
                .andExpect(jsonPath("$.items[0].teachers[0].role").value("TITULAR"))
                .andExpect(jsonPath("$.nextCursor").value("c2lndWllbnRl"));
        mvc.perform(get("/internal/v1/resultados-cursada").with(servicio("analytics"))).andExpect(status().isOk());
        verify(cursos, times(2)).listar(8L);
        verify(cursos, times(2)).detalle(5L);
        verify(consultas).resultadosCursada(null, null, null, null);
    }

    /** I-03: periodId/courseId (y sus alias periodoId/cursoId), cursor y limit llegan al servicio. */
    @Test
    void elBackfillDeResultadosAceptaLosNombresAcordadosYSusAlias() throws Exception {
        mvc.perform(get("/internal/v1/resultados-cursada?periodId=8&courseId=5&cursor=abc&limit=50")
                        .with(servicio("analytics")))
                .andExpect(status().isOk());
        mvc.perform(get("/internal/v1/resultados-cursada?periodoId=9&cursoId=6").with(servicio("analytics")))
                .andExpect(status().isOk());
        mvc.perform(get("/internal/v1/resultados-cursada?periodId=7&periodoId=7").with(servicio("analytics")))
                .andExpect(status().isOk());

        verify(consultas).resultadosCursada(8L, 5L, "abc", 50);
        verify(consultas).resultadosCursada(9L, 6L, null, null);
        verify(consultas).resultadosCursada(7L, null, null, null);
    }

    @Test
    void elBackfillRechazaParametrosInvalidosConBadRequest() throws Exception {
        when(consultas.resultadosCursada(any(), any(), any(), eq(0)))
                .thenThrow(new ReglaNegocioException("El parámetro limit debe estar entre 1 y 500"));

        mvc.perform(get("/internal/v1/resultados-cursada?limit=0").with(servicio("analytics")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        mvc.perform(get("/internal/v1/resultados-cursada?limit=muchos").with(servicio("analytics")))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/internal/v1/resultados-cursada?periodId=8&periodoId=9").with(servicio("analytics")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        verify(consultas, never()).resultadosCursada(eq(8L), any(), any(), any());
    }

    @Test
    void lasRutasInternasNuevasNoAceptanOtrosServiciosNiPersonas() throws Exception {
        when(docentes.existsByCursoIdAndDocenteId(any(), any())).thenReturn(true);
        for (String ruta : RUTAS_ANALITICA) {
            mvc.perform(get(ruta).with(servicio("otro"))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mvc.perform(get(ruta).with(servicio("analytics-service"))).andExpect(status().isForbidden());
            mvc.perform(get(ruta).with(alumno())).andExpect(status().isForbidden());
            mvc.perform(get(ruta).with(docente())).andExpect(status().isForbidden());
            mvc.perform(get(ruta).with(usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")))))
                    .andExpect(status().isForbidden());
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        }
        verify(consultas, never()).resultadosCursada(any(), any(), any(), any());
    }

    @Test
    @WithMockUser(roles = "ADMINISTRATIVO")
    void laSesionLocalNoAlcanzaParaLasRutasInternas() throws Exception {
        mvc.perform(get("/internal/v1/carreras")).andExpect(status().isForbidden());
        for (String ruta : RUTAS_ANALITICA) {
            mvc.perform(get(ruta)).andExpect(status().isForbidden());
        }
    }

    @Test
    void unaRutaInexistenteRespondeRouteNotFoundYUnIdInexistenteResourceNotFound() throws Exception {
        mvc.perform(get("/internal/v1/no-existe").with(servicio("analytics")))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andExpect(jsonPath("$.correlationId").exists());
        mvc.perform(get("/api/v1/no-existe").with(usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));

        when(cursos.detalle(99L)).thenThrow(new RecursoNoEncontradoException("Curso no encontrado"));
        mvc.perform(get("/internal/v1/cursos/99").with(servicio("analytics")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void metodoYTipoDeContenidoNoSoportadosTienenSuPropioCodigo() throws Exception {
        JwtRequestPostProcessor admin = usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")));
        mvc.perform(delete("/api/v1/planificacion/cursos/5").with(admin))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists("Allow"))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        mvc.perform(put("/api/v1/planificacion/cursos/5/estado").with(admin)
                        .contentType(MediaType.TEXT_PLAIN).content("CANCELADO"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    @WithMockUser(roles = "ADMINISTRATIVO")
    void laSesionLocalDelFrontendSigueFuncionandoEnApiV1() throws Exception {
        mvc.perform(get("/api/v1/planificacion/cursos/5/alumnos")).andExpect(status().isOk());
    }

    @Test
    void propagaElCorrelationIdRecibidoEnLosErrores() throws Exception {
        mvc.perform(get("/api/v1/planificacion/cursos").header(CorrelationId.HEADER, "corr-123"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.correlationId").value("corr-123"));
    }

    private static JwtRequestPostProcessor alumno() {
        return usuario(ALUMNO, Map.of("roles", List.of("STUDENT")));
    }

    private static JwtRequestPostProcessor docente() {
        return usuario(DOCENTE, Map.of("roles", List.of("TEACHER")));
    }

    /** Token de servicio de CORE: sub "service:<nombre>" y claim service. */
    private static JwtRequestPostProcessor servicio(String nombre) {
        return usuario("service:" + nombre, Map.of("service", nombre));
    }

    private static JwtRequestPostProcessor usuario(String sub, Map<String, Object> claims) {
        return jwt().jwt(token -> {
            token.subject(sub);
            claims.forEach(token::claim);
        }).authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }
}
