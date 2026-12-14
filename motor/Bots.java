package futbol.motor;

import java.util.List;

/** Formas de jugar de los bots, usadas por el simulador y por el rival en el juego. */
public final class Bots {
    private Bots() {
    }

    @FunctionalInterface
    public interface Ataque {
        int elegir(Partido p);
    }

    @FunctionalInterface
    public interface Defensa {
        AccionDef elegir(Partido p);
    }

    /** Elige cualquier flecha (no centra). */
    public static final Ataque ATK_RANDOM = p -> {
        List<Integer> l = new java.util.ArrayList<>();
        for (int i = 0; i < p.sit.opciones.size(); i++) if (p.sit.opciones.get(i).tipo() != Opcion.Tipo.CENTRO) l.add(i);
        return l.get(p.rnd().nextInt(l.size()));
    };

    /** Elige la flecha con mayor % visible, desempata hacia adelante; tira si puede (no centra). */
    public static final Ataque ATK_CODICIOSO = p -> {
        Situacion s = p.sit;
        int mejor = 0;
        double vMejor = -1;
        for (int i = 0; i < s.opciones.size(); i++) {
            Opcion o = s.opciones.get(i);
            if (o.tipo() == Opcion.Tipo.CENTRO) continue;
            double pr = s.probVisible(i, p.r, p.atk(), p.def());
            double v = o.tipo() == Opcion.Tipo.TIRO ? pr * 3 : pr + 0.15 * (s.pelota.fila() - o.zona().fila());
            if (v > vMejor) {
                vMejor = v;
                mejor = i;
            }
        }
        return mejor;
    };

    // ------------------------------------------------------------------
    // Puntaje por cercania al gol
    // ------------------------------------------------------------------

    /**
     * Cuanto vale tener la pelota en z (relativa al que la tendria): la chance de gol tirando desde ahi
     * sin nadie en el medio. Donde no se puede tirar, un poquito por cuanto avanzo (para que igual quiera subir).
     */
    static double valorPosicion(Reglas r, Pos z, Stats tirador, Arquero arquero) {
        double tiro = r.puedeTirar(z)
                ? Prob.ganaDuelo(Prob.bonus(tirador.tiro()) - r.malusTiro(z), Prob.bonus(arquero.atajada()))
                : 0;
        double avance = 0.06 * (r.filas - 1 - z.fila()) / (r.filas - 1);
        return Math.max(tiro, avance);
    }

    /**
     * Puntaje de una jugada = cuanto acerca al gol.
     * Tiro: su chance de gol. Pase/avance: P(sale) x valor del destino - P(falla) x valor que le queda al rival ahi.
     */
    public static double puntaje(Partido p, int i) {
        Situacion s = p.sit;
        Opcion o = s.opciones.get(i);
        double ps = probEsperada(p, i);
        if (o.tipo() == Opcion.Tipo.TIRO) return ps;
        double gana = valorPosicion(p.r, o.zona(), p.atk(), p.arqDef());
        double pierde = valorPosicion(p.r, p.r.espejo(o.zona()), p.def(), p.arqAtk());
        // el centro gana la pelota en el aire, no limpia (despues hay que definir de cabeza): vale menos y perderla cuesta
        if (o.tipo() == Opcion.Tipo.CENTRO) return FACTOR_CENTRO * ps * gana - (1 - ps) * (pierde + COSTO_CENTRO);
        return ps * gana - (1 - ps) * pierde;
    }

    // ------------------------------------------------------------------
    // Tiro y atajada: a que zona del arco (0..5 = fila * 3 + columna, relativas al que ataca)
    // ------------------------------------------------------------------

    private static int sortear(double[] pesos, java.util.Random rnd) {
        double tot = 0;
        for (double w : pesos) tot += w;
        double x = rnd.nextDouble() * tot;
        for (int i = 0; i < pesos.length; i++) {
            x -= pesos[i];
            if (x < 0) return i;
        }
        return pesos.length - 1;
    }

    /**
     * A donde patea el bot: prefiere el cruzado, pero si un defensor lo tapa se va al recto o al medio.
     * Arriba o abajo, al azar.
     */
    public static int apuntar(Partido p) {
        Situacion s = p.sit;
        double[] w = new double[3];
        w[s.colCruzada()] = 0.55;
        w[1] = 0.20;
        w[s.colRecta()] = 0.25;
        for (int c : s.columnasTapadas(null)) w[c] *= 0.1;
        return p.rnd().nextInt(2) * 3 + sortear(w, p.rnd());
    }

