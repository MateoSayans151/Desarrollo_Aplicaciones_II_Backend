package ar.edu.universidad.gestionacademica.Controllers;

import ar.edu.universidad.gestionacademica.BusinessLogic.CursoServicio;
import ar.edu.universidad.gestionacademica.Modelos.CursoDelDocenteRespuestaDto;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * "Mis cursos" del Portal de Docencia (I-14): los cursos que dicta un docente, sin recorrer el listado
 * completo. Lo pueden leer la administración, el propio docente (sub = docenteId) y el servicio de
 * Docencia (ver ConfiguracionSeguridad).
 */
@RestController
@RequestMapping("/api/v1/planificacion/docentes")
@RequiredArgsConstructor
public class DocenteCursoController {
    private final CursoServicio servicio;

    @GetMapping("/{docenteId}/cursos")
    public List<CursoDelDocenteRespuestaDto> listar(@PathVariable String docenteId,
                                                    @RequestParam(required = false) Long periodoId) {
        return servicio.listarCursosDocente(docenteId, periodoId);
    }
}
