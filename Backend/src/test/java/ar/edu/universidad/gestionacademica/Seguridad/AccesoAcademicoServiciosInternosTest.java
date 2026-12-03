package ar.edu.universidad.gestionacademica.Seguridad;

import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** W-15 (S-1 de G8): el allowlist de /internal/v1/** es fail-closed. */
class AccesoAcademicoServiciosInternosTest {

    @Test
    void conLaListaPorDefectoSoloEntranBackofficeYAnalytics() {
        AccesoAcademico acceso = acceso("backoffice,analytics");
        assertThat(permite(acceso, servicio("backoffice"))).isTrue();
        assertThat(permite(acceso, servicio("analytics"))).isTrue();
        assertThat(permite(acceso, servicio("otro"))).isFalse();
        assertThat(permite(acceso, servicio("teacher"))).isFalse();
        assertThat(permite(acceso, servicio("backoffice-service"))).isFalse();
    }

    @Test
    void conLaListaVaciaOSoloBlancosYComasNoEntraNingunServicio() {
        for (String vacia : List.of("", "   ", ",", " , ,, ")) {
            AccesoAcademico acceso = acceso(vacia);
            for (String nombre : List.of("backoffice", "analytics", "teacher", "otro")) {
                assertThat(permite(acceso, servicio(nombre)))
                        .as("lista '%s' con service=%s", vacia, nombre).isFalse();
            }
        }
    }

    @Test
    void sinClaimServiceNoEntraNiConLaListaCargada() {
        AccesoAcademico acceso = acceso("backoffice,analytics");
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject("usuario-1").build();
        assertThat(permite(acceso, new JwtAuthenticationToken(jwt, List.of()))).isFalse();
        assertThat(permite(acceso, servicio(" "))).isFalse();
        assertThat(permite(acceso, null)).isFalse();
    }

    private static AccesoAcademico acceso(String serviciosPermitidos) {
        return new AccesoAcademico(mock(CursoDocenteRepositorio.class), serviciosPermitidos, "teacher");
    }

    private static boolean permite(AccesoAcademico acceso, Authentication auth) {
        return acceso.servicioInterno().check(() -> auth, null).isGranted();
    }

    private static Authentication servicio(String nombre) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none")
                .subject("service:" + nombre).claim("service", nombre).build();
        return new JwtAuthenticationToken(jwt, List.of());
    }
}
