package futbol.sim;

import futbol.motor.Bots;
import futbol.motor.Partido;
import futbol.motor.Reglas;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Juega miles de partidos bot vs bot y muestra estadisticas para balancear.
 * Correlo con el boton ▶ de IntelliJ. Los numeros se cambian en {@link Reglas}.
 */
public class Simulador {
    public static void main(String[] args) {
        int n = 20000;
        Reglas r = new Reglas();
        Object[][] combos = {
                {"Atacante random vs defensor random", Bots.ATK_RANDOM, Bots.DEF_RANDOM},
                {"Atacante codicioso vs defensor random", Bots.ATK_CODICIOSO, Bots.DEF_RANDOM},
                {"Atacante codicioso vs defensor lector", Bots.ATK_CODICIOSO, Bots.DEF_LECTOR},
                {"Atacante codicioso vs defensor mixto", Bots.ATK_CODICIOSO, Bots.DEF_MIXTO},
                {"Atacante goleador (puntaje) vs defensor random", Bots.ATK_GOLEADOR, Bots.DEF_RANDOM},
                {"Atacante goleador vs defensor viejo (lee/azar)", Bots.ATK_GOLEADOR, Bots.DEF_VIEJO},
                {"Atacante goleador vs defensor por peligro", Bots.ATK_GOLEADOR, Bots.DEF_PELIGRO},
                {"Rival del juego vs defensor viejo", Bots.ATK_MIXTO, Bots.DEF_VIEJO},
                {"Rival del juego vs defensor por peligro", Bots.ATK_MIXTO, Bots.DEF_PELIGRO},
        };
        for (Object[] c : combos) {
            simular((String) c[0], (Bots.Ataque) c[1], (Bots.Defensa) c[2], r, n, new Random(1));
        }
    }

    static void simular(String nombre, Bots.Ataque atk, Bots.Defensa def, Reglas r, int n, Random rnd) {
        Map<String, Integer> est = new HashMap<>();
        Map<Integer, Integer> dist = new TreeMap<>();
        for (int k = 0; k < n; k++) {
            Partido p = new Partido(r, rnd);
            p.registrar = false;
            while (!p.terminado) Bots.turno(p, atk, def);
            p.est.forEach((key, v) -> est.merge(key, v, Integer::sum));
            dist.merge(p.goles[0] + p.goles[1], 1, Integer::sum);
        }
        double N = n;
        int goles = g(est, "goles"), tiros = g(est, "tiros");
        int aPase = g(est, "acciones_PASE"), aAv = g(est, "acciones_AVANCE"), aTiro = g(est, "acciones_TIRO");
        int tot = aPase + aAv + aTiro;
        System.out.printf("%n=== %s (%d partidos, %d turnos) ===%n", nombre, n, r.turnosPartido);
        System.out.printf("Goles/partido: %.2f   Tiros/partido: %.2f   %% gol por tiro: %s%n",
                goles / N, tiros / N, pct(goles, tiros));
        System.out.printf("Cambios de posesión/partido: %.1f   Pelotas libres/partido: %.1f%n",
                g(est, "cambios_posesion") / N, g(est, "pelotas_libres") / N);
        System.out.printf("Mix de acciones: pase %s  avance %s  tiro %s%n", pct(aPase, tot), pct(aAv, tot), pct(aTiro, tot));
        System.out.printf("Pases: ok %s  cortados %s  fuera de juego %s%n", pct(g(est, "pase_ok"), aPase),
                pct(g(est, "pase_cortado"), aPase), pct(g(est, "offside"), aPase));
        System.out.printf("Duelos/partido: %.1f  ganados por atacante %s%n",
                g(est, "duelos") / N, pct(g(est, "duelos_ganados"), g(est, "duelos")));
        int dPres = g(est, "def_PRESIONAR"), dMarc = g(est, "def_MARCAR"), dProt = g(est, "def_PROTEGER"),
                dDesc = g(est, "def_DESCANSAR"), dTot = dPres + dMarc + dProt + dDesc;
        System.out.printf("Defensa: presiona %s  marca %s  protege %s  descansa %s  (cansado %s)%n", pct(dPres, dTot),
                pct(dMarc, dTot), pct(dProt, dTot), pct(dDesc, dTot), pct(g(est, "def_cansado"), dTot));
        System.out.printf("Centros/partido: %.2f  duelos aéreos %.2f  corners %.2f  goles de cabeza %.2f  arquero corta %.2f%n",
                g(est, "centros") / N, g(est, "duelos_aereos") / N, g(est, "corners") / N, g(est, "goles_cabeza") / N,
                g(est, "arquero_corta") / N);
        StringBuilder sb = new StringBuilder();
        dist.forEach((k, v) -> {
            if (v / N >= 0.01) sb.append(k).append(":").append(pct(v, n)).append("  ");
        });
        System.out.println("Partidos 0-0: " + pct(dist.getOrDefault(0, 0), n) + "   Goles totales: " + sb);
    }

    private static int g(Map<String, Integer> m, String k) {
        return m.getOrDefault(k, 0);
    }

    private static String pct(int a, int b) {
        return b == 0 ? "-" : Math.round(100.0 * a / b) + "%";
    }
}
