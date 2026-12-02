package ar.edu.universidad.gestionacademica.Integracion.Core;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Publicación de eventos academic.* en CORE.
 *
 * @param publishEnabled      con true se registran los eventos en el outbox y se envían a CORE
 * @param url                 POST /internal/v1/events de CORE
 * @param sendInterval        cada cuánto se envían los pendientes
 * @param maxAttempts         intentos antes de dar por rechazado un evento
 * @param courseResultEnabled con true (y publishEnabled) se registra academic.course-result.published.v1.
 *                            Va aparte porque CORE rechaza un tipo que no está en su catálogo (I-03).
 */
@ConfigurationProperties(prefix = "core.events")
public record PropiedadesEventosCore(
        boolean publishEnabled,
        String url,
        Duration sendInterval,
        int maxAttempts,
        boolean courseResultEnabled) {

    public PropiedadesEventosCore {
        if (sendInterval == null) sendInterval = Duration.ofSeconds(15);
        if (maxAttempts < 1) maxAttempts = 50;
    }
}
