package ar.edu.universidad.gestionacademica.Configuracion;

import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.BusinessLogic.UsuarioServicio;
import ar.edu.universidad.gestionacademica.Controllers.CursoController;
import ar.edu.universidad.gestionacademica.Controllers.InscripcionAlumnoController;
import ar.edu.universidad.gestionacademica.Entidades.EstadoCurso;
import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.ModalidadCurso;
import ar.edu.universidad.gestionacademica.Entidades.TurnoCurso;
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

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static ar.edu.universidad.gestionacademica.Modelos.CursoDto.*;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * I-22: Gestión Académica es la fuente de verdad del resultado oficial de la cursada
 * (estado, notaFinal y fechaResultado de la inscripción). El Portal de Alumnos lo lee con el JWT
 * del alumno por el gateway; el alumno ve sólo lo suyo y no puede modificarlo.
 */
@WebMvcTest({CursoController.class, InscripcionAlumnoController.class})
@Import({ConfiguracionSeguridad.class, ManejadorErrores.class, AccesoAcademico.class})
class SeguridadNotaFinalAlumnoTest {
    private static final String ALUMNO = "8b0c1f6e-0000-0000-0000-00000000a1a1";
    private static final String OTRO_ALUMNO = "8b0c1f6e-0000-0000-0000-00000000b2b2";
    private static final String DOCENTE = "8b0c1f6e-0000-0000-0000-00000000d0d0";
    private static final LocalDate FECHA_RESULTADO = LocalDate.of(2026, 12, 1);

    @Autowired
    private MockMvc mvc;
    @MockBean
    private CursoServicio cursos;
    @MockBean
    private UsuarioServicio usuarios;
    @MockBean
    private CursoDocenteRepositorio docentes;

    @Test
    void unAlumnoLeeSuNotaFinalConEstadoYFechaDeResultado() throws Exception {
        when(cursos.consultarNota(42L, ALUMNO)).thenReturn(new NotaFinalCursoRespuestaDto(
                ALUMNO, new BigDecimal("8.00"), EstadoInscripcionCurso.APROBADO, FECHA_RESULTADO));

        mvc.perform(get("/api/v1/planificacion/cursos/42/notas/" + ALUMNO).with(alumno(ALUMNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alumnoId").value(ALUMNO))
                .andExpect(jsonPath("$.estado").value("APROBADO"))
                .andExpect(jsonPath("$.fechaResultado").value("2026-12-01"))
                .andExpect(content().string(containsString("\"notaFinal\":8.00")));
    }

    @Test
    void unAlumnoNoLeeLaNotaDeOtroAlumno() throws Exception {
        mvc.perform(get("/api/v1/planificacion/cursos/42/notas/" + OTRO_ALUMNO).with(alumno(ALUMNO)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(cursos, never()).consultarNota(any(), any());
    }

    @Test
    void unAlumnoVeSuHistorialConLaNotaFinalDeCadaCursada() throws Exception {
        when(cursos.listarInscripcionesAlumno(ALUMNO, null)).thenReturn(List.of(new InscripcionAlumnoRespuestaDto(
                71L, ALUMNO, LocalDate.of(2026, 7, 15), EstadoInscripcionCurso.APROBADO,
                new BigDecimal("8.00"), FECHA_RESULTADO, curso())));

        mvc.perform(get("/api/v1/planificacion/alumnos/" + ALUMNO + "/inscripciones").with(alumno(ALUMNO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].alumnoId").value(ALUMNO))
                .andExpect(jsonPath("$[0].estado").value("APROBADO"))
                .andExpect(jsonPath("$[0].fechaResultado").value("2026-12-01"))
                .andExpect(jsonPath("$[0].curso.id").value(42))
                .andExpect(jsonPath("$[0].curso.asignatura.codigo").value("DDA-002"))
                .andExpect(content().string(containsString("\"notaFinal\":8.00")));
    }

    @Test
    void unAlumnoNoVeElHistorialDeOtroAlumno() throws Exception {
        mvc.perform(get("/api/v1/planificacion/alumnos/" + OTRO_ALUMNO + "/inscripciones").with(alumno(ALUMNO)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        verify(cursos, never()).listarInscripcionesAlumno(any(), any());
    }

    @Test
    void unAlumnoNoPuedeCargarNiCambiarSuPropioResultado() throws Exception {
        mvc.perform(put("/api/v1/planificacion/cursos/42/notas/" + ALUMNO).with(alumno(ALUMNO))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"notaFinal\":10,\"estado\":\"APROBADO\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/planificacion/cursos/42/inscripciones/" + ALUMNO).with(alumno(ALUMNO))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"APROBADO\",\"notaFinal\":10,\"fechaResultado\":\"2026-12-01\"}"))
                .andExpect(status().isForbidden());
        verify(cursos, never()).cargarNota(any(), any(), any());
        verify(cursos, never()).actualizarInscripcion(any(), any(), any());
    }

    @Test
    void elDocenteDelCursoLeeLaMismaNotaQueElAlumno() throws Exception {
        when(docentes.existsByCursoIdAndDocenteId(42L, DOCENTE)).thenReturn(true);
        when(cursos.consultarNota(42L, ALUMNO)).thenReturn(new NotaFinalCursoRespuestaDto(
                ALUMNO, new BigDecimal("8.00"), EstadoInscripcionCurso.APROBADO, FECHA_RESULTADO));

        mvc.perform(get("/api/v1/planificacion/cursos/42/notas/" + ALUMNO)
                        .with(usuario(DOCENTE, Map.of("roles", List.of("TEACHER")))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"notaFinal\":8.00")));
        mvc.perform(get("/api/v1/planificacion/cursos/43/notas/" + ALUMNO)
                        .with(usuario(DOCENTE, Map.of("roles", List.of("TEACHER")))))
                .andExpect(status().isForbidden());
    }

    private static CursoAcademicoRespuestaDto curso() {
        return new CursoAcademicoRespuestaDto(42L, "DDA2-001",
                new AsignaturaResumenDto(15L, "DDA-002", "Desarrollo de Aplicaciones II"),
                new PeriodoResumenDto(8L, 2026, 2, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 7, 1), LocalDate.of(2026, 7, 31)),
                2L, ModalidadCurso.PRESENCIAL, EstadoCurso.FINALIZADO, 45,
                LocalDate.of(2026, 8, 10), LocalDate.of(2026, 11, 30), TurnoCurso.TARDE,
                LocalTime.of(14, 0), LocalTime.of(18, 0), DayOfWeek.MONDAY, 4L, 30L,
                "Sede Centro", "Laboratorio 4");
    }

    private static JwtRequestPostProcessor alumno(String sub) {
        return usuario(sub, Map.of("roles", List.of("STUDENT")));
    }

    private static JwtRequestPostProcessor usuario(String sub, Map<String, Object> claims) {
        return jwt().jwt(token -> {
            token.subject(sub);
            claims.forEach(token::claim);
        }).authorities(token -> new ConvertidorJwtCore().convert(token).getAuthorities());
    }
}