    /** A donde se tira el arquero del bot: espera el cruzado, salvo que este tapado. Arriba o abajo, al azar. */
    public static int atajar(Partido p) {
        Situacion s = p.sit;
        double[] w = new double[3];
        w[s.colCruzada()] = 0.45;
        w[1] = 0.20;
        w[s.colRecta()] = 0.35;
        for (int c : s.columnasTapadas(null)) w[c] *= 0.3;
        return p.rnd().nextInt(2) * 3 + sortear(w, p.rnd());
    }

    /**
     * Centro al area del bot: a que punto de la grilla fina de la casilla `dest` (relativa al que ataca).
     * Lo mas seguido al borde del area (el arquero no sale), a veces al punto penal o al area chica.
     */
    public static Corner.Punto puntoCentro(Partido p, Pos dest) {
        int fila = sortear(new double[]{0.15, 0.30, 0.55}, p.rnd());
        int col = (dest.col() <= 1 ? 0 : 3) + p.rnd().nextInt(3);
        return new Corner.Punto(Math.min(fila, p.r.cornerFilas - 1), col);
    }

    /** Cabezazo al arco desde la casilla `desde`: prefiere el cruzado. */
    public static int apuntarCabeza(Partido p, Pos desde) {
        int cruz = desde.col() <= 1 ? 2 : 0;
        double[] w = new double[3];
        w[cruz] = 0.5;
        w[1] = 0.2;
        w[2 - cruz] = 0.3;
        return p.rnd().nextInt(2) * 3 + sortear(w, p.rnd());
    }

    public static int atajarCabeza(Partido p, Pos desde) {
        int cruz = desde.col() <= 1 ? 2 : 0;
        double[] w = new double[3];
        w[cruz] = 0.45;
        w[1] = 0.2;
        w[2 - cruz] = 0.35;
        return p.rnd().nextInt(2) * 3 + sortear(w, p.rnd());
    }

    // ------------------------------------------------------------------
    // Duelo aereo y corner
    // ------------------------------------------------------------------

    /** El que ataca en el duelo aereo: en el area cabecea al arco casi siempre; si no, la baja o la pasa hacia adelante. */
    public static Aereo.Accion aereoAtk(Partido p) {
        Aereo a = p.aereo;
        java.util.Random rnd = p.rnd();
        double x = rnd.nextDouble();
        if (a.puedeRematar(p.r) && x < 0.6) return new Aereo.Accion(Aereo.Accion.Tipo.TIRO, null, apuntarCabeza(p, a.celda()));
        if (!a.companeros().isEmpty() && x < 0.8) {
            // al compañero mas adelantado, con menos defensores
            Pos mejor = null;
            double vMejor = Double.NEGATIVE_INFINITY;
            for (Pos c : a.companeros()) {
                double v = -c.fila();
                for (Defensor d : a.defensores()) if (d.zona().equals(c)) v -= 1.5;
                if (v > vMejor) {
                    vMejor = v;
                    mejor = c;
                }
            }
            return new Aereo.Accion(Aereo.Accion.Tipo.PASE, mejor, -1);
        }
        return Aereo.Accion.de(Aereo.Accion.Tipo.CONTROL);
    }

    /** El que defiende en el duelo aereo: cerca de su arco la revienta; lejos, a veces se la pasa a un compañero. */
    public static Aereo.Accion aereoDef(Partido p) {
        Aereo a = p.aereo;
        List<Pos> mios = a.casillasDefensores();
        boolean cerca = a.celda().fila() <= 1;
        if (mios.isEmpty() || p.rnd().nextDouble() < (cerca ? 0.85 : 0.4)) return Aereo.Accion.de(Aereo.Accion.Tipo.DESPEJE);
        // al compañero mas lejos de su arco (fila mas alta para el que ataca = mas lejos del arco que defiende)
        Pos mejor = mios.get(0);
        for (Pos c : mios) if (c.fila() > mejor.fila()) mejor = c;
        return new Aereo.Accion(Aereo.Accion.Tipo.PASE, mejor, -1);
    }

    /** Corner: al compañero con menos marcas (si empatan, el del area chica). */
    public static int cornerAtk(Partido p) {
        Corner c = p.corner;
        int mejor = 0;
        double vMejor = Double.NEGATIVE_INFINITY;
        for (int k = 0; k < c.atacantes().size(); k++) {
            Corner.Punto a = c.atacantes().get(k);
            double v = -2 * Corner.pegados(a, c.defensores()) - 0.3 * a.fila() + p.rnd().nextDouble() * 0.5;
            if (v > vMejor) {
                vMejor = v;
                mejor = k;
            }
        }
        return mejor;
    }

