package futbol.motor;

/**
 * Lo que elige el defensor controlado.
 * zona: para MARCAR, la zona del jugador rival que marca; para PROTEGER, la casilla que protege
 * (cualquiera a su alcance, aunque no tenga sentido: sirve para planear el turno siguiente);
 * para DESCANSAR, la casilla donde ya esta (la protege sin moverse y recupera energia). null para PRESIONAR.
 * Coordenadas relativas al atacante, como todo el motor.
 */
public record AccionDef(Tipo tipo, Pos zona) {
    public enum Tipo { PRESIONAR, MARCAR, PROTEGER, DESCANSAR }

    public static AccionDef presionar() {
        return new AccionDef(Tipo.PRESIONAR, null);
    }

    public static AccionDef descansar(Pos donde) {
        return new AccionDef(Tipo.DESCANSAR, donde);
    }
}
