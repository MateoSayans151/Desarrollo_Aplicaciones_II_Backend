package ar.edu.universidad.gestionacademica.Seguridad;

import ar.edu.universidad.gestionacademica.Entidades.EstadoInscripcionCurso;
import ar.edu.universidad.gestionacademica.Excepciones.ReglaNegocioException;
import ar.edu.universidad.gestionacademica.Repositorios.CursoDocenteRepositorio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.stream.Collectors;

/**
 * Reglas de autorización acordadas con CORE:
 * <ul>
 *   <li>Escritura administrativa: ACADEMIC_ADMIN o academic:manage (y el ADMINISTRATIVO de la sesión local).</li>
 *   <li>STUDENT y TEACHER no traen permisos académicos: se valida que el recurso sea suyo.
 *       El alumno es el mismo {@code sub}; el docente tiene que estar asignado al curso.</li>
 *   <li>El servicio de Docencia (G2, claim {@code service} en {@code core.docencia.services}, por
 *       defecto {@code teacher}) llama por el gateway de CORE a /api/v1/**: lee catálogos, cursos,
 *       alumnos y notas, lista los cursos de un docente y carga el resultado final (I-14, I-22).
 *       Nada administrativo, ni la regularidad, ni /internal/v1/**.</li>
 *   <li>/internal/v1/** sólo admite tokens de servicio (claim {@code service}) de la lista
 *       {@code core.internal.allowed-services}: por defecto {@code backoffice} y {@code analytics}.
 *       Si la lista se configura vacía (o sólo con blancos y comas), no entra ningún servicio
 *       (fail-closed, W-15 / S-1): al arrancar se avisa con un warning.</li>
 * </ul>
 */
@Component
public class AccesoAcademico {
    static final Set<String> ADMINISTRATIVAS = Set.of(
            "ROLE_ADMINISTRATIVO", "ADMINISTRATIVO",
            "ROLE_ADMINISTRADOR", "ADMINISTRADOR",
            "ROLE_ACADEMIC_ADMIN", "ACADEMIC_ADMIN",
            "academic:manage");
    static final Set<String> ALUMNO = Set.of("STUDENT", "ROLE_STUDENT");
    static final Set<String> DOCENTE = Set.of("TEACHER", "ROLE_TEACHER");
    static final Set<EstadoInscripcionCurso> RESULTADOS_DE_SERVICIO = Set.of(EstadoInscripcionCurso.REGULAR,
            EstadoInscripcionCurso.LIBRE, EstadoInscripcionCurso.APROBADO, EstadoInscripcionCurso.DESAPROBADO);

    private static final Logger log = LoggerFactory.getLogger(AccesoAcademico.class);

    private final CursoDocenteRepositorio docentes;
    private final Set<String> serviciosPermitidos;
    private final Set<String> serviciosDocencia;

    public AccesoAcademico(CursoDocenteRepositorio docentes,
                           @Value("${core.internal.allowed-services:backoffice,analytics}") String serviciosPermitidos,
                           @Value("${core.docencia.services:teacher}") String serviciosDocencia) {
        this.docentes = docentes;
        this.serviciosPermitidos = lista(serviciosPermitidos);
        this.serviciosDocencia = lista(serviciosDocencia);
        if (this.serviciosPermitidos.isEmpty()) {
            log.warn("core.internal.allowed-services (CORE_INTERNAL_ALLOWED_SERVICES) está vacía: "
                    + "/internal/v1/** queda cerrado para todos los servicios");
        }
    }

    public AuthorizationManager<RequestAuthorizationContext> administrativo() {
        return regla((auth, ctx) -> esAdministrativo(auth));
    }

    /** Catálogos de los portales: administración, alumnos, docentes y el servicio de Docencia (I-14). */
    public AuthorizationManager<RequestAuthorizationContext> lectorOServicioDeDocencia() {
        return regla((auth, ctx) -> esLector(auth) || esServicioDeDocencia(auth));
    }

    public AuthorizationManager<RequestAuthorizationContext> administrativoOAlumno() {
        return regla((auth, ctx) -> esAdministrativo(auth) || tiene(auth, ALUMNO));
    }

    public AuthorizationManager<RequestAuthorizationContext> administrativoODocenteDelCurso() {
        return regla((auth, ctx) -> esAdministrativo(auth) || dictaElCurso(auth, ctx.getVariables().get("cursoId")));
    }

    /**
     * Datos de un curso (detalle, docentes, alumnos, notas) y resultado final de la cursada (PUT de nota
     * e inscripción, I-22): administración, el docente del curso o el servicio de Docencia (I-14).
     */
    public AuthorizationManager<RequestAuthorizationContext> administrativoDocenteDelCursoOServicioDeDocencia() {
        return regla((auth, ctx) -> esAdministrativo(auth)
                || dictaElCurso(auth, ctx.getVariables().get("cursoId"))
                || esServicioDeDocencia(auth));
    }

