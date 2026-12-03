package ar.edu.universidad.gestionacademica.Modelos;

import java.util.List;
import java.util.Map;

/** Respuestas propias de /internal/v1/** que no tienen equivalente en /api/v1. */
public final class InternoDto {
    private InternoDto() { }

    /**
     * Una página del backfill de resultados de cursada (I-03). Cada item tiene exactamente el formato
     * del {@code data} de academic.course-result.published.v1 (sin eventId ni occurredAt).
     * {@code nextCursor} es opaco y es null en la última página.
     */
    public record PaginaResultadosCursadaDto(List<Map<String, Object>> items, String nextCursor) { }
}
