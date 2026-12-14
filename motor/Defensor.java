package futbol.motor;

/**
 * Un companero del defensor, ya ubicado al generar la situacion.
 * rol = "marca" (al receptor que esta en esa zona: tapa el pase) o "protege" (la casilla: tapa pases y avances).
 * persistente = es el defensor que marco/protegio el turno anterior.
 * num = numero de camiseta (0 = todavia sin asignar, se le da uno al ponerlo en la cancha).
 */
public record Defensor(Pos zona, String rol, boolean persistente, int num) {
    public Defensor(Pos zona, String rol, boolean persistente) {
        this(zona, rol, persistente, 0);
    }

    public Defensor conNum(int n) {
        return new Defensor(zona, rol, persistente, n);
    }
}
