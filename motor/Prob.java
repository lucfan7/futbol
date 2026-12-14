package futbol.motor;

/** Probabilidades exactas, las que muestra la interfaz tipo XCOM. */
public final class Prob {
    private Prob() {
    }

    /** Lo que suma una stat a la tirada: stat / 10. */
    public static int bonus(int stat) {
        return stat / 10;
    }

    /** P(d10 + bono >= umbral). */
    public static double supera(int bono, int umbral) {
        int ok = 0;
        for (int r = 1; r <= 10; r++) if (r + bono >= umbral) ok++;
        return ok / 10.0;
    }

    /** P(d10 + bonoAtk > d10 + bonoDef). Empate = gana el defensor. */
    public static double ganaDuelo(int bonoAtk, int bonoDef) {
        int ok = 0;
        for (int a = 1; a <= 10; a++)
            for (int d = 1; d <= 10; d++)
                if (a + bonoAtk > d + bonoDef) ok++;
        return ok / 100.0;
    }
}
