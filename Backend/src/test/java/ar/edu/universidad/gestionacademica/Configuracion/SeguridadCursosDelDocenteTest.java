package ar.edu.universidad.gestionacademica.Configuracion;

import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.UsuarioServicio;
import ar.edu.universidad.gestionacademica.Controllers.DocenteCursoController;
import ar.edu.universidad.gestionacademica.Entidades.EstadoCurso;
import ar.edu.universidad.gestionacademica.Entidades.ModalidadCurso;
import ar.edu.universidad.gestionacademica.Entidades.RolDocenteCurso;
import ar.edu.universidad.gestionacademica.Entidades.TurnoCurso;
import ar.edu.universidad.gestionacademica.Modelos.CursoDelDocenteRespuestaDto;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import ar.edu.universidad.gestionacademica.Seguridad.AccesoAcademico;
import ar.edu.universidad.gestionacademica.Seguridad.ConvertidorJwtCore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static ar.edu.universidad.gestionacademica.Modelos.CursoDto.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * I-14: "Mis cursos" del Portal de Docencia en una sola consulta,
 * GET /api/v1/planificacion/docentes/{docenteId}/cursos?periodoId=. La leen la administración,
 * el propio docente (sub = docenteId) y el servicio de Docencia (claim service "teacher").
 */
@WebMvcTest(DocenteCursoController.class)
@Import({ConfiguracionSeguridad.class, ManejadorErrores.class, AccesoAcademico.class})
class SeguridadCursosDelDocenteTest {
    private static final String DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d0d0";
    private static final String OTRO_DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d1d1";
    private static final String ALUMNO = "8b0c1f6e-0000-0000-0000-00000000a1a1";
    private static final String RUTA = "/api/v1/planificacion/docentes/" + DOCENTE + "/cursos";

    @Autowired
    private MockMvc mvc;
    @MockBean
    private CursoServicio cursos;
    @MockBean
    private UsuarioServicio usuarios;
    @MockBean
    private CursoDocenteRepositorio docentes;

    @Test
    void elDocenteVeLosCursosQueDictaConSuRolYElCursoCompleto() throws Exception {
        when(cursos.listarCursosDocente(DOCENTE, 8L)).thenReturn(List.of(
                new CursoDelDocenteRespuestaDto(DOCENTE, RolDocenteCurso.TITULAR, curso())));

        mvc.perform(get(RUTA).param("periodoId", "8").with(usuario(DOCENTE, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].docenteId").value(DOCENTE))
                .andExpect(jsonPath("$[0].rol").value("TITULAR"))
                .andExpect(jsonPath("$[0].curso.id").value(42))
                .andExpect(jsonPath("$[0].curso.codigo").value("DDA2-001"))
                .andExpect(jsonPath("$[0].curso.asignatura.nombre").value("Desarrollo de Aplicaciones II"))
                .andExpect(jsonPath("$[0].curso.periodo.id").value(8));
    }

    @Test
    void elServicioDeDocenciaYLaAdministracionVenLosCursosDeCualquierDocente() throws Exception {
        mvc.perform(get(RUTA).with(servicio("teacher"))).andExpect(status().isOk());
        mvc.perform(get(RUTA).with(usuario("admin-1", "ACADEMIC_ADMIN"))).andExpect(status().isOk());
        verify(cursos, times(2)).listarCursosDocente(DOCENTE, null);
    }

    @Test
    void otroDocenteUnAlumnoUOtroServicioNoVenLosCursosDeUnDocente() throws Exception {
        mvc.perform(get(RUTA).with(usuario(OTRO_DOCENTE, "TEACHER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        // Un alumno con el mismo sub que el docenteId tampoco: hace falta el rol TEACHER.
        mvc.perform(get("/api/v1/planificacion/docentes/" + ALUMNO + "/cursos").with(usuario(ALUMNO, "STUDENT")))
                .andExpect(status().isForbidden());
        mvc.perform(get(RUTA).with(usuario(ALUMNO, "STUDENT"))).andExpect(status().isForbidden());
        mvc.perform(get(RUTA).with(servicio("backoffice"))).andExpect(status().isForbidden());
        mvc.perform(get(RUTA)).andExpect(status().isUnauthorized());
        verify(cursos, never()).listarCursosDocente(any(), any());
    }

    private static CursoAcademicoRespuestaDto curso() {
        return new CursoAcademicoRespuestaDto(42L, "DDA2-001",
                new AsignaturaResumenDto(15L, "DDA-002", "Desarrollo de Aplicaciones II"),
                new PeriodoResumenDto(8L, 2026, 2, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31)),
                2L, ModalidadCurso.PRESENCIAL, EstadoCurso.EN_CURSO, 45,
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 11, 30), TurnoCurso.TARDE,
                LocalTime.of(14, 0), LocalTime.of(18, 0), DayOfWeek.MONDAY, 4L, 30L,
                "Sede Centro", "Laboratorio 4");
    }

    private static JwtRequestPostProcessor usuario(String sub, String rol) {
        return jwt().jwt(token -> {
            token.subject(sub);
            token.claim("roles", List.of(rol));
        }).authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }

    /** Token de servicio de CORE: sub "service:<nombre>" y claim service. */
    private static JwtRequestPostProcessor servicio(String nombre) {
        return jwt().jwt(token -> {
            token.subject("service:" + nombre);
            token.claim("service", nombre);
        }).authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }
}
