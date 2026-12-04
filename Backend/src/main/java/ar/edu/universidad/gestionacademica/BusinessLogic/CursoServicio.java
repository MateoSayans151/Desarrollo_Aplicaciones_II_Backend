package ar.edu.universidad.gestionacademica.BusinessLogic;

import ar.edu.universidad.gestionacademica.Entidades.*;
import ar.edu.universidad.gestionacademica.Excepciones.*;
import ar.edu.universidad.gestionacademica.Integracion.Analitica.EventoResultadoPublicado;
import ar.edu.universidad.gestionacademica.Integracion.Core.CambioResultadoCursada;
import ar.edu.universidad.gestionacademica.Modelos.CursoDelDocenteRespuestaDto;
import ar.edu.universidad.gestionacademica.Modelos.EventoNotificacionDto;
import ar.edu.universidad.gestionacademica.Repositorios.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static ar.edu.universidad.gestionacademica.Modelos.CursoDto.*;

@Service
@RequiredArgsConstructor
@Transactional
public class CursoServicio {
    private static final LocalTime HORA_APERTURA = LocalTime.of(7, 0);
    private static final LocalTime HORA_INICIO_TARDE = LocalTime.of(13, 0);
    private static final LocalTime HORA_INICIO_NOCHE = LocalTime.of(18, 0);
    private static final LocalTime HORA_CIERRE = LocalTime.of(23, 0);
    private static final String CURSO_CON_TITULAR = "El curso ya tiene un docente titular";
    // Cursos que no ocupan al docente: no chocan con otro horario.
    private static final Set<EstadoCurso> CURSOS_SIN_DICTADO = Set.of(EstadoCurso.CANCELADO, EstadoCurso.FINALIZADO);
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final CursoRepositorio cursos;
    private final AsignaturaRepositorio asignaturas;
    private final PeriodoAcademicoRepositorio periodos;
    private final SedeRepositorio sedes;
    private final AulaRepositorio aulas;
    private final AsignacionAulaRepositorio asignaciones;
    private final CursoDocenteRepositorio cursoDocentes;
    private final InscripcionCursoRepositorio inscripciones;
    private final CorrelatividadRepositorio correlatividades;
    private final RegularidadCursoRepositorio regularidades;
    private final ApplicationEventPublisher eventos;

    public CursoRespuestaDto crear(CrearCursoDto dto) {
        PeriodoAcademico periodo = periodos.findById(dto.periodoId())
                .orElseThrow(() -> new RecursoNoEncontradoException("Periodo académico no encontrado"));
        if (periodo.getFechaFin().isBefore(LocalDate.now())) {
            throw new ReglaNegocioException("No se pueden crear cursos en un período académico finalizado");
        }
        validarFechas(dto.fechaInicio(), dto.fechaFin(), periodo);
        validarHorario(dto.turno(), dto.horaInicio(), dto.horaFin());
        validarOcurrencia(dto.diaSemana(), dto.fechaInicio(), dto.fechaFin());
        Aula aula = validarAula(dto.aulaId(), dto.sedeId(), dto.cupoMaximo());
        validarDisponibilidad(aula.getId(), dto.diaSemana(), periodo.getId(), dto.horaInicio(), dto.horaFin());
        validarAsignacionesPuntuales(aula.getId(), dto.diaSemana(), dto.fechaInicio(), dto.fechaFin(),
                dto.horaInicio(), dto.horaFin());
        String codigo = dto.codigo().trim();
        if (cursos.existsByPeriodoIdAndCodigo(periodo.getId(), codigo)) {
            throw new ReglaNegocioException("Ya existe un curso con ese código en el período");
        }
        Asignatura asignatura = buscarAsignatura(dto.asignaturaId());
        validarAsignaturaPlanificable(asignatura);
        Curso curso = cursos.save(Curso.builder()
                .codigo(codigo).asignatura(asignatura).periodo(periodo)
                .sede(buscarSede(dto.sedeId())).modalidad(dto.modalidad()).cupoMaximo(dto.cupoMaximo())
                .fechaInicio(dto.fechaInicio()).fechaFin(dto.fechaFin())
                .turno(dto.turno()).horaInicio(dto.horaInicio()).horaFin(dto.horaFin())
                .diaSemana(dto.diaSemana()).aula(aula).build());
        regularidades.save(RegularidadCurso.builder()
                .curso(curso).codigo(curso.getCodigo())
                .asistenciaMinima(dto.asistenciaMinima()).promedioMinimo(dto.promedioMinimo())
                .build());
        return respuesta(curso);
    }

