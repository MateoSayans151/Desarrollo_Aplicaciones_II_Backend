package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Repositorios.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** I-14: "Mis cursos" del docente desde curso_docentes, con su rol y el curso completo. */
class CursoServicioCursosDocenteTest {
    private static final String DOCENTE = "core-docente-1";

    private final CursoRepositorio cursos = mock(CursoRepositorio.class);
    private final CursoDocenteRepositorio cursoDocentes = mock(CursoDocenteRepositorio.class);
    private final InscripcionCursoRepositorio inscripciones = mock(InscripcionCursoRepositorio.class);

    private final CursoServicio servicio = new CursoServicio(cursos, mock(AsignaturaRepositorio.class),
            mock(PeriodoAcademicoRepositorio.class), mock(SedeRepositorio.class), mock(AulaRepositorio.class),
            mock(AsignacionAulaRepositorio.class), cursoDocentes, inscripciones, mock(CorrelatividadRepositorio.class),
            mock(RegularidadCursoRepositorio.class), mock(ApplicationEventPublisher.class));

    @Test
    void sinPeriodoDevuelveTodosLosCursosDelDocenteConSuRolEnElOrdenDelRepositorio() {
        CursoDocente reciente = asignacion(curso(42L, "DDA2-001", periodo(9L, 2027, 1)), RolDocenteCurso.TITULAR);
        CursoDocente anterior = asignacion(curso(31L, "DDA1-002", periodo(8L, 2026, 2)), RolDocenteCurso.AUXILIAR);
        when(cursoDocentes.findByDocenteIdOrderByCursoPeriodoAnioDescCursoPeriodoNumeroDescCursoCodigoAsc(DOCENTE))
                .thenReturn(List.of(reciente, anterior));
        when(inscripciones.countByCursoIdAndEstadoNot(42L, EstadoInscripcionCurso.BAJA)).thenReturn(30L);

        var resultado = servicio.listarCursosDocente("  " + DOCENTE + " ", null);

        assertThat(resultado).hasSize(2);
        assertThat(resultado.get(0).docenteId()).isEqualTo(DOCENTE);
        assertThat(resultado.get(0).rol()).isEqualTo(RolDocenteCurso.TITULAR);
        assertThat(resultado.get(0).curso().id()).isEqualTo(42L);
        assertThat(resultado.get(0).curso().asignatura().nombre()).isEqualTo("Asignatura DDA2-001");
        assertThat(resultado.get(0).curso().periodo().id()).isEqualTo(9L);
        assertThat(resultado.get(0).curso().inscriptosActivos()).isEqualTo(30L);
        assertThat(resultado.get(0).curso().sedeNombre()).isEqualTo("Sede Centro");
        assertThat(resultado.get(0).curso().aulaNombre()).isNull();
        assertThat(resultado.get(1).rol()).isEqualTo(RolDocenteCurso.AUXILIAR);
        assertThat(resultado.get(1).curso().id()).isEqualTo(31L);
        verify(cursoDocentes, never()).findByDocenteIdAndCursoPeriodoIdOrderByCursoCodigoAsc(anyString(), any());
    }

    @Test
    void conPeriodoFiltraPorEsePeriodoYSinCursosDevuelveListaVacia() {
        when(cursoDocentes.findByDocenteIdAndCursoPeriodoIdOrderByCursoCodigoAsc(DOCENTE, 8L)).thenReturn(List.of());

        assertThat(servicio.listarCursosDocente(DOCENTE, 8L)).isEmpty();
        verify(cursoDocentes).findByDocenteIdAndCursoPeriodoIdOrderByCursoCodigoAsc(DOCENTE, 8L);
        verify(cursoDocentes, never()).findByDocenteIdOrderByCursoPeriodoAnioDescCursoPeriodoNumeroDescCursoCodigoAsc(any());
    }

    private static CursoDocente asignacion(Curso curso, RolDocenteCurso rol) {
        return CursoDocente.builder().id(curso.getId() * 10).curso(curso).docenteId(DOCENTE).rol(rol).build();
    }

    private static Curso curso(Long id, String codigo, PeriodoAcademico periodo) {
        return Curso.builder().id(id).codigo(codigo).estado(EstadoCurso.EN_CURSO).modalidad(ModalidadCurso.PRESENCIAL)
                .asignatura(Asignatura.builder().id(id + 100).codigo(codigo.substring(0, 4))
                        .nombre("Asignatura " + codigo).build())
                .periodo(periodo).sede(Sede.builder().id(2L).nombre("Sede Centro").build())
                .cupoMaximo(45).fechaInicio(periodo.getFechaInicio()).fechaFin(periodo.getFechaFin()).build();
    }

    private static PeriodoAcademico periodo(Long id, int anio, int numero) {
        LocalDate inicio = LocalDate.of(anio, numero == 1 ? 3 : 8, 1);
        return PeriodoAcademico.builder().id(id).anio(anio).numero(numero)
                .fechaInicio(inicio).fechaFin(inicio.plusMonths(4))
                .inscripcionDesde(inicio.minusMonths(1)).inscripcionHasta(inicio.minusDays(1)).build();
    }
}
