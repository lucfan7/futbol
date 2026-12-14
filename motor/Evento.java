package futbol.motor;

/**
 * Una linea de feedback para el jugador. tipo: eleccion, leyo, ok, mal, duelo, libre, gol, info, fin.
 * tirada: detalle de dados si el evento fue una tirada (puede ser null).
 */
public record Evento(String tipo, String texto, Tirada tirada) {
    public Evento(String tipo, String texto) {
        this(tipo, texto, null);
    }
}
