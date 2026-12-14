package futbol.motor;

/** Zona de la cancha. En el motor siempre es relativa al equipo que ataca: fila 0 = fila del arco rival. */
public record Pos(int fila, int col) {
}
