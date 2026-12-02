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
import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Excepciones.RecursoNoEncontradoException;
import ar.edu.universidad.gestionacademica.Modelos.InternoDto.ResultadoCursadaDto;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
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
                        .contentType(MediaType.APPLICATION_JSON).content("{\"alumnoId\":\"otro-alumno\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(cursos, never()).inscribirAlumno(5L, new ar.edu.universidad.gestionacademica.Modelos.CursoDto.CrearInscripcionCursoDto("otro-alumno"));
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
        when(consultas.resultadosCursada(8L, 5L)).thenReturn(List.of(new ResultadoCursadaDto(
                31L, 5L, "DDA-001", 15L, "DDA-001", "Desarrollo de Aplicaciones II", 8L, 2L, ALUMNO,
                EstadoInscripcionCurso.APROBADO, new BigDecimal("8.50"), LocalDate.of(2026, 3, 2),
                LocalDate.of(2026, 7, 10))));

        for (String ruta : RUTAS_ANALITICA) {
            mvc.perform(get(ruta).with(servicio("analytics"))).andExpect(status().isOk());
            mvc.perform(get(ruta).with(servicio("backoffice"))).andExpect(status().isOk());
        }
        mvc.perform(get("/internal/v1/resultados-cursada?periodoId=8&cursoId=5").with(servicio("analytics")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].inscripcionId").value(31))
                .andExpect(jsonPath("$[0].cursoId").value(5))
                .andExpect(jsonPath("$[0].asignaturaCodigo").value("DDA-001"))
                .andExpect(jsonPath("$[0].periodoId").value(8))
                .andExpect(jsonPath("$[0].alumnoId").value(ALUMNO))
                .andExpect(jsonPath("$[0].estado").value("APROBADO"))
                .andExpect(jsonPath("$[0].notaFinal").value(8.5))
                .andExpect(jsonPath("$[0].fechaResultado").value("2026-07-10"));
        mvc.perform(get("/internal/v1/resultados-cursada").with(servicio("analytics"))).andExpect(status().isOk());
        verify(cursos, times(2)).listar(8L);
        verify(cursos, times(2)).detalle(5L);
        verify(consultas).resultadosCursada(null, null);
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
        verify(consultas, never()).resultadosCursada(any(), any());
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
