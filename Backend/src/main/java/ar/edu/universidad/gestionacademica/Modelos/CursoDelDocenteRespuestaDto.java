package ar.edu.universidad.gestionacademica.Modelos;

import ar.edu.universidad.gestionacademica.Entidades.RolDocenteCurso;

import static ar.edu.universidad.gestionacademica.Modelos.CursoDto.CursoAcademicoRespuestaDto;

/**
 * Un curso que dicta el docente ("Mis cursos" del Portal de Docencia, I-14): su rol en el curso y el
 * mismo resumen de curso, con asignatura y período anidados, que el historial del alumno.
 */
public record CursoDelDocenteRespuestaDto(String docenteId, RolDocenteCurso rol, CursoAcademicoRespuestaDto curso) { }
