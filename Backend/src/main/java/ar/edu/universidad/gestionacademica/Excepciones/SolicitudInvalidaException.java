package ar.edu.universidad.gestionacademica.Excepciones;

/** Solicitud mal armada (por ejemplo, un parámetro que la ruta no acepta): 400 VALIDATION_ERROR. */
public class SolicitudInvalidaException extends RuntimeException {
    public SolicitudInvalidaException(String mensaje) {
        super(mensaje);
    }
}