    @Transactional(readOnly = true)
    public List<CursoRespuestaDto> listar(Long periodoId) {
        if (periodoId != null) {
            return cursos.findByPeriodoIdOrderByCodigo(periodoId).stream().map(this::respuesta).toList();
        }
        return cursos.findAll().stream()
                .sorted(Comparator.comparing(Curso::getFechaInicio).reversed().thenComparing(Curso::getCodigo))
                .map(this::respuesta).toList();
    }

    @Transactional(readOnly = true)
    public CursoDetalleAcademicoRespuestaDto detalle(Long cursoId) {
        Curso curso = buscarCurso(cursoId);
        return new CursoDetalleAcademicoRespuestaDto(respuestaAcademica(curso),
                cursoDocentes.findByCursoIdOrderById(cursoId).stream().map(this::respuesta).toList(),
                inscripciones.findByCursoIdOrderByAlumnoId(cursoId).stream().map(this::respuesta).toList());
    }

    @Transactional(readOnly = true)
    public List<CursoDocenteRespuestaDto> listarDocentes(Long cursoId) {
        buscarCurso(cursoId);
        return cursoDocentes.findByCursoIdOrderById(cursoId).stream().map(this::respuesta).toList();
    }

    @Transactional(readOnly = true)
    public List<InscripcionCursoRespuestaDto> listarAlumnos(Long cursoId) {
        buscarCurso(cursoId);
        return inscripciones.findByCursoIdOrderByAlumnoId(cursoId).stream().map(this::respuesta).toList();
    }

    @Transactional(readOnly = true)
    public List<InscripcionAlumnoRespuestaDto> listarInscripcionesAlumno(String alumnoId, Long periodoId) {
        String alumnoIdNormalizado = alumnoId.trim();
        List<InscripcionCurso> encontradas = periodoId == null
                ? inscripciones.findByAlumnoIdOrderByCursoPeriodoIdDescCursoCodigoAsc(alumnoIdNormalizado)
                : inscripciones.findByAlumnoIdAndCursoPeriodoIdOrderByCursoCodigoAsc(alumnoIdNormalizado, periodoId);
        return encontradas.stream().map(this::respuestaAlumno).toList();
    }

    /**
     * "Mis cursos" del docente (I-14): los cursos donde figura en curso_docentes, con su rol. Sin período,
     * del más reciente al más antiguo y por código; con período, sólo los de ese período por código.
     */
    @Transactional(readOnly = true)
    public List<CursoDelDocenteRespuestaDto> listarCursosDocente(String docenteId, Long periodoId) {
        String docenteIdNormalizado = docenteId.trim();
        List<CursoDocente> asignaciones = periodoId == null
                ? cursoDocentes.findByDocenteIdOrderByCursoPeriodoAnioDescCursoPeriodoNumeroDescCursoCodigoAsc(
                        docenteIdNormalizado)
                : cursoDocentes.findByDocenteIdAndCursoPeriodoIdOrderByCursoCodigoAsc(docenteIdNormalizado, periodoId);
        return asignaciones.stream().map(asignacion -> new CursoDelDocenteRespuestaDto(asignacion.getDocenteId(),
                asignacion.getRol(), respuestaAcademica(asignacion.getCurso()))).toList();
    }

    public CursoDocenteRespuestaDto asignarDocente(Long cursoId, CrearCursoDocenteDto dto) {
        Curso curso = buscarCurso(cursoId);
        validarCursoModificable(curso);
        String docenteId = dto.docenteId().trim();
        if (cursoDocentes.existsByCursoIdAndDocenteId(cursoId, docenteId)) {
            throw new ReglaNegocioException("El docente ya está asignado al curso");
        }
        if (dto.rol() == RolDocenteCurso.TITULAR && cursoDocentes.existsByCursoIdAndRol(cursoId, RolDocenteCurso.TITULAR)) {
            throw new ReglaNegocioException(CURSO_CON_TITULAR);
        }
        validarSuperposicionDocente(docenteId, curso, curso.getDiaSemana(), curso.getHoraInicio(), curso.getHoraFin());
        CursoDocente asignacion = cursoDocentes.save(CursoDocente.builder().curso(curso)
                .docenteId(docenteId).rol(dto.rol()).build());
        return respuesta(asignacion);
    }

    /**
     * Cambia el rol de un docente ya asignado. Un solo TITULAR por curso; el mismo rol responde sin cambios.
     * No revalida la superposición horaria: el horario del docente en el curso no cambia.
     */
    public CursoDocenteRespuestaDto actualizarRolDocente(Long cursoId, String docenteId, ActualizarRolDocenteDto dto) {
        CursoDocente asignacion = buscarAsignacionModificable(cursoId, docenteId);
        if (asignacion.getRol() == dto.rol()) return respuesta(asignacion);
        if (dto.rol() == RolDocenteCurso.TITULAR && cursoDocentes.existsByCursoIdAndRolAndIdNot(
                cursoId, RolDocenteCurso.TITULAR, asignacion.getId())) {
            throw new ReglaNegocioException(CURSO_CON_TITULAR);
        }
        asignacion.setRol(dto.rol());
        return respuesta(asignacion);
    }