    public AuthorizationManager<RequestAuthorizationContext> administrativoOAlumnoPropio() {
        return regla((auth, ctx) -> esAdministrativo(auth) || esElAlumno(auth, ctx.getVariables().get("alumnoId")));
    }

    /** Nota de un alumno: administración, docente del curso, el propio alumno o el servicio de Docencia. */
    public AuthorizationManager<RequestAuthorizationContext> administrativoDocenteAlumnoPropioOServicioDeDocencia() {
        return regla((auth, ctx) -> esAdministrativo(auth)
                || esElAlumno(auth, ctx.getVariables().get("alumnoId"))
                || dictaElCurso(auth, ctx.getVariables().get("cursoId"))
                || esServicioDeDocencia(auth));
    }

    /** Cursos de un docente (I-14): administración, el propio docente ({@code sub}) o el servicio de Docencia. */
    public AuthorizationManager<RequestAuthorizationContext> administrativoDocentePropioOServicioDeDocencia() {
        return regla((auth, ctx) -> esAdministrativo(auth)
                || esElDocente(auth, ctx.getVariables().get("docenteId"))
                || esServicioDeDocencia(auth));
    }

    /** /internal/v1/**: sólo tokens de servicio de la lista. Lista vacía = ningún servicio (fail-closed, W-15). */
    public AuthorizationManager<RequestAuthorizationContext> servicioInterno() {
        return regla((auth, ctx) -> esServicioInterno(auth));
    }

    /** Para el body de una inscripción: un alumno sólo puede inscribirse a sí mismo. */
    public void validarAlumnoPropio(String alumnoId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!esAdministrativo(auth) && !esElAlumno(auth, alumnoId)) {
            throw new AccessDeniedException("Un alumno sólo puede inscribirse a sí mismo");
        }
    }

    /**
     * I-14: el servicio de Docencia sólo informa resultados de cursada. No puede dar de baja,
     * reinscribir ni volver a CURSANDO una inscripción: eso es de la administración o del alumno.
     */
    public void validarResultadoDeServicio(EstadoInscripcionCurso estado) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!esAdministrativo(auth) && esServicioDeDocencia(auth) && !RESULTADOS_DE_SERVICIO.contains(estado)) {
            throw new ReglaNegocioException("El servicio de Docencia sólo puede informar REGULAR, LIBRE, APROBADO "
                    + "o DESAPROBADO; " + estado + " lo gestiona Gestión Académica");
        }
    }

    public boolean esAdministrativo(Authentication auth) {
        return tiene(auth, ADMINISTRATIVAS);
    }

    private boolean esLector(Authentication auth) {
        return esAdministrativo(auth) || tiene(auth, ALUMNO) || tiene(auth, DOCENTE);
    }

    private boolean esElAlumno(Authentication auth, String alumnoId) {
        String sujeto = sujetoCore(auth);
        return tiene(auth, ALUMNO) && sujeto != null && sujeto.equals(alumnoId);
    }

    private boolean esElDocente(Authentication auth, String docenteId) {
        String sujeto = sujetoCore(auth);
        return tiene(auth, DOCENTE) && sujeto != null && sujeto.equals(docenteId);
    }

    private boolean dictaElCurso(Authentication auth, String cursoId) {
        String sujeto = sujetoCore(auth);
        if (!tiene(auth, DOCENTE) || sujeto == null || cursoId == null) return false;
        try {
            return docentes.existsByCursoIdAndDocenteId(Long.valueOf(cursoId), sujeto);
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /** Sólo los usuarios de CORE tienen un sub que coincide con alumnoId y docenteId. */
    private static String sujetoCore(Authentication auth) {
        return auth instanceof JwtAuthenticationToken jwt ? jwt.getToken().getSubject() : null;
    }

    /** Lista vacía = ningún servicio: no hay comodín. */
    private boolean esServicioDeDocencia(Authentication auth) {
        String servicio = servicio(auth);
        return servicio != null && serviciosDocencia.contains(servicio);
    }

    /** Lista vacía = ningún servicio: igual que Docencia, no hay comodín (W-15 / S-1). */
    private boolean esServicioInterno(Authentication auth) {
        String servicio = servicio(auth);
        return servicio != null && serviciosPermitidos.contains(servicio);
    }

    private static Set<String> lista(String valores) {
        return Arrays.stream(valores.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static String servicio(Authentication auth) {
        if (!(auth instanceof JwtAuthenticationToken jwt)) return null;
        String servicio = jwt.getToken().getClaimAsString("service");
        return servicio == null || servicio.isBlank() ? null : servicio;
    }

    private static boolean tiene(Authentication auth, Set<String> autoridades) {
        return auth != null && auth.isAuthenticated() && auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).anyMatch(autoridades::contains);
    }

    private static AuthorizationManager<RequestAuthorizationContext> regla(
            BiPredicate<Authentication, RequestAuthorizationContext> condicion) {
        return (autenticacion, contexto) -> new AuthorizationDecision(condicion.test(autenticacion.get(), contexto));
    }
}
