package futbol.motor;

import java.util.List;

/**
 * Duelo aereo pendiente (despues de un centro o un corner): el que ataca y el que defiende van a cabecear
 * la pelota que cae en `celda`. Todo en coordenadas relativas al que ataca.
 *
 * @param celda        donde cae la pelota
 * @param atkNum       camiseta del atacante que va
 * @param atkDesde     de donde salio
 * @param defNum       camiseta del defensor que va
 * @param defDesde     de donde salio
 * @param ventajaAtk   +2 si ya estaba en esa casilla (o si nadie lo marcaba en el corner)
 * @param ventajaDef   +2 si ya estaba en la casilla; +2 por cada compañero que lo ayuda (corner 1 vs 2)
 * @param defensores   donde quedan los demas defensores (para la jugada rapida y para cubrir el pase de cabeza)
 * @param companeros   donde quedan los demas atacantes, con su camiseta (destinos del pase de cabeza)
 * @param companerosNum camisetas de los companeros
 * @param def2Num      segundo defensor en el salto (el controlado que siguio a su marca: 2 contra 1), 0 si no hay
 */
public record Aereo(Pos celda, int atkNum, Pos atkDesde, int defNum, Pos defDesde, int ventajaAtk, int ventajaDef,
                    List<Defensor> defensores, List<Pos> companeros, List<Integer> companerosNum, int def2Num) {

    /** Lo que elige cada uno para hacer si gana el duelo. destino: para el pase de cabeza; zona: para el cabezazo al arco. */
    public record Accion(Tipo tipo, Pos destino, int zona) {
        public enum Tipo { PASE, TIRO, CONTROL, DESPEJE }

        public static Accion de(Tipo t) {
            return new Accion(t, null, -1);
        }
    }

    /** Desde aca (el area) se puede cabecear al arco. */
    public boolean puedeRematar(Reglas r) {
        return r.enArea(celda);
    }

    /** Casillas de los defensores (sin contar al que va al duelo), para el pase de cabeza del que defiende. */
    public List<Pos> casillasDefensores() {
        return defensores.stream().map(Defensor::zona).distinct().toList();
    }
}
