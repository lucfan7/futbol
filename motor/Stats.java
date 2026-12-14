package futbol.motor;

/**
 * Stats de los jugadores de campo. salto = juego aereo (para ganar el duelo aereo); cabezazo = lo que se hace de cabeza
 * (pase, remate, despeje); pelotaParada = el centro del corner.
 */
public record Stats(int tiro, int regate, int vision, int defensa, int pase, int salto, int cabezazo, int pelotaParada) {
    public static Stats todas(int v) {
        return new Stats(v, v, v, v, v, v, v, v);
    }

    /** Las mismas stats pero con el pase y la vision de otro (el arquero cuando saca). */
    public Stats conPaseYVision(int p, int v) {
        return new Stats(tiro, regate, v, defensa, p, salto, cabezazo, pelotaParada);
    }
}
