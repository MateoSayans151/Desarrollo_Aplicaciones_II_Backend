package ar.edu.universidad.gestionacademica.Integracion.Core;

import ar.edu.universidad.gestionacademica.Entidades.Curso;
import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Entidades.InscripcionCurso;
import ar.edu.universidad.gestionacademica.Integracion.Core.CambioResultadoCursada.Foto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso.*;
import static org.assertj.core.api.Assertions.assertThat;

/** I-03: cuándo se publica academic.course-result.published.v1. */
class CambioResultadoCursadaTest {
    private static final LocalDate AYER = LocalDate.now().minusDays(1);

    private static Foto foto(EstadoInscripcionCurso estado, String nota, LocalDate fecha) {
        return new Foto(estado, nota == null ? null : new BigDecimal(nota), fecha);
    }

    @Test
    void losEstadosConResultadoSonAprobadoDesaprobadoLibreYBaja() {
        assertThat(CambioResultadoCursada.ESTADOS_CON_RESULTADO)
                .containsExactlyInAnyOrder(APROBADO, DESAPROBADO, LIBRE, BAJA);
    }

    @Test
    void cursandoALibrePublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(CURSANDO, null, null), foto(LIBRE, null, null))).isTrue();
    }

    @Test
    void cursandoABajaPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(CURSANDO, null, null), foto(BAJA, null, null))).isTrue();
    }

    @Test
    void cursandoAAprobadoODesaprobadoPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(CURSANDO, null, null), foto(APROBADO, "8", AYER))).isTrue();
        assertThat(CambioResultadoCursada.debePublicarse(foto(CURSANDO, null, null), foto(DESAPROBADO, null, AYER))).isTrue();
    }

    @Test
    void unCambioDeNotaDentroDeAprobadoPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(APROBADO, "8", AYER), foto(APROBADO, "9", AYER))).isTrue();
    }

    @Test
    void unCambioDeFechaDeResultadoPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(APROBADO, "8", AYER.minusDays(1)), foto(APROBADO, "8", AYER)))
                .isTrue();
    }

    @Test
    void unaRectificacionQueDejaDeSerResultadoPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(APROBADO, "8", AYER), foto(REGULAR, null, null))).isTrue();
    }

    @Test
    void unaReinscripcionDesdeBajaPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(BAJA, null, null), foto(INSCRIPTO, null, null))).isTrue();
    }

    @Test
    void losAvancesSinResultadoNoPublican() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(INSCRIPTO, null, null), foto(CURSANDO, null, null))).isFalse();
        assertThat(CambioResultadoCursada.debePublicarse(foto(CURSANDO, null, null), foto(REGULAR, null, null))).isFalse();
        assertThat(CambioResultadoCursada.debePublicarse(null, foto(INSCRIPTO, null, null))).isFalse();
    }

    @Test
    void repetirElMismoCambioNoPublica() {
        assertThat(CambioResultadoCursada.debePublicarse(foto(APROBADO, "8.0", AYER), foto(APROBADO, "8.00", AYER))).isFalse();
        assertThat(CambioResultadoCursada.debePublicarse(foto(LIBRE, null, null), foto(LIBRE, null, null))).isFalse();
        assertThat(CambioResultadoCursada.debePublicarse(foto(BAJA, null, null), foto(BAJA, null, null))).isFalse();
    }

    @Test
    void detectarArmaElEventoConLaInscripcionYaModificada() {
        Curso curso = Curso.builder().id(42L).build();
        InscripcionCurso inscripcion = InscripcionCurso.builder().id(7L).curso(curso).alumnoId("alu-1")
                .estado(CURSANDO).build();
        Foto antes = Foto.de(inscripcion);
        inscripcion.setEstado(LIBRE);

        var cambio = CambioResultadoCursada.detectar(antes, inscripcion);

        assertThat(cambio).hasValueSatisfying(evento -> {
            assertThat(evento.cursoId()).isEqualTo(42L);
            assertThat(evento.alumnoId()).isEqualTo("alu-1");
            assertThat(evento.inscripcionId()).isEqualTo(7L);
            assertThat(evento.estadoAnterior()).isEqualTo(CURSANDO);
            assertThat(evento.estadoNuevo()).isEqualTo(LIBRE);
            assertThat(evento.fechaCambio()).isEqualTo(LocalDate.now());
        });
        assertThat(CambioResultadoCursada.detectar(Foto.de(inscripcion), inscripcion)).isEmpty();
    }
}