    /** Corner, el que defiende: si hay un atacante suelto a su alcance, se le pega; si no, se queda. */
    public static Corner.Punto cornerDef(Partido p) {
        Corner c = p.corner;
        Corner.Punto yo = c.defensores().get(c.controlado());
        for (Corner.Punto a : c.atacantes()) {
            if (Corner.pegados(a, c.defensores()) > 0 || yo.distancia(a) > 2) continue;
            // un paso hacia el: el punto vecino que quede pegado
            for (int df = -1; df <= 1; df++)
                for (int dc = -1; dc <= 1; dc++) {
                    Corner.Punto q = new Corner.Punto(yo.fila() + df, yo.col() + dc);
                    if (q.fila() < 0 || q.fila() >= p.r.cornerFilas || q.col() < 0 || q.col() >= p.r.cornerCols) continue;
                    if (q.distancia(a) <= 1 && !q.equals(a)) return q;
                }
        }
        return null;
    }

    /** Juega un turno entero entre dos bots, segun la fase del partido (para el simulador). */
    public static void turno(Partido p, Ataque atk, Defensa def) {
        switch (p.fase) {
            case NORMAL -> p.resolver(atk.elegir(p), def.elegir(p));
            case AEREO -> p.resolverAereo(aereoAtk(p), aereoDef(p), -1);
            case CORNER -> p.resolverCorner(cornerAtk(p), cornerDef(p));
        }
    }

    /** Chance de que el defensor rival adivine una jugada a su alcance. */
    static final double PROB_LECTURA = 0.25;
    /** Cuanto valora el bot un centro frente a un pase (para que no centre todo el tiempo). */
    static final double FACTOR_CENTRO = 0.6, COSTO_CENTRO = 0.08;

    /**
     * Chance de la opcion i contando al defensor controlado del rival: si con su energia llega a taparla
     * (marcar/proteger esa casilla, o presionar en un avance o tiro), puede que la lea. Si no llega, es la visible.
     */
    public static double probEsperada(Partido p, int i) {
        Situacion s = p.sit;
        Opcion o = s.opciones.get(i);
        double vis = s.probVisible(i, p.r, p.atk(), p.def());
        AccionDef lectura = null;
        if (o.tipo() == Opcion.Tipo.PASE) lectura = new AccionDef(AccionDef.Tipo.MARCAR, s.zonaReceptor(i));
        else if (o.tipo() == Opcion.Tipo.AVANCE) lectura = new AccionDef(AccionDef.Tipo.PROTEGER, o.zona());
        if (lectura == null || !s.valida(s.normalizar(lectura), p.r)) lectura = AccionDef.presionar();
        if (!s.valida(lectura, p.r)) return vis; // esta muy lejos o muy cansado: no llega
        double leida = s.probSi(i, s.normalizar(lectura), p.r, p.atk(), p.def());
        return (1 - PROB_LECTURA) * vis + PROB_LECTURA * Math.min(vis, leida);
    }

