package ar.edu.universidad.gestionacademica.Configuracion;

import ar.edu.universidad.gestionacademica.BusinessLogic.ConsultasInternasServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.EstructuraAcademicaServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.PlanificacionServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.UsuarioServicio;
import ar.edu.universidad.gestionacademica.Controllers.InternoController;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Seguridad.AccesoAcademico;
import ar.edu.universidad.gestionacademica.Seguridad.ConvertidorJwtCore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * W-15 (S-1 de G8): si CORE_INTERNAL_ALLOWED_SERVICES queda vacía, /internal/v1/** se cierra para
 * todos los servicios (fail-closed). Antes la lista vacía dejaba entrar a cualquier token de servicio.
 */
@WebMvcTest(InternoController.class)
@Import({ConfiguracionSeguridad.class, ManejadorErrores.class, AccesoAcademico.class})
@TestPropertySource(properties = "core.internal.allowed-services=")
class SeguridadInternaSinServiciosTest {
    @Autowired
    private MockMvc mvc;
    @MockBean
    private EstructuraAcademicaServicio estructura;
    @MockBean
    private PlanificacionServicio planificacion;
    @MockBean
    private CursoServicio cursos;
    @MockBean
    private ConsultasInternasServicio consultas;
    @MockBean
    private UsuarioServicio usuarios;
    @MockBean
    private CursoDocenteRepositorio docentes;

    @Test
    void conLaListaVaciaNingunServicioEntraAInternal() throws Exception {
        for (String nombre : List.of("backoffice", "analytics", "teacher", "otro")) {
            mvc.perform(get("/internal/v1/carreras").with(servicio(nombre)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mvc.perform(get("/internal/v1/resultados-cursada?periodoId=8&cursoId=5").with(servicio(nombre)))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/internal/v1/carreras")).andExpect(status().isUnauthorized());
        verify(estructura, never()).listarCarreras();
        verify(consultas, never()).resultadosCursada(any(), any(), any(), any());
    }

    /** Token de servicio de CORE: sub "service:<nombre>" y claim service. */
    private static JwtRequestPostProcessor servicio(String nombre) {
        return jwt().jwt(token -> token.subject("service:" + nombre).claim("service", nombre))
                .authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }
}