    /**
     * Quita un docente del curso (también al único titular: el curso queda sin titular). No publica eventos:
     * los eventos futuros arman teachers[] al publicarse, con los docentes que tenga el curso en ese momento.
     */
    public void quitarDocente(Long cursoId, String docenteId) {
        cursoDocentes.delete(buscarAsignacionModificable(cursoId, docenteId));
    }

    private CursoDocente buscarAsignacionModificable(Long cursoId, String docenteId) {
        Curso curso = buscarCurso(cursoId);
        validarCursoModificable(curso);
        return cursoDocentes.findByCursoIdAndDocenteId(cursoId, docenteId.trim())
                .orElseThrow(() -> new RecursoNoEncontradoException("El docente no está asignado al curso"));
    }

    /**
     * Un docente no puede dictar dos cursos activos (ni CANCELADO ni FINALIZADO) el mismo día en horarios y
     * fechas que se cruzan. Si el curso no tiene día, horas o fechas, no hay con qué comparar. Se informa el
     * primer curso en conflicto por código.
     */
    private void validarSuperposicionDocente(String docenteId, Curso curso, DayOfWeek diaSemana,
                                             LocalTime horaInicio, LocalTime horaFin) {
        if (diaSemana == null || horaInicio == null || horaFin == null
                || curso.getFechaInicio() == null || curso.getFechaFin() == null) {
            return;
        }
        List<Curso> conflictos = cursoDocentes.findCursosEnConflictoHorario(docenteId, curso.getId(),
                CURSOS_SIN_DICTADO, diaSemana, horaInicio, horaFin, curso.getFechaInicio(), curso.getFechaFin());
        if (!conflictos.isEmpty()) {
            Curso otro = conflictos.get(0);
            throw new ReglaNegocioException("El docente " + docenteId + " ya dicta el curso " + otro.getCodigo()
                    + " el " + nombreDia(otro.getDiaSemana()) + " de " + otro.getHoraInicio().format(HORA)
                    + " a " + otro.getHoraFin().format(HORA));
        }
    }

    private static String nombreDia(DayOfWeek dia) {
        return switch (dia) {
            case MONDAY -> "Lunes";
            case TUESDAY -> "Martes";
            case WEDNESDAY -> "Miércoles";
            case THURSDAY -> "Jueves";
            case FRIDAY -> "Viernes";
            case SATURDAY -> "Sábado";
            case SUNDAY -> "Domingo";
        };
    }

    public CursoRespuestaDto actualizarEstado(Long cursoId, ActualizarEstadoCursoDto dto) {
        Curso curso = buscarCurso(cursoId);
        validarTransicionEstado(curso, dto.estado());
        curso.setEstado(dto.estado());
        return respuesta(curso);
    }

