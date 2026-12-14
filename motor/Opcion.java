package futbol.motor;

/**
 * Una jugada del atacante: tiro, avance, pase o centro hacia una zona.
 * El centro es una pelota aerea a cualquier casilla: va a buscarla el mas cercano de cada equipo.
 */
public record Opcion(Tipo tipo, Pos zona) {
    public enum Tipo { TIRO, AVANCE, PASE, CENTRO }
}
