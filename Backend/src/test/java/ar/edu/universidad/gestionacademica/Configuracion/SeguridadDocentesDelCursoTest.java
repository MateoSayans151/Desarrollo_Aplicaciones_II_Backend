package ar.edu.universidad.gestionacademica.Configuracion;

import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.UsuarioServicio;
import ar.edu.universidad.gestionacademica.Controllers.CursoController;
import ar.edu.universidad.gestionacademica.Entidades.RolDocenteCurso;
import ar.edu.universidad.gestionacademica.Excepciones.RecursoNoEncontradoException;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Seguridad.AccesoAcademico;
import ar.edu.universidad.gestionacademica.Seguridad.ConvertidorJwtCore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static ar.edu.universidad.gestionacademica.Modelos.CursoDto.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Cambiar el rol (PUT) y quitar (DELETE) un docente de un curso: sólo la administración (ADMINISTRATIVO de
 * la sesión local, ACADEMIC_ADMIN o academic:manage). Ni el docente (aunque dicte el curso), ni el
 * servicio de Docencia, ni un alumno.
 */
@WebMvcTest(CursoController.class)
@Import({ConfiguracionSeguridad.class, ManejadorErrores.class, AccesoAcademico.class})
class SeguridadDocentesDelCursoTest {
    private static final String DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d0d0";
    private static final String ALUMNO = "8b0c1f6e-0000-0000-0000-00000000a1a1";
    private static final String RUTA = "/api/v1/planificacion/cursos/42/docentes/" + DOCENTE;
    private static final String ADJUNTO = "{\"rol\":\"ADJUNTO\"}";

    @Autowired
    private MockMvc mvc;
    @MockBean
    private CursoServicio cursos;
    @MockBean
    private UsuarioServicio usuarios;
    @MockBean
    private CursoDocenteRepositorio docentes;

    @Test
    void laAdministracionCambiaElRolYQuitaAlDocente() throws Exception {
        when(cursos.actualizarRolDocente(eq(42L), eq(DOCENTE), any()))
                .thenReturn(new CursoDocenteRespuestaDto(5L, DOCENTE, RolDocenteCurso.ADJUNTO));
        for (JwtRequestPostProcessor admin : List.of(
                usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN"))),
                usuario("admin-2", Map.of("roles", List.of("STAFF"), "permissions", List.of("academic:manage"))))) {
            mvc.perform(put(RUTA).with(admin).contentType(MediaType.APPLICATION_JSON).content(ADJUNTO))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(5))
                    .andExpect(jsonPath("$.docenteId").value(DOCENTE))
                    .andExpect(jsonPath("$.rol").value("ADJUNTO"));
            mvc.perform(delete(RUTA).with(admin)).andExpect(status().isNoContent());
        }
        verify(cursos, times(2)).actualizarRolDocente(42L, DOCENTE, new ActualizarRolDocenteDto(RolDocenteCurso.ADJUNTO));
        verify(cursos, times(2)).quitarDocente(42L, DOCENTE);
    }

    @Test
    @WithMockUser(roles = "ADMINISTRATIVO")
    void laSesionLocalAdministrativaTambien() throws Exception {
        mvc.perform(put(RUTA).contentType(MediaType.APPLICATION_JSON).content(ADJUNTO)).andExpect(status().isOk());
        mvc.perform(delete(RUTA)).andExpect(status().isNoContent());
    }

    @Test
    void niElDocenteNiElServicioDeDocenciaNiUnAlumnoCambianNiQuitanDocentes() throws Exception {
        // Aunque el docente dicte el curso: la gestión de docentes es de la administración.
        when(docentes.existsByCursoIdAndDocenteId(any(), any())).thenReturn(true);
        List<JwtRequestPostProcessor> sinPermiso = List.of(
                usuario(DOCENTE, Map.of("roles", List.of("TEACHER"))),
                usuario("service:teacher", Map.of("service", "teacher")),
                usuario(ALUMNO, Map.of("roles", List.of("STUDENT"))));
        for (JwtRequestPostProcessor quien : sinPermiso) {
            mvc.perform(put(RUTA).with(quien).contentType(MediaType.APPLICATION_JSON).content(ADJUNTO))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mvc.perform(delete(RUTA).with(quien))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(delete(RUTA)).andExpect(status().isUnauthorized());
        verify(cursos, never()).actualizarRolDocente(any(), any(), any());
        verify(cursos, never()).quitarDocente(any(), any());
    }

    @Test
    void unRolInvalidoONuloEsValidationError() throws Exception {
        JwtRequestPostProcessor admin = usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")));
        for (String cuerpo : List.of("{\"rol\":\"JEFE\"}", "{\"rol\":null}", "{}", "{\"rol\":\"\"}")) {
            mvc.perform(put(RUTA).with(admin).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verify(cursos, never()).actualizarRolDocente(any(), any(), any());
    }

    @Test
    void lasReglasDeNegocioSeTraducenA400Y404() throws Exception {
        JwtRequestPostProcessor admin = usuario("admin-1", Map.of("roles", List.of("ACADEMIC_ADMIN")));
        when(cursos.actualizarRolDocente(eq(42L), eq(DOCENTE), any()))
                .thenThrow(new ReglaNegocioException("El curso ya tiene un docente titular"));
        doThrow(new RecursoNoEncontradoException("El docente no está asignado al curso"))
                .when(cursos).quitarDocente(anyLong(), anyString());

        mvc.perform(put(RUTA).with(admin).contentType(MediaType.APPLICATION_JSON).content("{\"rol\":\"TITULAR\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"))
                .andExpect(jsonPath("$.detail").value("El curso ya tiene un docente titular"));
        mvc.perform(delete(RUTA).with(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("El docente no está asignado al curso"));
    }

    private static JwtRequestPostProcessor usuario(String sub, Map<String, Object> claims) {
        return jwt().jwt(token -> {
            token.subject(sub);
            claims.forEach(token::claim);
        }).authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }
}