    public InscripcionCursoRespuestaDto inscribirAlumno(Long cursoId, CrearInscripcionCursoDto dto) {
        // W-51: el lock sobre la fila del curso serializa las inscripciones concurrentes al mismo curso,
        // así el conteo de cupo de abajo ve las inscripciones ya confirmadas por las transacciones previas.
        Curso curso = buscarCursoParaInscribir(cursoId);
        if (curso.getEstado() == EstadoCurso.CANCELADO) {
            throw new ReglaNegocioException("No se permiten inscripciones en un curso cancelado");
        }
        if (curso.getEstado() == EstadoCurso.FINALIZADO) {
            throw new ReglaNegocioException("No se permiten inscripciones en un curso finalizado");
        }
        validarVentanaInscripcion(curso.getPeriodo());
        String alumnoId = dto.alumnoId().trim();
        Optional<InscripcionCurso> anterior = inscripciones.findByCursoIdAndAlumnoId(cursoId, alumnoId);
        if (anterior.isPresent() && anterior.get().getEstado() != EstadoInscripcionCurso.BAJA) {
            throw new ReglaNegocioException("El alumno ya se encuentra inscripto en el curso");
        }
        Long asignaturaId = curso.getAsignatura().getId();
        if (inscripciones.existsByAlumnoIdAndCursoAsignaturaIdAndEstadoIn(alumnoId, asignaturaId,
                Set.of(EstadoInscripcionCurso.APROBADO))) {
            throw new ReglaNegocioException("El alumno ya aprobó la asignatura");
        }
        if (inscripciones.existsByAlumnoIdAndCursoPeriodoIdAndCursoAsignaturaIdAndEstadoNotIn(alumnoId,
                curso.getPeriodo().getId(), asignaturaId,
                Set.of(EstadoInscripcionCurso.BAJA, EstadoInscripcionCurso.DESAPROBADO, EstadoInscripcionCurso.LIBRE))) {
            throw new ReglaNegocioException("El alumno ya cursa la asignatura en otra comisión del período");
        }
        if (inscripciones.countByCursoIdAndEstadoNot(cursoId, EstadoInscripcionCurso.BAJA) >= curso.getCupoMaximo()) {
            throw new ReglaNegocioException("El curso alcanzó su cupo máximo");
        }
        validarCorrelatividades(alumnoId, asignaturaId);
        if (anterior.isPresent()) {
            InscripcionCurso reinscripcion = anterior.get();
            CambioResultadoCursada.Foto antes = CambioResultadoCursada.Foto.de(reinscripcion);
            reinscripcion.setEstado(EstadoInscripcionCurso.INSCRIPTO);
            reinscripcion.setFechaInscripcion(LocalDate.now());
            reinscripcion.setNotaFinal(null);
            reinscripcion.setFechaResultado(null);
            // BAJA→INSCRIPTO: Analítica tiene que dejar de contar la baja (I-03).
            publicarCambioResultado(antes, reinscripcion);
            return respuesta(reinscripcion);
        }
        // Una inscripción nueva (INSCRIPTO) no es un resultado: no publica academic.course-result.published.v1.
        InscripcionCurso inscripcion = inscripciones.save(InscripcionCurso.builder().curso(curso)
                .alumnoId(alumnoId).fechaInscripcion(LocalDate.now()).build());
        return respuesta(inscripcion);
    }

    public InscripcionCursoRespuestaDto actualizarInscripcion(Long cursoId, String alumnoId,
                                                                ActualizarInscripcionCursoDto dto) {
        InscripcionCurso inscripcion = buscarInscripcion(cursoId, alumnoId);
        validarResultadoFinal(dto);
        validarEstadoInscripcion(inscripcion, dto);
        LocalDate fecha = fechaResultado(inscripcion, dto);
        CambioResultadoCursada.Foto antes = CambioResultadoCursada.Foto.de(inscripcion);
        // Idempotente para los reintentos del push de actas (M2): sin cambios no se republica el resultado.
        boolean cambio = dto.estado() != inscripcion.getEstado()
                || !mismaNota(dto.notaFinal(), inscripcion.getNotaFinal())
                || !Objects.equals(fecha, inscripcion.getFechaResultado());
        inscripcion.setEstado(dto.estado());
        inscripcion.setNotaFinal(dto.notaFinal());
        inscripcion.setFechaResultado(fecha);
        if (cambio && esResultadoPublicado(inscripcion)) {
            eventos.publishEvent(new EventoResultadoPublicado(eventoResultado(inscripcion)));
        }
        publicarCambioResultado(antes, inscripcion);
        return respuesta(inscripcion);
    }

    @Transactional(readOnly = true)
    public List<NotaFinalCursoRespuestaDto> listarNotas(Long cursoId) {
        buscarCurso(cursoId);
        return inscripciones.findByCursoIdOrderByAlumnoId(cursoId).stream().map(this::respuestaNota).toList();
    }

    @Transactional(readOnly = true)
    public NotaFinalCursoRespuestaDto consultarNota(Long cursoId, String alumnoId) {
        return respuestaNota(buscarInscripcion(cursoId, alumnoId));
    }

    public NotaFinalCursoRespuestaDto cargarNota(Long cursoId, String alumnoId, CargarNotaFinalDto dto) {
        if (dto.estado() != EstadoInscripcionCurso.APROBADO
                && dto.estado() != EstadoInscripcionCurso.DESAPROBADO) {
            throw new ReglaNegocioException("La nota final requiere estado APROBADO o DESAPROBADO");
        }
        InscripcionCurso inscripcion = buscarInscripcion(cursoId, alumnoId);
        if (inscripcion.getEstado() == EstadoInscripcionCurso.BAJA) {
            throw new ReglaNegocioException("No se puede cargar una nota final a una inscripción dada de baja");
        }
        if (inscripcion.getCurso().getEstado() == EstadoCurso.CANCELADO) {
            throw new ReglaNegocioException("No se pueden cargar notas en un curso cancelado");
        }
        LocalDate fecha = dto.fechaResultado() == null ? LocalDate.now() : dto.fechaResultado();
        validarFechaResultado(fecha);
        CambioResultadoCursada.Foto antes = CambioResultadoCursada.Foto.de(inscripcion);
        boolean cambio = inscripcion.getNotaFinal() == null
                || dto.notaFinal().compareTo(inscripcion.getNotaFinal()) != 0
                || dto.estado() != inscripcion.getEstado()
                || !fecha.equals(inscripcion.getFechaResultado());
        inscripcion.setNotaFinal(dto.notaFinal());
        inscripcion.setEstado(dto.estado());
        inscripcion.setFechaResultado(fecha);
        if (cambio) {
            eventos.publishEvent(new EventoResultadoPublicado(eventoResultado(inscripcion)));
        }
        publicarCambioResultado(antes, inscripcion);
        return respuestaNota(inscripcion);
    }