    /** Elige la jugada con mejor puntaje (la que mas lo acerca al gol, pesando las chances). */
    public static final Ataque ATK_GOLEADOR = p -> {
        int mejor = 0;
        double vMejor = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < p.sit.opciones.size(); i++) {
            double v = puntaje(p, i);
            if (v > vMejor) {
                vMejor = v;
                mejor = i;
            }
        }
        return mejor;
    };

    /**
     * El rival del juego: juega por puntaje, pero a veces (25%) elige otra jugada que sea casi igual de buena,
     * para no ser 100% predecible. Si esta en el area con el arco enfrente, patea siempre.
     */
    public static final Ataque ATK_MIXTO = p -> {
        Situacion s = p.sit;
        if (p.r.enArea(s.pelota)) {
            for (int i = 0; i < s.opciones.size(); i++)
                if (s.opciones.get(i).tipo() == Opcion.Tipo.TIRO) return i;
        }
        int mejor = ATK_GOLEADOR.elegir(p);
        if (p.rnd().nextDouble() >= 0.25) return mejor;
        double vMejor = puntaje(p, mejor);
        List<Integer> parecidas = new java.util.ArrayList<>();
        for (int i = 0; i < s.opciones.size(); i++) if (puntaje(p, i) >= vMejor - 0.04) parecidas.add(i);
        return parecidas.get(p.rnd().nextInt(parecidas.size()));
    };

    /** Presionar, marcar o proteger al azar. Protege casi siempre una casilla con sentido (destino de una flecha). */
    public static final Defensa DEF_RANDOM = p -> {
        Situacion s = p.sit;
        java.util.Random rnd = p.rnd();
        List<AccionDef> validas = s.accionesValidas(p.r);
        List<AccionDef> deTipo = new java.util.ArrayList<>();
        AccionDef.Tipo[] tipos = AccionDef.Tipo.values();
        AccionDef.Tipo t = tipos[rnd.nextInt(tipos.length)];
        for (AccionDef a : validas) if (a.tipo() == t) deTipo.add(a);
        if (t == AccionDef.Tipo.PROTEGER) {
            // casi siempre una casilla con sentido (destino de una flecha)
            List<AccionDef> utiles = new java.util.ArrayList<>();
            for (AccionDef a : deTipo)
                for (int i = 0; i < s.opciones.size(); i++) {
                    Opcion o = s.opciones.get(i);
                    if (o.tipo() != Opcion.Tipo.TIRO && !s.oculta[i] && o.zona().equals(a.zona())) utiles.add(a);
                }
            if (!utiles.isEmpty() && rnd.nextDouble() < 0.8) deTipo = utiles;
        }
        if (deTipo.isEmpty()) deTipo = validas;
        return deTipo.get(rnd.nextInt(deTipo.size()));
    };

    /** Adivina que el atacante va a ir a la jugada de mejor puntaje y la tapa. */
    public static final Defensa DEF_LECTOR = p -> {
        Situacion s = p.sit;
        int ie = ATK_GOLEADOR.elegir(p);
        Opcion o = s.opciones.get(ie);
        // pase: marca al receptor; tiro: se pone entre el arco y el que patea (tapa el recto);
        // avance: presiona (es lo unico donde presionar sirve). La de Metavision no la ve: descansa.
        AccionDef a;
        if (s.oculta[ie]) a = AccionDef.descansar(s.libre);
        else if (o.tipo() == Opcion.Tipo.PASE) a = new AccionDef(AccionDef.Tipo.MARCAR, s.zonaReceptor(ie));
        else if (o.tipo() == Opcion.Tipo.TIRO && s.frente() != null) a = s.normalizar(new AccionDef(AccionDef.Tipo.PROTEGER, s.frente()));
        else if (o.tipo() == Opcion.Tipo.AVANCE) a = AccionDef.presionar();
        else a = AccionDef.descansar(s.libre);
        if (s.valida(a, p.r)) return a;
        if (o.tipo() == Opcion.Tipo.AVANCE && s.valida(AccionDef.presionar(), p.r)) return AccionDef.presionar();
        return AccionDef.descansar(s.libre);
    };

    /** Version anterior del defensor del juego: mitad lee la jugada obvia, mitad al azar. */
    public static final Defensa DEF_VIEJO = p -> p.rnd().nextBoolean() ? DEF_LECTOR.elegir(p) : DEF_RANDOM.elegir(p);

    // ------------------------------------------------------------------
    // Mapa de peligro (defensa)
    // ------------------------------------------------------------------
    static final double PUNTOS_PASE = 2, PUNTOS_AVANCE = 1, PUNTOS_DEFENSOR = 2, ESCALA_GOL = 10;
    /** Lo que vale cada punto de energia, y el castigo por quedarse sin nada o moverse cansado. */
    static final double PUNTOS_ENERGIA = 0.6, PUNTOS_SECO = 0.8, PUNTOS_CANSADO = 2.5;

    /**
     * Cuan peligrosa es la casilla z para el que defiende:
     * qué tan cerca del gol queda (chance de gol tirando desde ahi, x10), +2 si hay un pase hacia ahi,
     * +1 si el de la pelota puede avanzar ahi, -2 por cada defensor que ya esta ahi.
     * Si hoy no hay pase ni avance hacia ahi, cuenta la mitad de la cercania (peligro para el turno siguiente).
     */
    public static double peligro(Partido p, Pos z) {
        return peligro(p.r, p.sit, p.atk(), p.def(), z);
    }

    /**
     * Igual que {@link #peligro(Partido, Pos)} pero sobre una situacion cualquiera (se usa tambien para ubicar
     * a los defensores al generar la situacion). Si el de la pelota puede tirar, las casillas de la linea de tiro
     * suman la mitad del peligro del tiro: pararse ahi lo tapa.
     */
    public static double peligro(Reglas r, Situacion s, Stats atk, Stats def, Pos z) {
        double pts = peligroBase(r, s, atk, def, z);
        for (int i = 0; i < s.opciones.size(); i++) {
            if (s.opciones.get(i).tipo() != Opcion.Tipo.TIRO || s.oculta[i]) continue;
            if (s.carrilTiro(r).contains(z) && s.bloqueos(null, r) < r.maxBloqueoTiro)
                pts += 0.5 * s.probVisible(i, r, atk, def) * ESCALA_GOL;
        }
        return pts;
    }

    private static double peligroBase(Reglas r, Situacion s, Stats atk, Stats def, Pos z) {
        boolean pase = false, avance = false;
        for (int i = 0; i < s.opciones.size(); i++) {
            Opcion o = s.opciones.get(i);
            if (!o.zona().equals(z) || s.oculta[i]) continue; // la de Metavision no la ve
            if (o.tipo() == Opcion.Tipo.PASE && !s.offside[i]) pase = true;
            if (o.tipo() == Opcion.Tipo.AVANCE) avance = true;
        }
        double cerca = valorPosicion(r, z, atk, s.arquero) * ESCALA_GOL;
        double pts = (pase || avance) ? cerca + (pase ? PUNTOS_PASE : 0) + (avance ? PUNTOS_AVANCE : 0) : cerca * 0.5;
        for (Defensor d : s.defensores)
            if (d.zona().equals(z) && !d.rol().equals("encima")) pts -= PUNTOS_DEFENSOR;
        return pts;
    }

    /** Cuanto sirve presionar: solo el avance mas peligroso, que pasa a ser duelo (si pasa o patea, llega tarde). */
    public static double peligroPresion(Partido p) {
        Situacion s = p.sit;
        double mejorAvance = 0;
        for (int i = 0; i < s.opciones.size(); i++) {
            Opcion o = s.opciones.get(i);
            if (o.tipo() == Opcion.Tipo.AVANCE) mejorAvance = Math.max(mejorAvance, peligro(p, o.zona()));
        }
        return mejorAvance;
    }

    /**
     * Defensa por mapa de peligro: va a la casilla mas peligrosa (o presiona si eso es lo mas peligroso).
     * Si en esa casilla solo hay un pase, marca al receptor; si tambien se puede avanzar ahi, la protege.
     * A veces (20%) elige la segunda mejor, para no ser 100% predecible.
     */
    public static final Defensa DEF_PELIGRO = p -> {
        Situacion s = p.sit;
        Reglas r = p.r;
        List<AccionDef> acciones = new java.util.ArrayList<>();
        List<Double> puntos = new java.util.ArrayList<>();
        // solo lo que le alcanza la energia; cada punto que gasta le resta, y quedarse seco o moverse cansado, mas
        java.util.function.BiConsumer<AccionDef, Double> agregar = (a, pts) -> {
            if (!s.valida(a, r)) return;
            int costo = s.costo(a);
            double v = pts - PUNTOS_ENERGIA * costo;
            if (s.cansado(a)) v -= PUNTOS_CANSADO; // rinde menos: solo vale la pena si es muy peligroso
            else if (costo > 0 && s.libreEnergia - costo <= 0) v -= PUNTOS_SECO;
            if (a.tipo() == AccionDef.Tipo.DESCANSAR)
                v += PUNTOS_ENERGIA * r.energiaDescanso * (s.libreEnergia < r.energiaMax - 1 ? 1.5 : 0.5);
            acciones.add(a);
            puntos.add(v);
        };
        agregar.accept(AccionDef.presionar(), peligroPresion(p));
        agregar.accept(AccionDef.descansar(s.libre), peligro(p, s.libre));
        List<Pos> receptores = s.receptores();
        for (int f = 0; f < r.filas; f++)
            for (int c = 0; c < r.columnas; c++) {
                Pos z = new Pos(f, c);
                if (z.equals(s.pelota) || z.equals(s.libre)) continue;
                boolean hayAvance = false;
                for (Opcion o : s.opciones) if (o.tipo() == Opcion.Tipo.AVANCE && o.zona().equals(z)) hayAvance = true;
                AccionDef.Tipo t = receptores.contains(z) && !hayAvance ? AccionDef.Tipo.MARCAR : AccionDef.Tipo.PROTEGER;
                agregar.accept(new AccionDef(t, z), peligro(p, z));
            }
        int mejor = 0, segundo = -1;
        for (int i = 1; i < acciones.size(); i++) {
            if (puntos.get(i) > puntos.get(mejor)) {
                segundo = mejor;
                mejor = i;
            } else if (segundo < 0 || puntos.get(i) > puntos.get(segundo)) {
                segundo = i;
            }
        }
        return segundo >= 0 && p.rnd().nextDouble() < 0.2 ? acciones.get(segundo) : acciones.get(mejor);
    };

    /** El defensor del juego. */
    public static final Defensa DEF_MIXTO = DEF_PELIGRO;
}
