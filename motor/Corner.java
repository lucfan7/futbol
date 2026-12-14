package futbol.motor;

import java.util.List;

/**
 * Un corner: el area (B1 + C1 del que ataca) vista como una grilla fina de 6 columnas x 3 filas
 * (fila 0 = area chica, 1 = punto penal, 2 = borde del area; columnas 0-2 caen en B1, 3-5 en C1, relativas al que ataca).
 * Mas milimetrico que la cancha: un defensor esta "pegado" a un atacante si esta en un punto vecino (diagonal incluida).
 *
 * @param lado       columna de la cancha (0 o 3) de la esquina desde donde se patea
 * @param atacantes  puntos de los atacantes
 * @param atkNums    sus camisetas
 * @param defensores puntos de los defensores
 * @param defNums    sus camisetas
 * @param controlado indice (en defensores) del defensor que controla el que defiende
 * @param pateador   camiseta del que patea el corner
 */
public record Corner(int lado, List<Punto> atacantes, List<Integer> atkNums, List<Punto> defensores,
                     List<Integer> defNums, int controlado, int pateador) {

    /** Un punto de la grilla fina. */
    public record Punto(int fila, int col) {
        public int distancia(Punto o) {
            return Math.max(Math.abs(fila - o.fila), Math.abs(col - o.col));
        }

        /** Casilla de la cancha (relativa al que ataca) donde cae este punto. */
        public Pos casilla() {
            return new Pos(0, col < 3 ? 1 : 2);
        }
    }

    /** Cuantos defensores estan pegados (punto vecino o el mismo) al atacante k, con los defensores en `defs`. */
    public static int pegados(Punto atk, List<Punto> defs) {
        int n = 0;
        for (Punto d : defs) if (d.distancia(atk) <= 1) n++;
        return n;
    }
}
