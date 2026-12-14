package futbol.motor;

import java.util.Arrays;

/**
 * Un equipo: quien juega con cada camiseta y sus stats.
 * ids[n] / stats[n] son los del jugador con la camiseta n (de r.primerNumero() a r.ultimoNumero());
 * la camiseta 1 es el arquero (ver arquero / arqueroId). Un id es el de los archivos de src/futbol/data ("001").
 */
public final class Plantel {
    public final String[] ids;
    public final Stats[] stats;
    /** Habilidad pasiva de cada camiseta (la clave de data/habilidades.txt: "ancla", "metavision"), o null. */
    public final String[] pasivas;
    public final String arqueroId;
    public final Arquero arquero;
    /** Calidad de cada camiseta ("oro", "plata", "bronze"), o null. La del arquero va aparte. */
    public String[] calidades;
    public String arqueroCalidad;
    /** Habilidad de capitan del equipo (clave de data/capitanes.txt: "voz_de_mando", "muralla"), o null. */
    public String capitan;
    /** Camiseta del capitan (1 = el arquero), 0 si no hay. */
    public int capitanNum;
    /** Club y pais de cada camiseta (como en data/jugadores.txt, en minuscula), o null: para Titanes. */
    public String[] clubes, paises;
    /** Camiseta del que patea los corners (y los tiros libres, cuando haya), 0 = el que este mas cerca. */
    public int pateador;
    /**
     * Sinergias activas o en camino: "nombre|cuantos|stat|bono|tipo|id|bonos de cada escalon (5;10;20)" (bono en puntos de stat: +5 = +0,5 a la tirada;
     * tipo "club" de data/equipo.txt o "pais" de data/paises.txt).
     */
    public java.util.List<String> sinergias = java.util.List.of();
    /** Promedio de los de campo: lo usa el motor cuando defiende el equipo entero (no un jugador puntual). */
    public final Stats promedio;
    /**
     * Puesto de cada camiseta de campo en la plantilla (relativo al equipo atacando: fila 0 = la del arco rival).
     * Ahi aparece mas seguido; en las casillas vecinas un poco menos y cada fila mas lejos, menos (ver Reglas.pesoPuesto*).
     */
    public final Pos[] puestos;

    public Plantel(String[] ids, Stats[] stats, String[] pasivas, String arqueroId, Arquero arquero, Reglas r) {
        this.ids = ids;
        this.stats = stats;
        this.pasivas = pasivas;
        this.arqueroId = arqueroId;
        this.arquero = arquero;
        this.calidades = new String[ids.length];
        this.puestos = new Pos[ids.length];
        this.clubes = new String[ids.length];
        this.paises = new String[ids.length];
        for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) {
            int[] f = r.formacion[(c - r.primerNumero()) % r.formacion.length];
            puestos[c] = new Pos(f[0], f[1]);
        }
        int n = 0;
        int[] suma = new int[8];
        for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) {
            Stats s = stats[c];
            int[] v = {s.tiro(), s.regate(), s.vision(), s.defensa(), s.pase(), s.salto(), s.cabezazo(), s.pelotaParada()};
            for (int k = 0; k < v.length; k++) suma[k] += v[k];
            n++;
        }
        final int m = Math.max(n, 1);
        int[] p = Arrays.stream(suma).map(x -> Math.round((float) x / m)).toArray();
        this.promedio = new Stats(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7]);
    }

    /** Todos con el mismo valor y sin jugadores asignados (el simulador). */
    public static Plantel uniforme(Reglas r) {
        String[] ids = new String[r.ultimoNumero() + 1];
        Stats[] st = new Stats[r.ultimoNumero() + 1];
        Arrays.fill(st, Stats.todas(r.stat));
        return new Plantel(ids, st, new String[r.ultimoNumero() + 1], null, Arquero.todas(r.stat), r);
    }

    /** El de la camiseta n tiene la habilidad pasiva `clave`. */
    public boolean tiene(int n, String clave) {
        return n >= 0 && n < pasivas.length && clave.equals(pasivas[n]);
    }

    /** El de la camiseta n (1 = el arquero) es de plata o de bronce. */
    public boolean plataOBronce(int n) {
        String c = n == 1 ? arqueroCalidad : n >= 0 && n < calidades.length ? calidades[n] : null;
        return c != null && (c.equals("plata") || c.equals("bronze") || c.equals("bronce"));
    }

    /** El de la camiseta n (1 = el arquero) es de bronce. */
    public boolean bronce(int n) {
        String c = n == 1 ? arqueroCalidad : n >= 0 && n < calidades.length ? calidades[n] : null;
        return c != null && (c.equals("bronze") || c.equals("bronce"));
    }

    /** El equipo tiene capitan con la habilidad `clave`. */
    public boolean capitanEs(String clave) {
        return capitan != null && capitanNum != 0 && clave.equals(capitan);
    }

    /**
     * Peso de que el #n aparezca en z (relativa a este equipo atacando): 1 en su puesto, menos cuanto mas lejos.
     */
    public double pesoEn(int n, Pos z, Reglas r) {
        Pos p = n >= 0 && n < puestos.length ? puestos[n] : null;
        if (p == null) return 1;
        return Math.pow(r.pesoPuestoFila, Math.abs(p.fila() - z.fila())) * Math.pow(r.pesoPuestoColumna, Math.abs(p.col() - z.col()));
    }

    /** Stats del de la camiseta n (el arquero, o un numero fuera del plantel, juega con los valores base). */
    public Stats de(int n, Reglas r) {
        return n >= 0 && n < stats.length && stats[n] != null ? stats[n] : Stats.todas(r.stat);
    }
}