    private InscripcionCurso buscarInscripcion(Long cursoId, String alumnoId) {
        return inscripciones.findByCursoIdAndAlumnoId(cursoId, alumnoId.trim())
                .orElseThrow(() -> new RecursoNoEncontradoException("Inscripción no encontrada"));
    }

    /**
     * academic.course-result.published.v1 (I-03): un evento por inscripción cuando cambió estado, nota o
     * fecha y el estado anterior o el nuevo es un resultado (ver {@link CambioResultadoCursada#debePublicarse}).
     * Independiente de {@link EventoResultadoPublicado}, que sigue igual para el canal legado de Analítica.
     */
    private void publicarCambioResultado(CambioResultadoCursada.Foto antes, InscripcionCurso inscripcion) {
        CambioResultadoCursada.detectar(antes, inscripcion).ifPresent(cambio -> eventos.publishEvent(cambio));
    }

    private NotaFinalCursoRespuestaDto respuestaNota(InscripcionCurso inscripcion) {
        return new NotaFinalCursoRespuestaDto(inscripcion.getAlumnoId(), inscripcion.getNotaFinal(),
                inscripcion.getEstado(), inscripcion.getFechaResultado());
    }

    public CursoRespuestaDto actualizarHorario(Long cursoId, ActualizarHorarioCursoDto dto) {
        Curso curso = buscarCurso(cursoId);
        validarCursoModificable(curso);
        validarHorario(curso.getTurno(), dto.horaInicio(), dto.horaFin());
        validarOcurrencia(dto.diaSemana(), curso.getFechaInicio(), curso.getFechaFin());
        Aula aula = validarAula(dto.aulaId(), curso.getSede().getId(), curso.getCupoMaximo());
        if (cursos.existsByAulaIdAndDiaSemanaAndPeriodoIdAndEstadoNotAndHoraInicioLessThanAndHoraFinGreaterThanAndIdNot(
                aula.getId(), dto.diaSemana(), curso.getPeriodo().getId(), EstadoCurso.CANCELADO,
                dto.horaFin(), dto.horaInicio(), cursoId)) {
            throw new ReglaNegocioException("El aula ya está ocupada en ese horario durante el período del curso");
        }
        validarAsignacionesPuntuales(aula.getId(), dto.diaSemana(), curso.getFechaInicio(), curso.getFechaFin(),
                dto.horaInicio(), dto.horaFin());
        // El nuevo horario no puede chocar con otro curso de alguno de los docentes ya asignados.
        for (CursoDocente asignacion : cursoDocentes.findByCursoIdOrderById(cursoId)) {
            validarSuperposicionDocente(asignacion.getDocenteId(), curso, dto.diaSemana(), dto.horaInicio(),
                    dto.horaFin());
        }
        curso.setAula(aula);
        curso.setDiaSemana(dto.diaSemana());
        curso.setHoraInicio(dto.horaInicio());
        curso.setHoraFin(dto.horaFin());
        return respuesta(curso);
    }

    private Aula validarAula(Long aulaId, Long sedeId, int cupoMaximo) {
        Aula aula = aulas.findById(aulaId).orElseThrow(() -> new RecursoNoEncontradoException("Aula no encontrada"));
        if (aula.getTipo() != TipoUbicacion.AULA) {
            throw new ReglaNegocioException("Solo se pueden asignar ubicaciones de tipo AULA a un curso");
        }
        PlanificacionServicio.validarAulaDisponible(aula);
        if (!aula.getSede().getId().equals(sedeId)) {
            throw new ReglaNegocioException("El aula debe pertenecer a la sede del curso");
        }
        if (cupoMaximo > aula.getCapacidadMaxima()) {
            throw new ReglaNegocioException("El cupo del curso supera la capacidad del aula");
        }
        return aula;
    }

    private void validarDisponibilidad(Long aulaId, DayOfWeek diaSemana, Long periodoId,
                                       LocalTime horaInicio, LocalTime horaFin) {
        if (cursos.existsByAulaIdAndDiaSemanaAndPeriodoIdAndEstadoNotAndHoraInicioLessThanAndHoraFinGreaterThan(
                aulaId, diaSemana, periodoId, EstadoCurso.CANCELADO, horaFin, horaInicio)) {
            throw new ReglaNegocioException("El aula ya está ocupada en ese horario durante el período del curso");
        }
    }

