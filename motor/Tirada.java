package futbol.motor;

/**
 * Detalle de una tirada para mostrarla en el partido: dos lados enfrentados y quien gano.
 * En un pase, el lado b es la dificultad fija (dado = -1).
 */
public record Tirada(String titulo, Lado a, Lado b, boolean ganaA, String resultado) {

    /** equipo: 0 Azul, 1 Rojo, -1 neutro (dificultad). extra = ayudas o presion (puede ser negativo). */
    public record Lado(String nombre, int equipo, String stat, int dado, int bono, int extra, String extraTxt, int total) {
    }
}
