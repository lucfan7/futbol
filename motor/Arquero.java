package futbol.motor;

/**
 * Stats del arquero (arqueros.txt).
 * pase / vision: cuando saca el arquero (centra sin gastar energia).
 * posicionamiento: si sale a cortar un centro al area.
 * atajada: si detiene la pelota; reflejos: si llega cuando se tiro a otra columna.
 * retencion: si se queda con la pelota, da rebote o la manda al corner.
 */
public record Arquero(int pase, int vision, int posicionamiento, int retencion, int atajada, int reflejos) {
    public static Arquero todas(int v) {
        return new Arquero(v, v, v, v, v, v);
    }
}