    private void validarAsignacionesPuntuales(Long aulaId, DayOfWeek diaSemana,
                                               LocalDate fechaInicio, LocalDate fechaFin,
                                               LocalTime horaInicio, LocalTime horaFin) {
        boolean existeConflicto = asignaciones.findConflictosConCurso(
                        aulaId, fechaInicio, fechaFin, horaInicio, horaFin).stream()
                .anyMatch(asignacion -> asignacion.getFecha().getDayOfWeek() == diaSemana);
        if (existeConflicto) {
            throw new ReglaNegocioException("El aula tiene una asignación puntual en ese horario durante el curso");
        }
    }

    private void validarHorario(TurnoCurso turno, LocalTime horaInicio, LocalTime horaFin) {
        if (!horaFin.isAfter(horaInicio)) {
            throw new ReglaNegocioException("La hora de fin debe ser posterior a la de inicio");
        }
        if (horaInicio.isBefore(HORA_APERTURA) || horaFin.isAfter(HORA_CIERRE)) {
            throw new ReglaNegocioException("El horario del curso debe estar entre las 07:00 y las 23:00");
        }
        if (turno == null) return;
        boolean coincide = switch (turno) {
            case MAÑANA -> horaInicio.isBefore(HORA_INICIO_TARDE);
            case TARDE -> !horaInicio.isBefore(HORA_INICIO_TARDE) && horaInicio.isBefore(HORA_INICIO_NOCHE);
            case NOCHE -> !horaInicio.isBefore(HORA_INICIO_NOCHE);
        };
        if (!coincide) {
            throw new ReglaNegocioException("La hora de inicio no corresponde al turno " + turno
                    + " (mañana: 07 a 13, tarde: 13 a 18, noche: desde las 18)");
        }
    }

    /**
     * El día de cursada tiene que ser de lunes a sábado (la universidad no dicta los domingos y
     * el Portal de Alumnos sólo admite MONDAY..SATURDAY: un curso en domingo invalida su oferta)
     * y tiene que ocurrir al menos una vez entre las fechas del curso. Lo usan crear y actualizarHorario.
     */
    private void validarOcurrencia(DayOfWeek diaSemana, LocalDate fechaInicio, LocalDate fechaFin) {
        validarDiaHabilDeCursada(diaSemana);
        if (fechaInicio.with(TemporalAdjusters.nextOrSame(diaSemana)).isAfter(fechaFin)) {
            throw new ReglaNegocioException("El día de cursada no ocurre entre las fechas del curso");
        }
    }

    private static void validarDiaHabilDeCursada(DayOfWeek diaSemana) {
        if (diaSemana == DayOfWeek.SUNDAY) {
            throw new ReglaNegocioException("Los cursos se dictan de lunes a sábado: el día de cursada no puede ser domingo");
        }
    }

    private void validarCursoModificable(Curso curso) {
        if (curso.getEstado() == EstadoCurso.FINALIZADO || curso.getEstado() == EstadoCurso.CANCELADO) {
            throw new ReglaNegocioException("Un curso finalizado o cancelado no se puede modificar");
        }
    }

    private void validarTransicionEstado(Curso curso, EstadoCurso nuevo) {
        EstadoCurso actual = curso.getEstado();
        if (actual == nuevo) return;
        boolean permitida = switch (actual) {
            case PLANIFICADO -> nuevo == EstadoCurso.EN_CURSO || nuevo == EstadoCurso.CANCELADO;
            case EN_CURSO -> nuevo == EstadoCurso.FINALIZADO || nuevo == EstadoCurso.CANCELADO;
            case FINALIZADO, CANCELADO -> false;
        };
        if (!permitida) {
            throw new ReglaNegocioException("Un curso no puede pasar de " + actual + " a " + nuevo);
        }
        if (nuevo == EstadoCurso.EN_CURSO && LocalDate.now().isBefore(curso.getFechaInicio())) {
            throw new ReglaNegocioException("Un curso no puede comenzar antes de su fecha de inicio");
        }
    }

    /** Un plan en borrador o una carrera inactiva todavía no pueden ocupar aulas ni abrir comisiones. */
    static void validarAsignaturaPlanificable(Asignatura asignatura) {
        PlanEstudio plan = asignatura.getPlan();
        if (plan.getEstado() != EstadoPlanEstudio.ACTIVO) {
            throw new ReglaNegocioException("La asignatura pertenece a un plan de estudio que todavía no está activo");
        }
        if (plan.getCarrera().getEstado() == EstadoAcademico.INACTIVA) {
            throw new ReglaNegocioException("La asignatura pertenece a una carrera inactiva");
        }
    }

    private Curso buscarCurso(Long id) {
        return cursos.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Curso no encontrado"));
    }
    /** Igual que buscarCurso pero con lock pesimista de escritura (W-51); usar sólo donde se ocupa cupo. */
    private Curso buscarCursoParaInscribir(Long id) {
        return cursos.findByIdParaInscribir(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Curso no encontrado"));
    }
    private Asignatura buscarAsignatura(Long id) {
        return asignaturas.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Asignatura no encontrada"));
    }
    private Sede buscarSede(Long id) {
        return sedes.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("Sede no encontrada"));
    }
    private boolean esResultadoPublicado(InscripcionCurso inscripcion) {
        return esResultadoFinal(inscripcion.getEstado());
    }
    private static boolean esResultadoFinal(EstadoInscripcionCurso estado) {
        return estado == EstadoInscripcionCurso.APROBADO || estado == EstadoInscripcionCurso.DESAPROBADO;
    }
    /**
     * APROBADO exige nota; DESAPROBADO la acepta nula (cursada desaprobada sin nota numérica, p. ej. el
     * cierre de un acta de CURSADA de M2). La fecha es opcional: si falta se completa en fechaResultado.
     * El rango 0..10 de la nota lo valida el DTO.
     */
    private void validarResultadoFinal(ActualizarInscripcionCursoDto dto) {
        if (dto.estado() == EstadoInscripcionCurso.APROBADO && dto.notaFinal() == null) {
            throw new ReglaNegocioException("Un resultado APROBADO requiere nota final");
        }
        if (dto.fechaResultado() != null) validarFechaResultado(dto.fechaResultado());
    }
    /**
     * Para APROBADO/DESAPROBADO sin fecha usa la fecha actual del servidor, salvo que sea un reintento
     * del mismo resultado (mismo estado y nota): ahí conserva la fecha ya registrada.
     */
    private LocalDate fechaResultado(InscripcionCurso inscripcion, ActualizarInscripcionCursoDto dto) {
        if (dto.fechaResultado() != null || !esResultadoFinal(dto.estado())) return dto.fechaResultado();
        boolean reintento = dto.estado() == inscripcion.getEstado() && inscripcion.getFechaResultado() != null
                && mismaNota(dto.notaFinal(), inscripcion.getNotaFinal());
        return reintento ? inscripcion.getFechaResultado() : LocalDate.now();
    }
    private static boolean mismaNota(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }
    private void validarEstadoInscripcion(InscripcionCurso inscripcion, ActualizarInscripcionCursoDto dto) {
        boolean tomaBaja = dto.estado() == EstadoInscripcionCurso.BAJA;
        if (tomaBaja && dto.notaFinal() != null) {
            throw new ReglaNegocioException("Una inscripción dada de baja no puede tener nota final");
        }
        if (inscripcion.getEstado() == EstadoInscripcionCurso.BAJA && !tomaBaja) {
            throw new ReglaNegocioException("La inscripción está dada de baja; el alumno debe volver a inscribirse");
        }
    }
    private void validarFechaResultado(LocalDate fecha) {
        if (fecha.isAfter(LocalDate.now())) {
            throw new ReglaNegocioException("La fecha de resultado no puede ser futura");
        }
    }
    private EventoNotificacionDto eventoResultado(InscripcionCurso inscripcion) {
        Curso curso = inscripcion.getCurso();
        PeriodoAcademico periodo = curso.getPeriodo();
        String docente = cursoDocentes.findByCursoIdOrderById(curso.getId()).stream()
                .min(Comparator.comparingInt(asignacion -> prioridadDocente(asignacion.getRol())))
                .map(CursoDocente::getDocenteId)
                .orElse(null);
        EventoNotificacionDto.Payload payload = new EventoNotificacionDto.Payload(
                inscripcion.getAlumnoId(), curso.getId(), curso.getAsignatura().getCodigo(), curso.getCodigo(),
                docente, curso.getSede().getNombre(), periodo.getAnio() + "-" + periodo.getNumero() + "Q",
                inscripcion.getNotaFinal(), inscripcion.getEstado(),
                inscripcion.getEstado() == EstadoInscripcionCurso.APROBADO, inscripcion.getFechaResultado());
        return new EventoNotificacionDto(
                "acad-res-" + inscripcion.getAlumnoId() + "-curso-" + curso.getId(),
                "academica", "resultado.publicado", Instant.now(), payload);
    }
    private int prioridadDocente(RolDocenteCurso rol) {
        return switch (rol) {
            case TITULAR -> 0;
            case ADJUNTO -> 1;
            case AUXILIAR -> 2;
        };
    }
    private void validarFechas(LocalDate inicio, LocalDate fin, PeriodoAcademico periodo) {
        if (!fin.isAfter(inicio)) throw new ReglaNegocioException("La fecha de fin debe ser posterior a la fecha de inicio");
        if (inicio.isBefore(periodo.getFechaInicio()) || fin.isAfter(periodo.getFechaFin())) {
            throw new ReglaNegocioException("Las fechas del curso deben estar comprendidas en su período académico");
        }
    }
    private void validarVentanaInscripcion(PeriodoAcademico periodo) {
        LocalDate hoy = LocalDate.now();
        if (hoy.isBefore(periodo.getInscripcionDesde()) || hoy.isAfter(periodo.getInscripcionHasta())) {
            throw new ReglaNegocioException("La inscripcion se encuentra fuera de la ventana habilitada para el cuatrimestre");
        }
    }
    private void validarCorrelatividades(String alumnoId, Long asignaturaId) {
        for (Correlatividad correlatividad : correlatividades.findByAsignaturaId(asignaturaId)) {
            Set<EstadoInscripcionCurso> estadosValidos = correlatividad.getTipo() == Correlatividad.Tipo.REGULAR
                    ? Set.of(EstadoInscripcionCurso.REGULAR, EstadoInscripcionCurso.APROBADO)
                    : Set.of(EstadoInscripcionCurso.APROBADO);
            if (!inscripciones.existsByAlumnoIdAndCursoAsignaturaIdAndEstadoIn(alumnoId,
                    correlatividad.getCorrelativa().getId(), estadosValidos)) {
                throw new ReglaNegocioException("No se cumple la correlatividad " + correlatividad.getTipo()
                        + " requerida para la asignatura");
            }
        }
    }
    private CursoRespuestaDto respuesta(Curso c) {
        return new CursoRespuestaDto(c.getId(), c.getCodigo(), c.getAsignatura().getId(), c.getPeriodo().getId(),
                c.getSede().getId(), c.getModalidad(), c.getEstado(), c.getCupoMaximo(), c.getFechaInicio(),
                c.getFechaFin(), c.getTurno(), c.getHoraInicio(), c.getHoraFin(), c.getDiaSemana(),
                c.getAula() == null ? null : c.getAula().getId(),
                inscripciones.countByCursoIdAndEstadoNot(c.getId(), EstadoInscripcionCurso.BAJA),
                c.getSede().getNombre(), c.getAula() == null ? null : c.getAula().getNombre());
    }
    private CursoAcademicoRespuestaDto respuestaAcademica(Curso c) {
        AsignaturaResumenDto asignatura = new AsignaturaResumenDto(c.getAsignatura().getId(),
                c.getAsignatura().getCodigo(), c.getAsignatura().getNombre());
        PeriodoAcademico p = c.getPeriodo();
        PeriodoResumenDto periodo = new PeriodoResumenDto(p.getId(), p.getAnio(), p.getNumero(),
                p.getFechaInicio(), p.getFechaFin(), p.getInscripcionDesde(), p.getInscripcionHasta());
        return new CursoAcademicoRespuestaDto(c.getId(), c.getCodigo(), asignatura, periodo,
                c.getSede().getId(), c.getModalidad(), c.getEstado(), c.getCupoMaximo(),
                c.getFechaInicio(), c.getFechaFin(), c.getTurno(), c.getHoraInicio(), c.getHoraFin(),
                c.getDiaSemana(), c.getAula() == null ? null : c.getAula().getId(),
                inscripciones.countByCursoIdAndEstadoNot(c.getId(), EstadoInscripcionCurso.BAJA),
                c.getSede().getNombre(), c.getAula() == null ? null : c.getAula().getNombre());
    }
    private CursoDocenteRespuestaDto respuesta(CursoDocente cd) {
        return new CursoDocenteRespuestaDto(cd.getId(), cd.getDocenteId(), cd.getRol());
    }
    private InscripcionCursoRespuestaDto respuesta(InscripcionCurso i) {
        return new InscripcionCursoRespuestaDto(i.getId(), i.getAlumnoId(), i.getFechaInscripcion(), i.getEstado(),
                i.getNotaFinal(), i.getFechaResultado());
    }
    private InscripcionAlumnoRespuestaDto respuestaAlumno(InscripcionCurso i) {
        return new InscripcionAlumnoRespuestaDto(i.getId(), i.getAlumnoId(), i.getFechaInscripcion(), i.getEstado(),
                i.getNotaFinal(), i.getFechaResultado(), respuestaAcademica(i.getCurso()));
    }
}
