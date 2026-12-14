package futbol.motor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Estado y reglas de un partido. Equipo 0 = Azul, equipo 1 = Rojo.
 * Internamente las posiciones son relativas al equipo que ataca (fila 0 = arco rival);
 * {@link #absoluta(Pos)} las pasa a la cancha real (Azul ataca hacia la fila 0 de arriba).
 */
public final class Partido {
    private record Persistente(AccionDef.Tipo tipo, Pos zona, int num) {
    }

    public final Reglas r;
    private final Random rnd;
    /** Quien juega con cada camiseta en cada equipo, con sus stats. */
    public final Plantel[] planteles = new Plantel[2];
    public final Arquero[] arqueros = new Arquero[2];
    /** Numero de camiseta del arquero. */
    public static final int ARQUERO = 1;
    /** Claves de las habilidades pasivas (data/habilidades.txt). */
    public static final String ANCLA = "ancla", METAVISION = "metavision", CENTRAL = "central", RECUPERADOR = "recuperador",
            TORRE = "torre", LATERAL = "lateral", DUELISTA = "duelista", VUELO = "vuelo", SIGILO = "sigilo",
            ESTRELLA = "estrella", DESMARCARSE = "desmarcarse", BALLESTA = "ballesta";
    /** Habilidades de capitan (data/capitanes.txt). */
    public static final String VOZ_DE_MANDO = "voz_de_mando", MURALLA = "muralla", TITANES = "titanes",
            DOMINIO_AEREO = "dominio_aereo", GARRA = "garra", BATUTA = "batuta", HAMBRE = "hambre";
    /** Muralla: el capitan del que defiende esta en el area en la jugada que se resuelve (+1 a las atajadas). */
    private boolean murallaActiva;
    /** Indices (en las opciones que se estan armando) de los pases extra de Metavision (pases al espacio). */
    private final List<Integer> extraMeta = new ArrayList<>();
    /** Para cada pase de extraMeta: el indice del pase al pie del compañero que pica al espacio. */
    private final List<Integer> extraMetaBase = new ArrayList<>();
    /** La jugada arranca con la pelota en manos del arquero: saca con su pase y su vision, sin avanzar ni tirar. */
    public boolean saqueArquero = false;
    public final String[] nombres = {"Azul", "Rojo"};
    public final int[] goles = new int[2];
    /** Contadores globales para el simulador. */
    public final Map<String, Integer> est = new HashMap<>();
    /** Resumen por equipo para mostrar: fila -> {Azul, Rojo}. */
    public final Map<String, int[]> resumen = new LinkedHashMap<>();

    /** En que momento esta el partido: jugada normal, duelo aereo pendiente (tras un centro/corner) o corner. */
    public enum Fase { NORMAL, AEREO, CORNER }

    public Fase fase = Fase.NORMAL;
    /** Duelo aereo pendiente (fase AEREO). */
    public Aereo aereo;
    /** Corner a patear (fase CORNER). */
    public Corner corner;
    /** Columna de la esquina (relativa al que ataca) del proximo corner. */
    private int cornerLado = 0;
    /** Jugada rapida: la proxima situacion mantiene a todos donde estaban (null = se arma de nuevo). */
    private List<Defensor> rapidaDefs;
    private List<Pos> rapidaComp;
    private List<Integer> rapidaCompNum;
    /** Despues de un control aereo: +2 al regate el turno siguiente. */
    public int ventajaMover = 0;

    /** Equipo que tiene la pelota. */
    public int con;
    /** Zona de la pelota, relativa al atacante. */
    public Pos pos;
    public int turno = 0;
    public boolean terminado = false;
    public Situacion sit;
    /** Feedback del ultimo turno resuelto. */
    public List<Evento> eventos = new ArrayList<>();
    /** Si es false no arma textos (mas rapido para el simulador). */
    public boolean registrar = true;
    /** energia[equipo][numero de camiseta] de los jugadores de campo. */
    public final int[][] energia;
    /** Numero del que tiene la pelota (0 = cualquiera, se sortea al generar). */
    public int portador = 0;
    /** Cargas de Sigilo / Estrella de cada jugador: cargas[equipo][camiseta] (1 = el arquero). Arrancan llenas. */
    public final int[][] cargas;
    /** Los que estuvieron en juego este turno, por equipo: solo ellos recuperan energia al cerrarlo. */
    @SuppressWarnings("unchecked")
    private final java.util.Set<Integer>[] presentes = new java.util.Set[]{new java.util.HashSet<>(), new java.util.HashSet<>()};
    /** Turnos en juego que lleva juntando para recuperar la proxima carga. */
    private final int[][] haciaCarga;
    /** Estrella: equipo que tiene el humo activo y cuantos turnos le quedan (se corta si pierde la pelota). */
    private int humoEquipo = -1, humoTurnos = 0;
    /** Quien disparo la Estrella que esta corriendo, y si este turno su humo esta en la jugada. */
    private int estrellaDe = 0;
    private boolean humoEsteTurno;
    /** Los que entraron con Sigilo este turno (del equipo que ataca). */
    private final java.util.Set<Integer> sigiloEsteTurno = new java.util.HashSet<>();
    /** Hambre: el equipo recupero la pelota y todavia no tiro los dados (su proxima tirada lleva el bonus). */
    private final boolean[] hambre = new boolean[2];

    private Persistente persistente;
    private Integer perdioUltima;
    /** El que corrio este turno (equipo, camiseta) y por eso no recupera energia al cerrarlo; null si nadie. */
    private int[] corrio;
    /** Defensores que pasan a la proxima situacion (ver calcularArrastre). */
    private List<Defensor> arrastre = new ArrayList<>();

    /** Lo que paso en el ultimo turno, en coordenadas de la cancha, para animarlo. */
    public static final class Jugada {
        public final int atacante;
        public final Opcion.Tipo tipo;
        public final Pos desde;
        public Pos destino; // null en un tiro
        public final AccionDef.Tipo defensa;
        public final Pos defensaZona;    // null si presiono
        /** Donde arranco el defensor libre. */
        public Pos libre;
        /** Camisetas: defensor controlado, el de la pelota y el receptor (0 si no es pase). */
        public int libreNum, portadorNum, receptorNum;
        /** Energia que gasto el controlado, y si se movio cansado. */
        public int costo;
        public boolean cansado;
        /** Energia que gasto el de la pelota (tiro o centro), y si lo hizo sin la energia necesaria. */
        public int costoAtk;
        public boolean atkCansado;
        /** Tiro: zona a la que pateo, a la que se tiro el arquero (en la pantalla), columna cruzada y tapadas. */
        public int zonaTiro = -1, zonaArquero = -1, colCruzada = -1;
        public final List<Integer> tapadas = new ArrayList<>();
        /** Lo que restaba patear a cada columna del arco (en la pantalla). */
        public final int[] malusTapadas = new int[3];
        /** El controlado salio a presionar pero el de la pelota paso, pateo o centro antes de que llegue. */
        public boolean tarde;
        /** "normal", "aereo" (se resolvio un duelo aereo) o "corner" (se pateo un corner). */
        public String fase = "normal";
        /** Centro / corner / duelo aereo: quienes fueron a cabecear y de donde salieron (en la pantalla). */
        public int aereoAtkNum, aereoDefNum, aereoDef2Num;
        public Pos aereoAtkDesde, aereoDefDesde, aereoDef2Desde;
        /** Pase al espacio (Metavision): de donde salio corriendo el receptor. null si fue al pie. */
        public Pos pique;
        /** El receptor tenia Desmarcarse y se le escapo a alguien que lo iba a cortar. */
        public boolean desmarque;
        /** El receptor del pase venia con humo: "sigilo" o "estrella" (null si no). */
        public String humo;
        /** Lateral: casilla extra a la que siguio por la banda (en la pantalla), y como le fue: libre, gana, pierde, afuera. */
        public Pos lateral;
        public String lateralResultado = "";
        /** Salio el arquero a cortar el centro, y si lo agarro. */
        public boolean arqueroSale, arqueroGana;
        /** Centro al area: punto de la grilla fina adonde fue (como se ve en la pantalla), o null. */
        public int[] puntoCentro;
        /** Duelo aereo: equipo que lo gano (-1 empate), con desventaja, y lo que eligio cada uno. */
        public int aereoGana = -1;
        public boolean desventaja;
        public String accionAtk = "", accionDef = "";
        /** Corner: punto (en la grilla fina, como se ve en la pantalla) del receptor, y del defensor controlado antes/despues. */
        public int[] cornerReceptor, cornerMovio;
        /** pase_ok, pase_cortado, pase_libre, avance_libre, duelo_atk, duelo_def, gol, atajada, rebote. */
        public String resultado = "";
        /** Equipo que se quedo con la pelota libre, -1 si no hubo. */
        public int libreGana = -1;
        /** Si un pase lo corto un defensor que estaba en el camino: en que casilla. */
        public Pos corteEn;
        /** Donde cae la pelota en un rebote del arquero. */
        public Pos reboteEn;

        Jugada(int atacante, Opcion.Tipo tipo, Pos desde, Pos destino, AccionDef.Tipo defensa, Pos defensaZona) {
            this.atacante = atacante;
            this.tipo = tipo;
            this.desde = desde;
            this.destino = destino;
            this.defensa = defensa;
            this.defensaZona = defensaZona;
        }
    }

    /** Ultima jugada resuelta (null al empezar). */
    public Jugada jugada;

    /** Partido con todos los jugadores iguales (r.stat): el simulador. */
    public Partido(Reglas r, Random rnd) {
        this(r, rnd, Plantel.uniforme(r), Plantel.uniforme(r));
    }

    /** Partido con un plantel por equipo (azul, rojo): cada uno juega con sus stats. */
    public Partido(Reglas r, Random rnd, Plantel azul, Plantel rojo) {
        this.r = r;
        this.rnd = rnd;
        planteles[0] = azul;
        planteles[1] = rojo;
        arqueros[0] = azul.arquero;
        arqueros[1] = rojo.arquero;
        energia = new int[2][r.ultimoNumero() + 1];
        for (int e = 0; e < 2; e++)
            for (int n = r.primerNumero(); n <= r.ultimoNumero(); n++) energia[e][n] = r.energiaMax;
        cargas = new int[2][r.ultimoNumero() + 1];
        haciaCarga = new int[2][r.ultimoNumero() + 1];
        for (int e = 0; e < 2; e++)
            for (int n = ARQUERO; n <= r.ultimoNumero(); n++) cargas[e][n] = cargasMax(e, n);
        for (String k : List.of("Duelos ganados", "Pases completados", "Pases intentados", "Tiros al arco",
                "Atajadas", "Pelotas recuperadas", "Jugadas leídas", "Fueras de juego", "Centros", "Duelos aéreos ganados",
                "Corners")) {
            resumen.put(k, new int[2]);
        }
        con = rnd.nextInt(2);
        pos = new Pos(2, rnd.nextInt(r.columnas));
        sit = generar();
    }

    /** Stats del jugador de la camiseta n del equipo e. */
    public Stats stats(int e, int n) {
        return planteles[e].de(n, r);
    }

    /** Stats del que tiene la pelota; si saca el arquero, el pase y la vision son los suyos. */
    public Stats atk() {
        Stats s = stats(con, portador);
        return saqueArquero ? s.conPaseYVision(arqueros[con].pase(), arqueros[con].vision()) : s;
    }

    /** Stats del equipo que defiende (el promedio de sus jugadores de campo: puede defender mas de uno). */
    public Stats def() {
        return planteles[1 - con].promedio;
    }

    /** Arquero del que ataca / del que defiende. */
    public Arquero arqAtk() {
        return arqueros[con];
    }

    public Arquero arqDef() {
        return arqueros[1 - con];
    }

    public Random rnd() {
        return rnd;
    }

    /** Coordenada real en la cancha (fila 0 arriba = arco que ataca Azul). */
    public Pos absoluta(Pos rel) {
        return con == 0 ? rel : r.espejo(rel);
    }

    /** Inversa de {@link #absoluta(Pos)} (el espejo es su propia inversa). */
    public Pos relativa(Pos abs) {
        return absoluta(abs);
    }

    /** Nombre de la zona tipo "B3" (columna A-D, fila 1-5 de arriba hacia abajo). */
    public String etiqueta(Pos rel) {
        Pos a = absoluta(rel);
        return "" + (char) ('A' + a.col()) + (a.fila() + 1);
    }

    // ------------------------------------------------------------------
    // Generacion de la situacion
    // ------------------------------------------------------------------
    private Situacion generar() {
        if (rapidaDefs != null) {
            Situacion s = generarRapida();
            rapidaDefs = null;
            rapidaComp = null;
            rapidaCompNum = null;
            return s;
        }
        // el de la pelota se sabe antes de armar las opciones (su Vision y su Metavision las definen)
        if (!saqueArquero && portador < r.primerNumero()) portador = sacarPorPuesto(numeros(), con, pos);
        List<Opcion> ops = generarOpciones();
        // los receptores se saben antes de ubicar a la defensa: los que tienen humo no los ve
        int quien = saqueArquero ? ARQUERO : portador;
        int[] numOps = new int[ops.size()];
        List<Integer> receptores = numeros();
        receptores.remove((Integer) quien);
        // cada pase es para alguien que suele jugar por esa casilla (la plantilla), en un orden al azar
        List<Integer> pases = new ArrayList<>();
        for (int i = 0; i < ops.size(); i++)
            if (ops.get(i).tipo() == Opcion.Tipo.PASE && !extraMeta.contains(i)) pases.add(i);
        Collections.shuffle(pases, rnd);
        for (int i : pases) {
            if (receptores.isEmpty()) {
                receptores = numeros();
                receptores.remove((Integer) quien);
            }
            numOps[i] = sacarPorPuesto(receptores, con, ops.get(i).zona());
        }
        // Metavision: el pase al espacio es para un compañero que ya esta en la cancha
        for (int m = 0; m < extraMeta.size(); m++) numOps[extraMeta.get(m)] = numOps[extraMetaBase.get(m)];
        boolean nuevaEstrella = humoTurnos == 0 || humoEquipo != con;
        Map<Integer, String> humo = humo(quien, numOps, ops);
        nuevaEstrella &= humo.containsValue("estrella");
        // lo que la defensa no ve: el pase al espacio de Metavision y los pases a los que tienen humo
        boolean[] noVe = new boolean[ops.size()];
        for (int i : extraMeta) noVe[i] = true;
        for (int i = 0; i < ops.size(); i++)
            if (ops.get(i).tipo() == Opcion.Tipo.PASE && humo.containsKey(numOps[i])) noVe[i] = true;
        List<Defensor> defs = new ArrayList<>();
        Map<Pos, Integer> ocupadas = new HashMap<>();

        // camisetas libres del equipo que defiende: los que siguen en la cancha ya tienen la suya,
        // el controlado es uno al azar de los que no estan, y el resto entra con las que quedan
        List<Integer> camisetas = numeros();
        if (persistente != null) camisetas.remove((Integer) persistente.num());
        // sin repetir camiseta entre los que siguen
        List<Defensor> siguen = new ArrayList<>();
        for (Defensor d : arrastre) if (camisetas.remove((Integer) d.num())) siguen.add(d);
        arrastre = siguen;
        // si ya estan los 6 en la cancha, uno de los que se quedaban protegiendo sale para que haya a quien controlar
        while (camisetas.isEmpty() && !arrastre.isEmpty()) {
            int k = arrastre.size() - 1;
            for (int i = 0; i < arrastre.size(); i++) if (!arrastre.get(i).rol().equals("encima")) k = i;
            camisetas.add(arrastre.remove(k).num());
        }
        // el controlado (el defensor libre) se elige al final, segun donde arranca: siempre queda una camiseta para el

        // agrega un defensor si en esa casilla todavia hay lugar (asi no se amontonan) y queda alguien para entrar
        java.util.function.Predicate<Defensor> poner = d0 -> {
            int n = ocupadas.getOrDefault(d0.zona(), 0);
            if (!d0.rol().equals("encima") && n >= r.maxDefensoresPorCasilla) return false;
            Defensor d = d0;
            if (d.num() == 0) {
                if (camisetas.size() <= 1) return false; // ya estan todos en la cancha (menos el controlado)
                d = d.conNum(sacarPorPuesto(camisetas, 1 - con, d.zona()));
            }
            defs.add(d);
            ocupadas.put(d.zona(), n + 1);
            return true;
        };
        int total = r.defensoresPorDistancia[pos.fila()] - 1; // uno es el controlado
        // primero los que siguen de la situacion anterior (los que estan encima tienen prioridad).
        // Cerca del arco se permite uno mas de lo normal para que la defensa no se desarme.
        int tope = pos.fila() <= r.filaMaxOffside ? total + 1 : total;
        for (Defensor d : arrastre) if (defs.size() < tope) poner.test(d);
        arrastre = new ArrayList<>();

        // con el arco enfrente nadie queda solo: si no hay nadie encima, uno sale a cerrarlo
        boolean hayEncima = defs.stream().anyMatch(d -> d.rol().equals("encima"));
        if (!hayEncima && (r.enArea(pos) || (r.enZonaTiro(pos) && rnd.nextDouble() < r.probCerrarEnZonaTiro)))
            poner.test(new Defensor(pos, "encima", false));
        int companeros = Math.max(0, total - defs.size());

        // defensor extra: el ultimo hombre, mas cerca de su arco que la pelota, por el centro. Marca la linea del offside.
        // Va a la casilla del centro de esa fila que este mas libre.
        int filaUltimo = Math.max(0, pos.fila() - r.distanciaUltimoDefensor);
        List<Integer> cols = new ArrayList<>(r.areaCols);
        Collections.shuffle(cols, rnd);
        Pos ultimo = null;
        for (int c : cols) {
            Pos p = new Pos(filaUltimo, c);
            if (p.equals(pos)) continue;
            if (ultimo == null || ocupadas.getOrDefault(p, 0) < ocupadas.getOrDefault(ultimo, 0)) ultimo = p;
        }
        // si el centro de esa fila ya esta lleno, se abre a un costado
        if (ocupadas.getOrDefault(ultimo, 0) >= r.maxDefensoresPorCasilla) {
            for (int c = 0; c < r.columnas; c++) {
                Pos p = new Pos(filaUltimo, c);
                if (!p.equals(pos) && ocupadas.getOrDefault(p, 0) < ocupadas.getOrDefault(ultimo, 0)) ultimo = p;
            }
        }
        if (camisetas.size() > 1) {
            defs.add(new Defensor(ultimo, "ultimo", false, sacarPorPuesto(camisetas, 1 - con, ultimo)));
            ocupadas.merge(ultimo, 1, Integer::sum);
        }

        // cerca del arco, algunos (0, 1 o 2) se ubican con el mapa de peligro; el resto, como siempre (al azar)
        int conMapa = 0;
        if (pos.fila() <= r.filaMaxOffside) {
            double t = rnd.nextDouble();
            conMapa = t < r.probNingunoConMapa ? 0 : t < r.probNingunoConMapa + r.probUnoConMapa ? 1 : 2;
            conMapa = Math.min(conMapa, companeros);
        }
        companeros -= conMapa;
        {
            // con el mapa de peligro (teniendo en cuenta a los ya ubicados), con margen de error:
            // a veces elige una casilla no tan buena, y a veces se equivoca feo
            for (int n = 0; n < conMapa; n++) {
                Situacion tmp = new Situacion(pos, pos, ops, defs, r);
                tmp.arquero = arqDef();
                for (int i = 0; i < noVe.length; i++) tmp.oculta[i] = noVe[i];
                List<Pos> casillas = new ArrayList<>();
                Map<Pos, Double> pts = new HashMap<>();
                for (int f = 0; f < r.filas; f++)
                    for (int c = 0; c < r.columnas; c++) {
                        Pos z = new Pos(f, c);
                        if (z.equals(pos) || ocupadas.getOrDefault(z, 0) >= r.maxDefensoresPorCasilla) continue;
                        casillas.add(z);
                        pts.put(z, Bots.peligro(r, tmp, atk(), def(), z) + rnd.nextDouble() * 0.2);
                    }
                if (casillas.isEmpty()) break;
                casillas.sort((a, b) -> Double.compare(pts.get(b), pts.get(a)));
                Pos elegida;
                double tirada = rnd.nextDouble();
                if (tirada < r.probAciertoDefensa) {
                    elegida = casillas.get(0);
                } else if (tirada < r.probAciertoDefensa + r.probErrorChicoDefensa) {
                    elegida = casillas.get(Math.min(casillas.size() - 1, 1 + rnd.nextInt(2))); // la 2da o 3ra
                } else {
                    List<Pos> cerca = new ArrayList<>();
                    for (Pos z : casillas) if (Situacion.distancia(z, pos) <= 2) cerca.add(z);
                    elegida = cerca.isEmpty() ? casillas.get(rnd.nextInt(casillas.size())) : cerca.get(rnd.nextInt(cerca.size()));
                }
                boolean soloPase = tmp.receptores().contains(elegida)
                        && ops.stream().noneMatch(o -> o.tipo() == Opcion.Tipo.AVANCE && o.zona().equals(elegida));
                poner.test(new Defensor(elegida, soloPase ? "marca" : "protege", false));
            }
        }
        {
            // el resto: marcando a un receptor o protegiendo una casilla
            // (la de un pase, o una a la que el de la pelota podria avanzar hacia adelante o al costado)
            List<Defensor> cand = new ArrayList<>();
            for (int i = 0; i < ops.size(); i++) {
                Opcion o = ops.get(i);
                if (noVe[i]) continue; // el pase al espacio de Metavision y los del humo no los ven
                if (o.tipo() == Opcion.Tipo.PASE)
                    cand.add(new Defensor(o.zona(), rnd.nextBoolean() ? "marca" : "protege", false));
                else if (o.tipo() == Opcion.Tipo.AVANCE && o.zona().fila() <= pos.fila())
                    cand.add(new Defensor(o.zona(), "protege", false));
            }
            Collections.shuffle(cand, rnd);
            int k = 0;
            for (int n = 0; n < companeros; n++) {
                boolean puesto = false;
                while (!puesto && k < cand.size()) puesto = poner.test(cand.get(k++));
                if (!puesto && !cand.isEmpty()) poner.test(cand.get(rnd.nextInt(cand.size())));
            }
        }

        // el que marco/protegio el turno anterior sigue ahi este turno, y despues se va
        if (persistente != null) {
            String rol = persistente.tipo() == AccionDef.Tipo.MARCAR ? "marca" : "protege";
            defs.add(new Defensor(persistente.zona(), rol, true, persistente.num()));
        }
        // el defensor libre arranca a 1 o 2 casillas de la pelota (al azar); si presiona, va hasta el de la pelota
        List<Pos> vecinas = new ArrayList<>();
        int dist = 1 + rnd.nextInt(r.distMaxLibre);
        for (int f = 0; f < r.filas; f++)
            for (int c = 0; c < r.columnas; c++) {
                Pos p = new Pos(f, c);
                if (Situacion.distancia(p, pos) == dist) vecinas.add(p);
            }
        if (vecinas.isEmpty())
            for (int f = 0; f < r.filas; f++)
                for (int c = 0; c < r.columnas; c++)
                    if (Situacion.distancia(new Pos(f, c), pos) == 1) vecinas.add(new Pos(f, c));
        Pos libre = vecinas.get(rnd.nextInt(vecinas.size()));
        int libreNum = sacarPorPuesto(camisetas, 1 - con, libre);
        Situacion s = new Situacion(pos, libre, ops, defs, r);
        s.arquero = arqDef();
        s.libreNum = libreNum;
        s.libreEnergia = energia[1 - con][libreNum];
        s.libreAncla = planteles[1 - con].tiene(libreNum, ANCLA);
        s.centrales = centrales();
        // lo que no ve la defensa tampoco lo ve el controlado, salvo que tenga Metavision (ve el pase al espacio y el humo)
        if (!planteles[1 - con].tiene(libreNum, METAVISION)) for (int i = 0; i < noVe.length; i++) s.oculta[i] = noVe[i];

        // atacantes: el de la pelota sigue siendo el mismo (o el arquero si saca); los receptores ya se eligieron
        portador = quien;
        s.portador = portador;
        s.saqueArquero = saqueArquero;
        s.portadorEnergia = energia[con][portador];
        System.arraycopy(numOps, 0, s.numOpcion, 0, numOps.length);
        // Metavision: el compañero del pase al espacio pica desde su casilla
        for (int m = 0; m < extraMeta.size(); m++) s.marcarCorrida(extraMeta.get(m), ops.get(extraMetaBase.get(m)).zona());
        s.humo = humo;
        s.estrellaNueva = nuevaEstrella;
        desmarques(s);
        s.bonusTiro = ballesta(con, s.portador);
        tickDefensa(s);
        return s;
    }

    /** Desmarcarse: los pases a los que la tienen no los cortan los de su casilla. */
    private void desmarques(Situacion s) {
        for (int i = 0; i < s.opciones.size(); i++)
            if (s.opciones.get(i).tipo() == Opcion.Tipo.PASE && planteles[con].tiene(s.numOpcion[i], DESMARCARSE)) s.desmarcar(i);
    }

    // ------------------------------------------------------------------
    // Humo: Sigilo y Estrella
    // ------------------------------------------------------------------

    /** Cargas que puede juntar el #n del equipo e (0 si no tiene Sigilo, Estrella ni Ballesta). */
    public int cargasMax(int e, int n) {
        return planteles[e].tiene(n, SIGILO) ? r.cargasSigilo : planteles[e].tiene(n, ESTRELLA) ? r.cargasEstrella
                : planteles[e].tiene(n, BALLESTA) ? r.cargasBallesta : 0;
    }

    /**
     * La habilidad de carga del #n del equipo e esta en juego ahora: Sigilo si entro con humo este turno,
     * Estrella si su humo esta corriendo, Ballesta si esta cargada (la dispara en el proximo tiro).
     */
    public boolean habilidadActiva(int e, int n) {
        Plantel pl = planteles[e];
        if (pl.tiene(n, SIGILO)) return e == con && sigiloEsteTurno.contains(n);
        if (pl.tiene(n, ESTRELLA)) return humoEsteTurno && humoEquipo == e && e == con && estrellaDe == n;
        if (pl.tiene(n, BALLESTA)) return cargas[e][n] >= cargasMax(e, n);
        return false;
    }

    /** Ballesta: +bonusBallesta al tiro del #n del equipo e si la tiene cargada (todas las cargas llenas). */
    public int ballesta(int e, int n) {
        return n > 0 && planteles[e].tiene(n, BALLESTA) && cargas[e][n] >= r.cargasBallesta ? r.bonusBallesta : 0;
    }

    /** Turnos en juego que necesita el #n del equipo e para recuperar una carga. */
    private int recarga(int e, int n) {
        return planteles[e].tiene(n, SIGILO) ? r.recargaSigilo : planteles[e].tiene(n, BALLESTA) ? 1 : r.recargaEstrella;
    }

    /** Un turno en juego para cada uno de nums (equipo e): el que no tiene las cargas llenas suma para recuperar una. */
    private void tickCargas(int e, java.util.Collection<Integer> nums) {
        presentes[e].addAll(nums); // en juego este turno: tambien recupera energia
        for (int n : nums) {
            int max = cargasMax(e, n);
            if (max == 0) continue;
            if (cargas[e][n] >= max) {
                haciaCarga[e][n] = 0;
                continue;
            }
            if (++haciaCarga[e][n] >= recarga(e, n)) {
                cargas[e][n]++;
                haciaCarga[e][n] = 0;
            }
        }
    }

    /** El turno en juego de los que defienden (los que estan parados en la cancha y el controlado). */
    private void tickDefensa(Situacion s) {
        java.util.Set<Integer> nums = new java.util.LinkedHashSet<>();
        for (Defensor d : s.defensores) if (d.num() != 0) nums.add(d.num());
        if (s.libreNum != 0) nums.add(s.libreNum);
        tickCargas(1 - con, nums);
    }

    /**
     * Quienes del que ataca entran con humo este turno: camiseta -> "sigilo" o "estrella".
     * Primero suma el turno en juego (recarga) del de la pelota y los receptores; despues:
     * - Sigilo: el receptor con carga la gasta y entra con humo;
     * - Estrella: si el de la pelota la tiene y le queda carga, la gasta y el equipo tiene humo r.turnosEstrella turnos
     *   (este y los que siguen mientras no pierda la pelota): r.companerosEstrella receptores al azar entran con humo.
     */
    private Map<Integer, String> humo(int quien, int[] numOps, List<Opcion> ops) {
        List<Integer> recs = new ArrayList<>();
        for (int i = 0; i < ops.size(); i++)
            if (ops.get(i).tipo() == Opcion.Tipo.PASE && numOps[i] != 0 && numOps[i] != quien && !recs.contains(numOps[i]))
                recs.add(numOps[i]);
        List<Integer> enJuego = new ArrayList<>(recs);
        enJuego.add(quien);
        tickCargas(con, enJuego);

        Map<Integer, String> h = new LinkedHashMap<>();
        sigiloEsteTurno.clear();
        humoEsteTurno = false;
        for (int n : recs)
            if (planteles[con].tiene(n, SIGILO) && cargas[con][n] >= cargasMax(con, n)) { // barra llena: se vacia
                cargas[con][n] = 0;
                haciaCarga[con][n] = 0;
                h.put(n, "sigilo");
                sigiloEsteTurno.add(n);
                inc("sigilo");
            }
        if (humoEquipo != con) humoTurnos = 0; // perdio la pelota: se corta
        if (humoTurnos == 0 && planteles[con].tiene(quien, ESTRELLA) && cargas[con][quien] >= cargasMax(con, quien)) {
            cargas[con][quien] = 0;
            haciaCarga[con][quien] = 0;
            humoEquipo = con;
            humoTurnos = r.turnosEstrella;
            estrellaDe = quien;
            inc("estrella");
        }
        if (humoTurnos > 0) {
            humoTurnos--;
            humoEsteTurno = true;
            List<Integer> sinHumo = new ArrayList<>();
            for (int n : recs) if (!h.containsKey(n)) sinHumo.add(n);
            Collections.shuffle(sinHumo, rnd);
            for (int k = 0; k < r.companerosEstrella && k < sinHumo.size(); k++) h.put(sinHumo.get(k), "estrella");
            if (h.containsValue("estrella")) inc("humo_estrella");
        }
        return h;
    }

    /** Voz de mando: +1 a la tirada del #n del equipo e si su capitan la tiene y el es de plata o bronce. */
    /** Titanes: +1 a la Defensa del #n del equipo e si su capitan la tiene y el es del club, +1 mas si es del pais. */
    private int titanes(int e, int n) {
        Plantel pl = planteles[e];
        if (!pl.capitanEs(TITANES) || n < r.primerNumero() || n >= pl.clubes.length) return 0;
        int b = 0;
        if (pl.clubes[n] != null && r.titanesClubes.contains(pl.clubes[n])) b += r.bonusTitanes;
        if (pl.paises[n] != null && r.titanesPaises.contains(pl.paises[n])) b += r.bonusTitanes;
        return b;
    }

    /**
     * Lo que suma el capitan a toda tirada del #n del equipo e:
     * Voz de mando a los de plata y bronce, Garra solo a los de bronce. Si el equipo va perdiendo, el bonus de perdiendo.
     */
    private int voz(int e, int n) {
        Plantel pl = planteles[e];
        boolean pierde = goles[e] < goles[1 - e];
        if (pl.capitanEs(VOZ_DE_MANDO) && pl.plataOBronce(n)) return pierde ? r.bonusVozDeMandoPerdiendo : r.bonusVozDeMando;
        if (pl.capitanEs(GARRA) && pl.bronce(n)) return pierde ? r.bonusGarraPerdiendo : r.bonusGarra;
        if (pl.capitanEs(HAMBRE) && hambre[e]) { // se gasta en la primera tirada despues de recuperar
            hambre[e] = false;
            inc("hambre");
            return n >= r.primerNumero() && n < pl.paises.length && pl.paises[n] != null && r.hambrePaises.contains(pl.paises[n])
                    ? r.bonusHambrePais : r.bonusHambre;
        }
        return 0;
    }

    /** Dominio aereo: +bonusDominioAereo al Salto de todos los del equipo e si su capitan la tiene. */
    public int dominioAereo(int e) {
        return planteles[e].capitanEs(DOMINIO_AEREO) ? r.bonusDominioAereo : 0;
    }

    /** Torre: +bonusTorre al Salto del #n del equipo e si tiene la habilidad. */
    public int torre(int e, int n) {
        return n > 0 && planteles[e].tiene(n, TORRE) ? r.bonusTorre : 0;
    }

    /** Duelista: +bonusDuelista al #n del equipo e (1 = el arquero) si tiene la habilidad. Solo en duelos 1 contra 1. */
    public int duelista(int e, int n) {
        return n > 0 && planteles[e].tiene(n, DUELISTA) ? r.bonusDuelista : 0;
    }

    /** Vuelo: +bonusVuelo a la Atajada del arquero de e si el tiro va a una esquina (zona relativa en la columna de un palo). */
    private int vuelo(int e, int zonaTiro) {
        return zonaTiro % 3 != 1 && planteles[e].tiene(1, VUELO) ? r.bonusVuelo : 0;
    }

    /** Duelista en el duelo aereo: solo si es 1 contra 1 (no hay segundo defensor). {ataque, defensa}. */
    public int[] duelistaAereo(Aereo a) {
        if (a.def2Num() != 0) return new int[]{0, 0};
        return new int[]{duelista(con, a.atkNum()), duelista(1 - con, a.defNum())};
    }

    /** Torre del que ataca en el duelo aereo pendiente (o el que se esta resolviendo). */
    public int torreAtk(Aereo a) {
        return torre(con, a.atkNum());
    }

    /** Torre del que defiende: en un 2 contra 1 alcanza con que uno de los dos la tenga (no se suman). */
    public int torreDef(Aereo a) {
        return Math.max(torre(1 - con, a.defNum()), torre(1 - con, a.def2Num()));
    }

    /**
     * Lateral: el de la pelota tiene la habilidad, acaba de avanzar hacia adelante por la banda (columna A o D)
     * y todavia hay cancha adelante. `ahora` es donde quedo despues del avance.
     */
    private boolean sigueLateral(Situacion s, Pos ahora) {
        boolean banda = ahora.col() == 0 || ahora.col() == r.columnas - 1;
        return banda && planteles[con].tiene(s.portador, LATERAL) && ahora.col() == s.pelota.col()
                && ahora.fila() < s.pelota.fila() && ahora.fila() > 0;
    }

    /** Muralla: +1 a la atajada del arquero de eD si su capitan esta en el area. */
    private int muralla(int eD) {
        return murallaActiva && planteles[eD].capitanEs(MURALLA) ? r.bonusMuralla : 0;
    }

    /** Si el capitan del que defiende esta en el area: el arquero siempre; uno de campo, si esta parado ahi. */
    private boolean capitanEnArea(int eD, List<Defensor> defs, int otroNum, Pos otroZona) {
        int cap = planteles[eD].capitanNum;
        if (cap == 0) return false;
        if (cap == 1) return true;
        if (otroNum == cap && otroZona != null && r.enArea(otroZona)) return true;
        for (Defensor d : defs) if (d.num() == cap && r.enArea(d.zona())) return true;
        return false;
    }

    /** Opciones de pase del que tiene la pelota (equipo e): las de su Vision, o el minimo de Batuta si su capitan la tiene. */
    private int nOpciones(int e, int vision) {
        int n = r.nOpciones(vision);
        return planteles[e].capitanEs(BATUTA) ? Math.max(n, r.minOpcionesBatuta) : n;
    }

    /** Batuta: +1 al Tiro del #n del equipo e si su capitan la tiene y el es de Croacia. */
    private int batutaTiro(int e, int n) {
        Plantel pl = planteles[e];
        if (!pl.capitanEs(BATUTA) || n < r.primerNumero() || n >= pl.paises.length || pl.paises[n] == null) return 0;
        return r.batutaPaises.contains(pl.paises[n]) ? r.bonusBatutaTiro : 0;
    }

    /** Como se llama en las tiradas el bonus de capitan del equipo e (Voz de mando o Garra, y si va perdiendo). */
    private String etiquetaCapitan(int e) {
        if (planteles[e].capitanEs(HAMBRE)) return "⚡ hambre (recuperó)";
        if (planteles[e].capitanEs(BATUTA)) return "🎼 batuta (croata)";
        return (planteles[e].capitanEs(GARRA) ? "🔥 garra" : "🗣 voz de mando") + (goles[e] < goles[1 - e] ? " (perdiendo)" : "");
    }

    /** Agrega a un texto de motivos lo que suman las habilidades de capitan (del equipo e). */
    private String conCapitan(int e, String txt, int voz, int muralla) {
        List<String> l = new ArrayList<>();
        if (txt != null && !txt.isEmpty()) l.add(txt);
        if (voz > 0) l.add(etiquetaCapitan(e));
        if (muralla > 0) l.add("🧱 muralla");
        return String.join(" + ", l);
    }

    /** Camisetas del equipo que defiende con la habilidad Central. */
    private java.util.Set<Integer> centrales() {
        java.util.Set<Integer> c = new java.util.HashSet<>();
        for (int n = r.primerNumero(); n <= r.ultimoNumero(); n++) if (planteles[1 - con].tiene(n, CENTRAL)) c.add(n);
        return c;
    }

    /** Numeros de camiseta de los jugadores de campo. */
    private List<Integer> numeros() {
        List<Integer> l = new ArrayList<>();
        for (int n = r.primerNumero(); n <= r.ultimoNumero(); n++) l.add(n);
        return l;
    }

    /**
     * Recuperador: en una pelota libre en `donde` la agarra si o si un jugador con Recuperador.
     * enCancha[e] = camiseta -> casilla (en coordenadas del que ataca) de los que estan en la jugada.
     * Primero los que no estan en la jugada (aparecen donde quedo la pelota); si no hay, los que estan a r.rangoRecuperador
     * casillas o menos, el mas cercano. Empates: al azar. Devuelve {equipo, camiseta} o null si no hay ninguno.
     */
    private int[] recuperador(Pos donde, Map<Integer, Pos> enCanchaAtk, Map<Integer, Pos> enCanchaDef) {
        List<int[]> afuera = new ArrayList<>(), cerca = new ArrayList<>();
        int mejor = Integer.MAX_VALUE;
        for (int e = 0; e < 2; e++) {
            Map<Integer, Pos> en = e == con ? enCanchaAtk : enCanchaDef;
            for (int n = r.primerNumero(); n <= r.ultimoNumero(); n++) {
                if (!planteles[e].tiene(n, RECUPERADOR)) continue;
                Pos z = en.get(n);
                if (z == null) {
                    afuera.add(new int[]{e, n});
                    continue;
                }
                int d = Situacion.distancia(z, donde);
                if (d > r.rangoRecuperador) continue;
                if (d < mejor) {
                    mejor = d;
                    cerca.clear();
                }
                if (d == mejor) cerca.add(new int[]{e, n});
            }
        }
        List<int[]> pool = !afuera.isEmpty() ? afuera : cerca;
        if (pool.isEmpty()) return null;
        int[] g = pool.get(rnd.nextInt(pool.size()));
        inc("pelotas_libres");
        inc("recuperador");
        log("libre", "♻ Pelota libre en " + etiqueta(donde) + ": el #" + g[1] + " de " + nombres[g[0]] + " es Recuperador"
                + (afuera.isEmpty() ? " y está cerca: la agarra él." : ", aparece donde quedó la pelota y se la queda.")
                + (pool.size() > 1 ? " (había otro Recuperador: se sorteó)" : ""));
        return g;
    }

    /** Los que estan en la jugada de una Situacion: {ataque, defensa} camiseta -> casilla. */
    @SuppressWarnings("unchecked")
    private static Map<Integer, Pos>[] enCancha(Situacion s, Pos dondeLibre) {
        Map<Integer, Pos> atk = new HashMap<>(), def = new HashMap<>();
        if (s.portador != 0) atk.put(s.portador, s.pelota);
        for (int k = 0; k < s.opciones.size(); k++)
            if (s.numOpcion[k] != 0 && s.opciones.get(k).tipo() == Opcion.Tipo.PASE) atk.putIfAbsent(s.numOpcion[k], s.opciones.get(k).zona());
        for (Defensor d : s.defensores) if (d.num() != 0) def.putIfAbsent(d.num(), d.zona());
        if (s.libreNum != 0) def.put(s.libreNum, dondeLibre);
        return new Map[]{atk, def};
    }

    /**
     * Saca de cands (camisetas del equipo e) al que aparece en z (relativa al equipo que ataca ahora):
     * al azar, pero pesando la plantilla: el que juega en esa casilla sale mas seguido, el de al lado un poco menos
     * y cada fila mas lejos, menos.
     */
    private int sacarPorPuesto(List<Integer> cands, int e, Pos z) {
        Pos propia = e == con ? z : r.espejo(z);
        double[] w = new double[cands.size()];
        double tot = 0;
        for (int i = 0; i < w.length; i++) tot += w[i] = planteles[e].pesoEn(cands.get(i), propia, r);
        double x = rnd.nextDouble() * tot;
        for (int i = 0; i < w.length; i++) {
            x -= w[i];
            if (x < 0) return cands.remove(i);
        }
        return cands.remove(w.length - 1);
    }

    /** Camiseta del defensor parado en z (preferentemente no el que esta encima), o 0 si no hay. */
    private static int numEn(Situacion s, Pos z) {
        for (Defensor d : s.defensores) if (d.zona().equals(z) && !d.rol().equals("encima")) return d.num();
        for (Defensor d : s.defensores) if (d.zona().equals(z)) return d.num();
        return 0;
    }

    private static int encimaNum(Situacion s) {
        for (Defensor d : s.defensores) if (d.rol().equals("encima")) return d.num();
        return 0;
    }

    /** Direcciones de avance, relativas al atacante: adelante (hacia el arco rival), atras, y los costados. */
    private static final int[][] DIRECCIONES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

    private List<Opcion> generarOpciones() {
        int fila = pos.fila(), col = pos.col();
        List<Opcion> ops = new ArrayList<>();
        if (r.puedeTirar(pos) && !saqueArquero) ops.add(new Opcion(Opcion.Tipo.TIRO, pos));

        // oportunidades: solo pases, tantos como da la Vision
        List<Pos> candPase = new ArrayList<>();
        for (int f = 0; f < r.filas; f++)
            for (int c = 0; c < r.columnas; c++) {
                Pos p = new Pos(f, c);
                if (!p.equals(pos) && Math.max(Math.abs(f - fila), Math.abs(c - col)) <= r.maxDistPase)
                    candPase.add(p);
            }
        Collections.shuffle(candPase, rnd);
        // las casillas que quedarian en offside (mas adelante que el ultimo defensor, que se para
        // distanciaUltimoDefensor filas mas atras que la pelota) a veces se descartan: van al final de la lista
        int linea = fila - r.distanciaUltimoDefensor;
        List<Pos> descartadas = new ArrayList<>();
        candPase.removeIf(p -> p.fila() < linea && p.fila() <= r.filaMaxOffside && rnd.nextDouble() < r.probEvitarOffside
                && descartadas.add(p));
        candPase.addAll(descartadas);
        int n = nOpciones(con, atk().vision());
        List<Integer> alPie = new ArrayList<>();
        for (int k = 0; k < n && k < candPase.size(); k++) {
            alPie.add(ops.size());
            ops.add(new Opcion(Opcion.Tipo.PASE, candPase.get(k)));
        }
        // Metavision: pases al espacio que el rival no ve (se marcan como ocultas al armar la situacion)
        extraMeta.clear();
        extraMetaBase.clear();
        int extra = !saqueArquero && planteles[con].tiene(portador, METAVISION) ? r.opcionesMetavision : 0;
        for (int e = 0; e < extra; e++) {
            int[] corrida = corridaAlEspacio(ops, alPie);
            if (corrida == null) break;
            extraMeta.add(ops.size());
            extraMetaBase.add(corrida[0]);
            ops.add(new Opcion(Opcion.Tipo.PASE, new Pos(corrida[1], corrida[2])));
        }

        // avanzar: siempre disponible a cualquier casilla vecina (arriba, abajo, izquierda, derecha)
        agregarAvancesYCentros(ops);
        return ops;
    }

    /**
     * Un pase al espacio para Metavision: uno de los compañeros que ya tienen pase (alPie) pica para recibir.
     * Pica una casilla hacia adelante; si esta sobre un lateral, tambien puede correr dos por la banda.
     * Si adelante no hay lugar, se abre a un costado. Devuelve {indice del pase al pie, fila, col} o null.
     */
    private int[] corridaAlEspacio(List<Opcion> ops, List<Integer> alPie) {
        List<int[]> cand = new ArrayList<>(), costado = new ArrayList<>();
        for (int b : alPie) {
            Pos z = ops.get(b).zona();
            boolean lateral = z.col() == 0 || z.col() == r.columnas - 1;
            agregarCorrida(cand, ops, b, z.fila() - 1, z.col());
            if (lateral) agregarCorrida(cand, ops, b, z.fila() - 2, z.col());
            agregarCorrida(costado, ops, b, z.fila(), z.col() - 1);
            agregarCorrida(costado, ops, b, z.fila(), z.col() + 1);
        }
        if (cand.isEmpty()) cand = costado;
        return cand.isEmpty() ? null : cand.get(rnd.nextInt(cand.size()));
    }

    /** Agrega la corrida del pase b a (f, c) si es una casilla libre de la cancha a la que llega el pase. */
    private void agregarCorrida(List<int[]> l, List<Opcion> ops, int b, int f, int c) {
        if (f < 0 || f >= r.filas || c < 0 || c >= r.columnas) return;
        Pos z = new Pos(f, c);
        if (z.equals(pos) || Situacion.distancia(pos, z) > r.maxDistPase + 1) return;
        for (Opcion o : ops) if (o.tipo() == Opcion.Tipo.PASE && o.zona().equals(z)) return;
        l.add(new int[]{b, f, c});
    }

    /** Avanzar a las 4 vecinas y centrar a cualquier casilla (siempre disponibles). */
    private void agregarAvancesYCentros(List<Opcion> ops) {
        int fila = pos.fila(), col = pos.col();
        if (!saqueArquero) for (int[] d : DIRECCIONES) {
            int f = fila + d[0], c = col + d[1];
            if (f >= 0 && f < r.filas && c >= 0 && c < r.columnas) ops.add(new Opcion(Opcion.Tipo.AVANCE, new Pos(f, c)));
        }
        for (int f = 0; f < r.filas; f++)
            for (int c = 0; c < r.columnas; c++)
                if (f != fila || c != col) ops.add(new Opcion(Opcion.Tipo.CENTRO, new Pos(f, c)));
    }

    /**
     * Jugada rapida: despues de ganar un duelo aereo pasa tan poco tiempo que nadie se acomoda.
     * Los defensores quedan donde estaban y los compañeros tambien (son los receptores de pase).
     */
    private Situacion generarRapida() {
        List<Opcion> ops = new ArrayList<>();
        if (r.puedeTirar(pos)) ops.add(new Opcion(Opcion.Tipo.TIRO, pos));
        List<Integer> nums = new ArrayList<>();
        for (int k = 0; k < rapidaComp.size(); k++) {
            Pos z = rapidaComp.get(k);
            int n = rapidaCompNum.get(k);
            if (z.equals(pos) || n == portador || nums.contains(n)) continue;
            ops.add(new Opcion(Opcion.Tipo.PASE, z));
            nums.add(n);
        }
        agregarAvancesYCentros(ops);
        List<Defensor> defs = new ArrayList<>();
        List<Integer> camisetas = numeros();
        for (Defensor d : rapidaDefs) {
            if (!camisetas.remove((Integer) d.num())) continue;
            defs.add(new Defensor(d.zona(), d.zona().equals(pos) ? "encima" : "protege", false, d.num()));
        }
        if (camisetas.isEmpty()) camisetas.add(defs.remove(defs.size() - 1).num());
        List<Pos> vecinas = new ArrayList<>();
        int dist = 1 + rnd.nextInt(r.distMaxLibre);
        for (int f = 0; f < r.filas; f++)
            for (int c = 0; c < r.columnas; c++)
                if (Situacion.distancia(new Pos(f, c), pos) == dist) vecinas.add(new Pos(f, c));
        if (vecinas.isEmpty())
            for (int f = 0; f < r.filas; f++)
                for (int c = 0; c < r.columnas; c++)
                    if (Situacion.distancia(new Pos(f, c), pos) == 1) vecinas.add(new Pos(f, c));
        Pos libre = vecinas.get(rnd.nextInt(vecinas.size()));
        int libreNum = sacarPorPuesto(camisetas, 1 - con, libre);
        Situacion s = new Situacion(pos, libre, ops, defs, r);
        s.arquero = arqDef();
        s.libreNum = libreNum;
        s.libreEnergia = energia[1 - con][libreNum];
        s.libreAncla = planteles[1 - con].tiene(libreNum, ANCLA);
        s.centrales = centrales();
        if (portador < r.primerNumero()) portador = sacarPorPuesto(numeros(), con, pos);
        s.portador = portador;
        s.portadorEnergia = energia[con][portador];
        int k = 0;
        for (int i = 0; i < ops.size(); i++) if (ops.get(i).tipo() == Opcion.Tipo.PASE) s.numOpcion[i] = nums.get(k++);
        // humo: los defensores ya estan parados; el controlado no ve esos pases salvo que tenga Metavision
        boolean nuevaEstrella = humoTurnos == 0 || humoEquipo != con;
        s.humo = humo(portador, s.numOpcion, ops);
        s.estrellaNueva = nuevaEstrella && s.humo.containsValue("estrella");
        if (!planteles[1 - con].tiene(libreNum, METAVISION))
            for (int i = 0; i < ops.size(); i++)
                if (ops.get(i).tipo() == Opcion.Tipo.PASE && s.humo.containsKey(s.numOpcion[i])) s.oculta[i] = true;
        desmarques(s);
        s.bonusTiro = ballesta(con, s.portador);
        tickDefensa(s);
        return s;
    }

    // ------------------------------------------------------------------
    // Resolucion
    // ------------------------------------------------------------------
    private int d10() {
        return rnd.nextInt(10) + 1;
    }

    private void log(String tipo, String texto) {
        if (registrar) eventos.add(new Evento(tipo, texto));
    }

    private void log(String tipo, String texto, Tirada t) {
        if (registrar) eventos.add(new Evento(tipo, texto, t));
    }

    private void inc(String k) {
        est.merge(k, 1, Integer::sum);
    }

    private void sumar(String fila, int equipo) {
        resumen.get(fila)[equipo]++;
        if (fila.equals("Pelotas recuperadas") && planteles[equipo].capitanEs(HAMBRE)) hambre[equipo] = true;
    }

    public String describir(Opcion o) {
        return switch (o.tipo()) {
            case TIRO -> "tirar al arco";
            case AVANCE -> "avanzar a " + etiqueta(o.zona());
            case PASE -> "pasar a " + etiqueta(o.zona());
            case CENTRO -> "centrar a " + etiqueta(o.zona());
        };
    }

    public String describir(AccionDef a) {
        return switch (a.tipo()) {
            case PRESIONAR -> "presionar al de la pelota";
            case MARCAR -> "marcar al jugador de " + etiqueta(a.zona());
            case PROTEGER -> "proteger la casilla " + etiqueta(a.zona());
            case DESCANSAR -> "descansar protegiendo " + etiqueta(a.zona());
        };
    }

    /** Columna del arco relativa al que ataca -> columna en la pantalla (0 = lado de la columna A). */
    public int colAbs(int colRel) {
        return con == 0 ? colRel : 2 - colRel;
    }

    /** Zona del arco (fila * 3 + columna) relativa <-> en la pantalla. Es su propia inversa. */
    public int zonaAbs(int z) {
        return (z / 3) * 3 + colAbs(z % 3);
    }

    public int zonaRel(int zAbs) {
        return zonaAbs(zAbs);
    }

    /** "arriba a la izquierda", "abajo al centro"... (izquierda/derecha como se ve en la cancha). */
    public String nombreZonaArco(int zRel) {
        int c = colAbs(zRel % 3);
        return (zRel / 3 == 0 ? "arriba" : "abajo") + (c == 0 ? " a la izquierda" : c == 1 ? " al medio" : " a la derecha");
    }

    /** Resuelve el turno; si el atacante patea, el bot elige a donde y a donde se tira el arquero. */
    public void resolver(int ia, AccionDef acc) {
        resolver(ia, acc, -1, -1);
    }

    /**
     * Resuelve el turno con la opcion del atacante y la accion del defensor controlado.
     * zonaTiro / zonaArquero: zonas del arco (0..5, relativas al que ataca) si la opcion es un tiro; -1 = las elige el bot.
     */
    public void resolver(int ia, AccionDef acc, int zonaTiro, int zonaArquero) {
        resolver(ia, acc, zonaTiro, zonaArquero, null);
    }

    /**
     * Igual, y si la opcion es un centro al area: puntoCentro es el punto de la grilla fina del area (relativo al que ataca)
     * adonde va el centro; tiene que caer en la casilla del centro. null = lo elige el bot.
     */
    public void resolver(int ia, AccionDef acc, int zonaTiro, int zonaArquero, Corner.Punto puntoCentro) {
        if (terminado) throw new IllegalStateException("El partido terminó");
        if (puntoCentro != null) {
            Opcion oc = sit.opciones.get(ia);
            if (oc.tipo() != Opcion.Tipo.CENTRO || !r.enArea(oc.zona()) || puntoCentro.fila() < 0 || puntoCentro.fila() >= r.cornerFilas
                    || puntoCentro.col() < 0 || puntoCentro.col() >= r.cornerCols || !puntoCentro.casilla().equals(oc.zona()))
                throw new IllegalArgumentException("Punto del centro inválido");
        }
        if (fase != Fase.NORMAL) throw new IllegalStateException("Ahora no es una jugada normal");
        int vm = ventajaMover;
        ventajaMover = 0;
        acc = sit.normalizar(acc);
        if (!sit.valida(acc, r)) throw new IllegalArgumentException("Acción de defensa inválida");
        eventos = new ArrayList<>();
        Situacion s = sit;
        Stats sa = atk(), sd = def();
        Arquero ka = arqDef();
        saqueArquero = false; // el saque dura una sola jugada
        int eA = con, eD = 1 - con;
        murallaActiva = capitanEnArea(eD, s.defensores, s.libreNum, s.dondeQuedaLibre(acc));
        String A = nombres[eA], D = nombres[eD];
        Opcion op = s.opciones.get(ia);
        inc("acciones_" + op.tipo());
        jugada = new Jugada(eA, op.tipo(), absoluta(s.pelota),
                op.tipo() == Opcion.Tipo.TIRO ? null : absoluta(op.zona()),
                acc.tipo(), acc.zona() == null ? null : absoluta(acc.zona()));
        jugada.libre = absoluta(s.libre);
        jugada.libreNum = s.libreNum;
        jugada.portadorNum = s.portador;
        jugada.receptorNum = s.numOpcion[ia];
        if (s.corre[ia] != null) jugada.pique = absoluta(s.corre[ia]);
        if (s.corre[ia] != null)
            log("info", "👁 Metavisión: el #" + s.numOpcion[ia] + " de " + nombres[eA] + " pica de " + etiqueta(s.corre[ia])
                    + " a " + etiqueta(op.zona()) + (s.oculta[ia] ? " y " + nombres[eD] + " no lo veía venir." : "."));
        String humoRec = op.tipo() == Opcion.Tipo.PASE ? s.humo.get(s.numOpcion[ia]) : null;
        if (humoRec != null) {
            jugada.humo = humoRec;
            inc("pases_humo");
            log("info", "💨 El #" + s.numOpcion[ia] + " de " + A + " sale del humo (" + (humoRec.equals(SIGILO) ? "Sigilo" : "Estrella") + ")"
                    + (s.oculta[ia] ? ": " + D + " no lo veía venir." : ", pero el #" + s.libreNum + " de " + D + " lo vio con Metavisión."));
        }
        inc("def_" + acc.tipo());
        // Desmarcarse: solo cuenta (y se avisa) si habia alguien para cortarlo
        if (op.tipo() == Opcion.Tipo.PASE && s.desmarca[ia] && (s.coverAntes[ia] > 0 || s.afecta(acc, ia))) {
            jugada.desmarque = true;
            inc("desmarques");
        }

        // energia del controlado: gasta 1 por casilla; descansar suma (ademas de lo que recuperan todos al final del turno)
        int costo = s.costo(acc);
        boolean cansado = s.cansado(acc);
        jugada.costo = costo;
        jugada.cansado = cansado;
        int[] en = energia[eD];
        en[s.libreNum] = Math.max(0, en[s.libreNum] - costo);
        if (acc.tipo() == AccionDef.Tipo.DESCANSAR) en[s.libreNum] += r.energiaDescanso;
        if (cansado) inc("def_cansado");
        corrio = costo > 0 && !r.recuperaElQueCorre ? new int[]{eD, s.libreNum} : null;

        // energia del de la pelota: tirar y centrar gastan; sin la energia necesaria se hace igual, con malus
        int costoAtk = s.costoAtk(ia);
        boolean atkCansado = s.sinEnergia(ia);
        jugada.costoAtk = costoAtk;
        jugada.atkCansado = atkCansado;
        if (costoAtk > 0) energia[eA][s.portador] = Math.max(0, energia[eA][s.portador] - costoAtk);
        if (atkCansado) inc("atk_cansado");

        log("eleccion", A + " elige " + describir(op) + "."
                + (costoAtk > 0 ? " El #" + s.portador + " gasta " + costoAtk + " de energía." : ""));
        if (atkCansado)
            log("mal", "El #" + s.portador + " de " + A + " no tiene la energía que hace falta (" + s.portadorEnergia
                    + " de " + costoAtk + "): lo hace igual, con −" + r.malusAtkSinEnergia + ".");
        log("eleccion", D + " (#" + s.libreNum + ") elige " + describir(acc) + "."
                + (acc.tipo() == AccionDef.Tipo.DESCANSAR ? " Recupera +" + r.energiaDescanso + " de energía."
                : costo > 0 ? " Gasta " + costo + " de energía." : ""));
        if (cansado)
            log("mal", "El #" + s.libreNum + " de " + D + " no tiene energía: se mueve igual, pero cansado rinde menos.");
        int portadorNuevo = 0; // quien se queda con la pelota si cambia la posesion (0 = cualquiera)

        boolean presion = acc.tipo() == AccionDef.Tipo.PRESIONAR;
        int c = s.cover[ia];
        // presionar solo sirve si avanza: si pasa, patea o centra, juega antes de que llegue el controlado
        boolean leyo = s.afecta(acc, ia) || (presion && op.tipo() == Opcion.Tipo.AVANCE);
        jugada.tarde = presion && op.tipo() != Opcion.Tipo.AVANCE;
        if (jugada.tarde)
            log("info", "El #" + s.libreNum + " de " + D + " sale a presionar, pero el #" + s.portador + " de " + A + " juega antes de que llegue.");
        if (s.afecta(acc, ia)) c += s.pesoLibre(acc, r);
        if (leyo) {
            sumar("Jugadas leídas", eD);
            log("leyo", "¡" + D + " leyó la jugada!");
        }
        Persistente nuevoPers = presion ? null : new Persistente(acc.tipo(), acc.zona(), s.libreNum);

        boolean cambio = false, libre = false;
        int malus = s.malusPresion(acc, r); // presion del libre y/o defensor encima

        switch (op.tipo()) {
            case PASE -> {
                sumar("Pases intentados", eA);
                String destino = etiqueta(op.zona());
                if (s.offside[ia]) {
                    // fuera de juego: no hay tirada, tiro libre para el que defiende donde estaba el receptor
                    jugada.resultado = "offside";
                    inc("offside");
                    sumar("Fueras de juego", eA);
                    pos = op.zona();
                    portadorNuevo = numEn(s, op.zona());
                    log("mal", "🚩 ¡Fuera de juego! El receptor de " + destino
                            + " estaba más adelantado que el último defensor. Tiro libre para " + D + ".");
                    cambio = true;
                    break;
                }
                Pos corte = s.interpuesto(ia, acc);
                int dist = Situacion.distancia(s.pelota, op.zona());
                int u = r.umbralPase[Math.min(c, 3)];
                int m = malus + (corte != null ? r.malusPaseInterpuesto : 0);
                int vz = voz(eA, s.portador);
                int dm = s.bonusDesmarque(ia);
                int d = d10(), b = Prob.bonus(sa.pase()), t = d + b - m + vz + dm;
                String txt = (malus > 0 ? "presión" : "") + (malus > 0 && corte != null ? " + " : "")
                        + (corte != null ? "defensor en el camino" : "")
                        + (dm > 0 ? (malus > 0 || corte != null ? " + " : "") + "🏃 desmarque" : "");
                Tirada.Lado la = new Tirada.Lado(A, eA, dist >= 3 ? "Pase largo (por arriba)" : "Pase", d, b, vz - m + dm, conCapitan(eA, txt, vz, 0), t);
                Tirada.Lado lb = new Tirada.Lado("Dificultad", -1,
                        c == 0 ? "sin marca" : c + (c == 1 ? " defensor cubre" : " defensores cubren"), -1, 0, 0, "", u);
                pos = op.zona();
                if (t < u && c == 0 && corte != null) {
                    // nadie marcaba al receptor, pero el defensor del camino la intercepta
                    jugada.resultado = "pase_cortado";
                    jugada.corteEn = absoluta(corte);
                    portadorNuevo = acc.tipo() != AccionDef.Tipo.PRESIONAR && corte.equals(acc.zona())
                            ? s.libreNum : numEn(s, corte);
                    pos = corte;
                    sumar("Pelotas recuperadas", eD);
                    inc("pase_cortado");
                    log("mal", "Pase a " + destino + ": " + t + " vs " + u + " → ¡lo intercepta " + D + " en "
                                    + etiqueta(corte) + ", que estaba en el camino!",
                            new Tirada("Pase a " + destino, la, lb, false, "Interceptado en " + etiqueta(corte)));
                    cambio = true;
                } else if (t >= u) {
                    jugada.resultado = "pase_ok";
                    portador = s.numOpcion[ia];
                    sumar("Pases completados", eA);
                    inc("pase_ok");
                    log("ok", "Pase a " + destino + ": " + t + " vs " + u + " → completado.",
                            new Tirada("Pase a " + destino, la, lb, true, "Completado"));
                } else if (c > 0) {
                    jugada.resultado = "pase_cortado";
                    portadorNuevo = s.afecta(acc, ia) ? s.libreNum : numEn(s, op.zona());
                    sumar("Pelotas recuperadas", eD);
                    inc("pase_cortado");
                    log("mal", "Pase a " + destino + ": " + t + " vs " + u + " → ¡cortado! " + D + " recupera.",
                            new Tirada("Pase a " + destino, la, lb, false, "Cortado: recupera " + D));
                    cambio = true;
                } else {
                    jugada.resultado = "pase_libre";
                    inc("pase_libre_fallado");
                    log("libre", "Pase a " + destino + ": " + t + " vs " + u + " → impreciso, pelota libre.",
                            new Tirada("Pase a " + destino, la, lb, false, "Impreciso: pelota libre"));
                    libre = true;
                    perdioUltima = eA;
                }
            }
            case AVANCE -> {
                int n = c + (presion ? s.pesoLibre(acc, r) : 0) + s.encima; // el que esta encima lo sigue a donde vaya
                String destino = etiqueta(op.zona());
                if (n == 0) {
                    jugada.resultado = "avance_libre";
                    inc("avance_libre");
                    pos = op.zona();
                    log("ok", A + " avanza a " + destino + " sin oposición.");
                } else {
                    inc("duelos");
                    int vzA = voz(eA, s.portador);
                    int duA = n == 1 ? duelista(eA, s.portador) : 0; // Duelista: solo 1 contra 1
                    int da = d10(), ba = Prob.bonus(sa.regate()) + vm, ta = da + ba + vzA + duA; // + ventaja si venia de un control aereo
                    int ayuda = r.bonusDefensorExtra * (n - 1), mc = s.malusCansadoDuelo(acc, ia, r);
                    int ancla = s.bonusAncla(acc, ia, r); // Ancla: el controlado se quedo quieto en su casilla
                    // quien sale al duelo: el controlado si presiona o protege ahi; si no, el de la casilla o el que esta encima
                    int numDuelo = presion || s.afecta(acc, ia) ? s.libreNum
                            : numEn(s, op.zona()) != 0 ? numEn(s, op.zona()) : encimaNum(s);
                    int vzD = voz(eD, numDuelo), duD = n == 1 ? duelista(eD, numDuelo) : 0;
                    int tiD = titanes(eD, numDuelo);
                    int dd = d10(), bd = Prob.bonus(sd.defensa()), extra = ayuda - mc + ancla + vzD + duD + tiD, td = dd + bd + extra;
                    Tirada.Lado la = new Tirada.Lado(A, eA, "Regate", da, ba, vzA + duA, conCapitan(eA, duA > 0 ? "⚔ duelista" : "", vzA, 0), ta);
                    List<String> motivos = new ArrayList<>();
                    if (vzD > 0) motivos.add(etiquetaCapitan(eD));
                    if (duD > 0) motivos.add("⚔ duelista");
                    if (tiD > 0) motivos.add("Ⓒ titanes +" + tiD);
                    if (ayuda > 0) motivos.add("ayuda");
                    if (ancla > 0) motivos.add("⚓ ancla");
                    if (mc > 0) motivos.add("− cansado");
                    Tirada.Lado lb = new Tirada.Lado(D, eD, "Defensa", dd, bd, extra, String.join(" ", motivos), td);
                    String titulo = "Duelo en " + destino;
                    Afuera af = ta == td ? afueraPorEmpate(op.zona()) : Afuera.NO;
                    if (af != Afuera.NO) {
                        log("duelo", titulo + ": " + A + " " + ta + " vs " + D + " " + td + " → empate, la pelota se va afuera.",
                                new Tirada(titulo, la, lb, false, "Empate: se va afuera"));
                        if (af == Afuera.CORNER) darCorner(eA, op.zona());
                        else {
                            lateral(eD, op.zona());
                            portadorNuevo = 0;
                            cambio = true;
                        }
                        perdioUltima = null;
                    } else if (ta > td) {
                        jugada.resultado = "duelo_atk";
                        inc("duelos_ganados");
                        sumar("Duelos ganados", eA);
                        pos = op.zona();
                        log("duelo", titulo + ": " + A + " " + ta + " vs " + D + " " + td + " → gana " + A + " y avanza.",
                                new Tirada(titulo, la, lb, true, "Gana " + A + " y avanza"));
                    } else {
                        jugada.resultado = "duelo_def";
                        portadorNuevo = presion || s.afecta(acc, ia) ? s.libreNum
                                : s.encima > 0 ? encimaNum(s) : numEn(s, op.zona());
                        sumar("Duelos ganados", eD);
                        sumar("Pelotas recuperadas", eD);
                        String res = (ta == td ? "Empate: gana el defensor. " : "Gana " + D + ". ") + D + " recupera";
                        log("duelo", titulo + ": " + A + " " + ta + " vs " + D + " " + td + " → " + res + ".",
                                new Tirada(titulo, la, lb, false, res));
                        cambio = true;
                        perdioUltima = eA;
                    }
                }
                // Lateral: si paso (sin oposicion o ganando el duelo) y va por la banda hacia adelante, sigue de largo
                boolean paso = jugada.resultado.equals("avance_libre") || jugada.resultado.equals("duelo_atk");
                for (int k = 0; paso && k < r.casillasExtraLateral && sigueLateral(s, pos); k++) {
                    Pos z2 = new Pos(pos.fila() - 1, pos.col());
                    String d2 = etiqueta(z2);
                    jugada.lateral = absoluta(z2);
                    // los que estan en la casilla siguiente: los defensores parados ahi y el controlado si fue (o se quedo) ahi
                    boolean libreAhi = !presion && acc.zona() != null && acc.zona().equals(z2);
                    int otros = 0;
                    for (Defensor d : s.defensores) if (d.zona().equals(z2) && !d.rol().equals("encima")) otros++;
                    int n2 = otros + (libreAhi ? s.pesoLibre(acc, r) : 0);
                    if (n2 == 0) {
                        jugada.lateralResultado = "libre";
                        inc("lateral_libre");
                        pos = z2;
                        log("ok", "🏃 Lateral: el #" + s.portador + " de " + A + " sigue por la banda hasta " + d2 + ".");
                        continue;
                    }
                    inc("duelos");
                    inc("lateral_duelo");
                    int vzA = voz(eA, s.portador);
                    int duA = n2 == 1 ? duelista(eA, s.portador) : 0;
                    int da = d10(), ba = Prob.bonus(sa.regate()) + vm, ta = da + ba + vzA + duA;
                    int ayuda = r.bonusDefensorExtra * (n2 - 1);
                    int mc = libreAhi && cansado ? r.malusDefensaCansado : 0;
                    int ancla = libreAhi && s.libreAncla && acc.tipo() == AccionDef.Tipo.DESCANSAR ? r.bonusAnclaQuieto : 0;
                    int numDuelo = libreAhi ? s.libreNum : numEn(s, z2);
                    int vzD = voz(eD, numDuelo), duD = n2 == 1 ? duelista(eD, numDuelo) : 0;
                    int tiD = titanes(eD, numDuelo);
                    int dd = d10(), bd = Prob.bonus(sd.defensa()), extra = ayuda - mc + ancla + vzD + duD + tiD, td = dd + bd + extra;
                    Tirada.Lado la = new Tirada.Lado(A, eA, "Regate", da, ba, vzA + duA,
                            conCapitan(eA, duA > 0 ? "🏃 lateral + ⚔ duelista" : "🏃 lateral", vzA, 0), ta);
                    List<String> motivos = new ArrayList<>();
                    if (vzD > 0) motivos.add(etiquetaCapitan(eD));
                    if (duD > 0) motivos.add("⚔ duelista");
                    if (tiD > 0) motivos.add("Ⓒ titanes +" + tiD);
                    if (ayuda > 0) motivos.add("ayuda");
                    if (ancla > 0) motivos.add("⚓ ancla");
                    if (mc > 0) motivos.add("− cansado");
                    Tirada.Lado lb = new Tirada.Lado(D, eD, "Defensa", dd, bd, extra, String.join(" ", motivos), td);
                    String titulo = "Lateral: duelo en " + d2;
                    Afuera af = ta == td ? afueraPorEmpate(z2) : Afuera.NO;
                    if (af != Afuera.NO) {
                        jugada.lateralResultado = "afuera";
                        log("duelo", titulo + ": " + A + " " + ta + " vs " + D + " " + td + " → empate, la pelota se va afuera.",
                                new Tirada(titulo, la, lb, false, "Empate: se va afuera"));
                        if (af == Afuera.CORNER) darCorner(eA, z2);
                        else {
                            lateral(eD, z2);
                            portadorNuevo = 0;
                            cambio = true;
                        }
                        perdioUltima = null;
                        break;
                    } else if (ta > td) {
                        jugada.lateralResultado = "gana";
                        inc("duelos_ganados");
                        sumar("Duelos ganados", eA);
                        pos = z2;
                        log("duelo", titulo + ": " + A + " " + ta + " vs " + D + " " + td + " → gana " + A + " y sigue por la banda.",
                                new Tirada(titulo, la, lb, true, "Gana " + A + " y sigue"));
                    } else {
                        jugada.lateralResultado = "pierde";
                        pos = z2;
                        portadorNuevo = numDuelo;
                        sumar("Duelos ganados", eD);
                        sumar("Pelotas recuperadas", eD);
                        String res = (ta == td ? "Empate: gana el defensor. " : "Gana " + D + ". ") + D + " recupera";
                        log("duelo", titulo + ": " + A + " " + ta + " vs " + D + " " + td + " → " + res + ".",
                                new Tirada(titulo, la, lb, false, res));
                        cambio = true;
                        perdioUltima = eA;
                        break;
                    }
                }
            }
            case CENTRO -> {
                inc("centros");
                sumar("Centros", eA);
                Pos dest = op.zona();
                String destino = etiqueta(dest);
                int j = s.receptorCentro(ia);
                if (j >= 0) {
                    jugada.aereoAtkNum = s.numOpcion[j];
                    jugada.aereoAtkDesde = absoluta(s.opciones.get(j).zona());
                }
                if (registrar) {
                    // los que estan en offside no pueden ir a buscar el centro
                    for (int k = 0; k < s.opciones.size(); k++)
                        if (s.opciones.get(k).tipo() == Opcion.Tipo.PASE && s.offside[k] && s.corre[k] == null
                                && Situacion.distancia(s.opciones.get(k).zona(), dest) <= 1)
                            log("info", "🚩 El #" + s.numOpcion[k] + " está en offside: no puede ir a buscar el centro.");
                }
                int lejos = Situacion.distancia(s.pelota, dest) >= 3 ? r.malusCentroLejos : 0;
                int sinE = s.malusSinEnergia(ia);
                int vz = voz(eA, s.portador);
                int d = d10(), b = Prob.bonus(sa.pase()), t = d + b - lejos - sinE + vz;
                List<String> porQue = new ArrayList<>();
                if (lejos > 0) porQue.add("lejos");
                if (sinE > 0) porQue.add("sin energía");
                Tirada.Lado la = new Tirada.Lado(A, eA, "Centro", d, b, vz - (lejos + sinE), conCapitan(eA, String.join(" + ", porQue), vz, 0), t);
                Tirada.Lado lb = new Tirada.Lado("Dificultad", -1, "centro", -1, 0, 0, "", r.umbralCentro);
                pos = dest;
                if (t < r.umbralCentro) {
                    jugada.resultado = "centro_malo";
                    log("libre", "Centro a " + destino + ": " + t + " vs " + r.umbralCentro + " → sale mal, pelota libre.",
                            new Tirada("Centro a " + destino, la, lb, false, "Sale mal: pelota libre"));
                    libre = true;
                    perdioUltima = eA;
                    break;
                }
                log("ok", "Centro a " + destino + ": " + t + " vs " + r.umbralCentro + " → sale bien.",
                        new Tirada("Centro a " + destino, la, lb, true, "Sale bien"));
                // si el controlado marcaba justo al que va a buscar el centro, lo sigue: puede quedar 2 contra 1
                boolean sigue = j >= 0 && acc.tipo() == AccionDef.Tipo.MARCAR && acc.zona().equals(s.opciones.get(j).zona());
                int[] dc;
                int def2 = 0;
                if (sigue) {
                    int[] otro = s.defensorCentroSinLibre(ia);
                    if (otro != null) {
                        dc = otro;
                        def2 = s.libreNum;
                    } else {
                        dc = new int[]{acc.zona().fila(), acc.zona().col(), s.libreNum};
                    }
                    log("info", "El #" + s.libreNum + " de " + D + " sigue a su marca hasta " + destino
                            + (def2 != 0 ? ": quedan 2 contra 1." : "."));
                } else {
                    dc = s.defensorCentro(ia, acc);
                }
                if (dc != null) {
                    jugada.aereoDefNum = dc[2];
                    jugada.aereoDefDesde = absoluta(new Pos(dc[0], dc[1]));
                }
                if (def2 != 0) {
                    jugada.aereoDef2Num = def2;
                    jugada.aereoDef2Desde = absoluta(acc.zona());
                }
                if (j < 0) {
                    jugada.resultado = "centro_nadie";
                    portadorNuevo = dc != null ? dc[2] : 0;
                    sumar("Pelotas recuperadas", eD);
                    log("mal", "Ningún compañero llega a " + destino + ": la pelota es de " + D + ".");
                    cambio = true;
                    break;
                }
                // centro al area: el arquero puede salir a cortarlo segun donde cae (y si es un pelotazo, sale seguro)
                if (r.enArea(dest) && arqueroSaleAlCentro(eD, s.pelota, dest, puntoCentro)) {
                    jugada.arqueroSale = true;
                    if (arqueroCorta(sa, sd, eA, eD, s.numOpcion[j])) {
                        jugada.arqueroGana = true;
                        jugada.resultado = "centro_arquero";
                        saqueArquero = true;
                        pos = new Pos(0, dest.col());
                        portadorNuevo = 0;
                        sumar("Pelotas recuperadas", eD);
                        cambio = true;
                        break;
                    }
                }
                if (dc == null) {
                    jugada.resultado = "centro_ok";
                    portador = s.numOpcion[j];
                    sumar("Pases completados", eA);
                    log("ok", "El #" + s.numOpcion[j] + " de " + A + " la recibe solo en " + destino + ".");
                    break;
                }
                // los dos van a cabecear: el duelo aereo se juega el turno que viene
                jugada.resultado = "centro_aereo";
                Pos atkDesde = s.opciones.get(j).zona(), defDesde = new Pos(dc[0], dc[1]);
                int atkNum = s.numOpcion[j];
                // con el centro todos se desordenan alrededor de donde cae la pelota, como si se acomodaran para
                // cualquier jugada: los companeros quedan desparramados a 1, 2 o 3 casillas (no siempre todos) y los
                // defensores que quedan marcan a alguno o se paran en cualquier casilla cerca (a veces en la de la caida)
                portador = atkNum;
                List<Pos> comp = new ArrayList<>();
                List<Integer> compNum = new ArrayList<>();
                List<Integer> libresAtk = numeros();
                libresAtk.remove((Integer) atkNum);
                int maxComp = Math.min(nOpciones(eA, sa.vision()), libresAtk.size());
                int nComp = maxComp <= 1 ? maxComp : 1 + rnd.nextInt(maxComp);
                List<Pos> alrededor = new ArrayList<>(), cercaCaida = new ArrayList<>();
                for (int ff = 0; ff < r.filas; ff++)
                    for (int cc = 0; cc < r.columnas; cc++) {
                        Pos z = new Pos(ff, cc);
                        int dd = Situacion.distancia(z, dest);
                        if (dd >= 1 && dd <= 3) alrededor.add(z);
                        if (dd <= 2) cercaCaida.add(z);
                    }
                while (comp.size() < nComp && !alrededor.isEmpty()) {
                    Pos z = alrededor.get(rnd.nextInt(alrededor.size()));
                    if (Collections.frequency(comp, z) >= 2) {
                        alrededor.remove(z);
                        continue;
                    }
                    comp.add(z);
                    compNum.add(sacarPorPuesto(libresAtk, con, z));
                }
                List<Integer> libresDef = numeros();
                libresDef.remove((Integer) dc[2]);
                libresDef.remove((Integer) def2);
                int nDef = Math.min(libresDef.size(), rnd.nextInt(nComp + 2)); // de ninguno a uno mas que los companeros
                List<Defensor> quedan = new ArrayList<>();
                for (int k = 0; k < nDef; k++) {
                    boolean marca = !comp.isEmpty() && rnd.nextBoolean();
                    Pos z = marca ? comp.get(rnd.nextInt(comp.size())) : cercaCaida.get(rnd.nextInt(cercaCaida.size()));
                    long yaAhi = quedan.stream().filter(q -> q.zona().equals(z)).count();
                    if (yaAhi >= r.maxDefensoresPorCasilla) continue;
                    quedan.add(new Defensor(z, marca ? "marca" : "protege", false, sacarPorPuesto(libresDef, 1 - con, z)));
                }
                int vDef = (defDesde.equals(dest) ? r.ventajaAereo : 0) + (def2 != 0 ? r.bonusDefensorExtra : 0);
                aereo = new Aereo(dest, atkNum, atkDesde, dc[2], defDesde,
                        atkDesde.equals(dest) ? r.ventajaAereo : 0, vDef, quedan, comp, compNum, def2);
                inc("duelos_aereos");
                if (def2 != 0) inc("aereo_2vs1");
                log("duelo", "¡Duelo aéreo en " + destino + "! Va el #" + atkNum + " de " + A + " contra el #" + dc[2]
                        + (def2 != 0 ? " y el #" + def2 : "") + " de " + D + ". Se juega el próximo turno.");
                persistente = null;
                arrastre = new ArrayList<>();
                fase = Fase.AEREO;
                cerrarTurno();
                return;
            }
            case TIRO -> {
                inc("tiros");
                sumar("Tiros al arco", eA);
                // a donde patea y a donde se tira el arquero (zonas relativas al que ataca)
                if (zonaTiro < 0) zonaTiro = Bots.apuntar(this);
                if (zonaArquero < 0) zonaArquero = Bots.atajar(this);
                int colT = zonaTiro % 3;
                java.util.Set<Integer> tapadas = s.columnasTapadas(acc);
                jugada.zonaTiro = zonaAbs(zonaTiro);
                jugada.zonaArquero = zonaAbs(zonaArquero);
                jugada.colCruzada = colAbs(s.colCruzada());
                for (int t : tapadas) jugada.tapadas.add(colAbs(t));
                int[] malusCol = s.malusColumnas(acc);
                for (int k = 0; k < 3; k++) jugada.malusTapadas[colAbs(k)] = malusCol[k];

                int dist = r.malusTiro(s.pelota);
                int tapa = malusCol[colT]; // -1 por cada defensor que tapa ese lado (-2 si es Central)
                int presTiro = s.malusPresionTiro(acc, r); // en el area: -1 por el que presiona (si llega) y por cada uno encima
                // adivina la zona exacta: ataja seguro; la misma columna: solo Atajada (+1); otra columna: Atajada y Reflejos
                boolean adivina = zonaArquero == zonaTiro;
                int colsLejos = Math.abs(zonaArquero % 3 - colT);
                int gk = !adivina && colsLejos == 0 ? r.bonusArqueroColumna : 0;
                int sinE = s.malusSinEnergia(ia);
                int vzA = voz(eA, s.portador) + batutaTiro(eA, s.portador), vzK = voz(eD, 1), mur = muralla(eD);
                // mano a mano: nadie tapa ese lado ni lo presiona; ahi juega el Duelista (el que patea y el arquero)
                boolean manoAMano = tapa == 0 && presTiro == 0;
                int duA = manoAMano ? duelista(eA, s.portador) : 0, duK = manoAMano ? duelista(eD, 1) : 0;
                int vue = vuelo(eD, zonaTiro); // Vuelo: tiro a una esquina
                int baA = ballesta(eA, s.portador); // Ballesta cargada: la dispara en este tiro
                if (baA > 0) {
                    cargas[eA][s.portador] = 0;
                    haciaCarga[eA][s.portador] = 0;
                    inc("ballesta");
                }
                int dt = d10(), bt = Prob.bonus(sa.tiro()), tt = dt + bt - presTiro - dist - tapa - sinE + vzA + duA + baA;
                int dk = d10(), bk = Prob.bonus(ka.atajada()), tk = dk + bk + gk + vzK + mur + duK + vue;
                log("eleccion", A + " patea " + nombreZonaArco(zonaTiro)
                        + (colT == s.colCruzada() ? " (cruzado)" : colT == s.colRecta() ? " (recto)" : "")
                        + "; el arquero se tira " + nombreZonaArco(zonaArquero) + ".");
                List<String> motivos = new ArrayList<>();
                if (dist > 0) motivos.add("distancia");
                if (tapa > 0) motivos.add("defensor tapa ese lado");
                if (presTiro > 0) motivos.add(s.encima > 0 ? "marca encima" : "presión");
                if (sinE > 0) motivos.add("sin energía");
                if (duA > 0) motivos.add("⚔ duelista");
                if (baA > 0) motivos.add("🏹 ballesta");
                List<String> motK = new ArrayList<>();
                if (gk > 0) motK.add("adivinó el lado");
                if (duK > 0) motK.add("⚔ duelista");
                if (vue > 0) motK.add("🦅 vuelo");
                Tirada.Lado la = new Tirada.Lado(A, eA, "Tiro desde " + etiqueta(s.pelota), dt, bt,
                        vzA + duA + baA - (presTiro + dist + tapa + sinE), conCapitan(eA, String.join(" + ", motivos), vzA, 0), tt);
                Tirada.Lado lb = new Tirada.Lado("Arquero " + D, eD, "Atajada", dk, bk, gk + vzK + mur + duK + vue,
                        conCapitan(eD, String.join(" + ", motK), vzK, mur), tk);
                boolean gol = !adivina && tt > tk;
                if (!adivina && !gol) {
                    log("duelo", "Tiro: " + tt + " vs " + tk + " → " + (colsLejos > 0 ? "la ataja si llega." : "ataja el arquero."),
                            new Tirada("Tiro al arco", la, lb, false, colsLejos > 0 ? "La ataja si llega" : "Ataja el arquero"));
                    if (colsLejos > 0) gol = !llegaConReflejos(eD, colsLejos);
                }
                if (gol) {
                    jugada.resultado = "gol";
                    goles[eA]++;
                    inc("goles");
                    portador = 0;
                    if (tt > tk) log("gol", "Tiro: " + tt + " vs " + tk + " → ¡GOOOL de " + A + "! (" + goles[0] + " - " + goles[1] + ")",
                            new Tirada("Tiro al arco", la, lb, true, "¡GOL de " + A + "!"));
                    else log("gol", "🧤 El arquero no llega: ¡GOOOL de " + A + "! (" + goles[0] + " - " + goles[1] + ")");
                    con = eD;
                    pos = new Pos(2, rnd.nextInt(r.columnas));
                    persistente = null;
                    perdioUltima = null;
                    log("info", "Saca " + nombres[con] + " desde el medio.");
                    cerrarTurno();
                    return;
                }
                sumar("Atajadas", eD);
                if (adivina) log("duelo", "🧤 ¡El arquero adivinó la zona exacta: atajada!");
                switch (retencion(eD)) {
                    case RETIENE -> {
                        jugada.resultado = "atajada";
                        inc("arquero_retiene");
                        sumar("Pelotas recuperadas", eD);
                        cambio = true;
                        saqueArquero = true;
                        pos = new Pos(0, rnd.nextBoolean() ? 1 : 2);
                    }
                    case REBOTE -> {
                        jugada.resultado = "rebote";
                        inc("rebote");
                        // el rebote cae en zona de tiro (centro del area o la fila de adelante)
                        List<Integer> cols = new ArrayList<>(r.areaCols);
                        pos = new Pos(rnd.nextInt(2), cols.get(rnd.nextInt(cols.size())));
                        jugada.reboteEn = absoluta(pos);
                        libre = true;
                        perdioUltima = null; // el arquero no genera desventaja
                    }
                    case CORNER -> {
                        cornerTrasAtajada(eA, zonaTiro);
                        persistente = null;
                        arrastre = new ArrayList<>();
                        cerrarTurno();
                        return;
                    }
                }
            }
        }

        // el Recuperador no entra en un pase impreciso (pelota libre por un pase mal dado)
        int[] recu = libre && !"pase_libre".equals(jugada.resultado) ? recuperador(pos, enCancha(s, presion ? s.pelota : acc.zona())[0],
                enCancha(s, presion ? s.pelota : acc.zona())[1]) : null;
        if (recu != null) {
            libre = false;
            jugada.libreGana = recu[0];
            perdioUltima = null;
            if (recu[0] == con) portador = recu[1];
            else {
                cambio = true;
                portadorNuevo = recu[1];
                sumar("Pelotas recuperadas", recu[0]);
            }
        }
        if (libre) {
            inc("pelotas_libres");
            // los que estan en la casilla de la pelota o pegados a ella suman: estar bien parado sirve para los rebotes
            int cercaAtk = 0, cercaDef = 0;
            if (Situacion.distancia(s.pelota, pos) <= 1) cercaAtk++; // el que tiro o paso
            for (int k = 0; k < s.opciones.size(); k++)
                if (s.opciones.get(k).tipo() == Opcion.Tipo.PASE && s.corre[k] == null
                        && Situacion.distancia(s.opciones.get(k).zona(), pos) <= 1) cercaAtk++;
            for (Defensor d : s.defensores) if (Situacion.distancia(d.zona(), pos) <= 1) cercaDef++;
            Pos dondeLibre = presion ? s.pelota : acc.zona();
            if (Situacion.distancia(dondeLibre, pos) <= 1) cercaDef++;
            int[] cerca = new int[2];
            cerca[eA] = Math.min(cercaAtk, r.maxBonusCercaLibre);
            cerca[eD] = Math.min(cercaDef, r.maxBonusCercaLibre);

            // empate: cerca de la banda o del fondo la pelota se puede ir afuera; si no, se vuelve a tirar
            int d0, d1, m0, m1;
            Afuera af = Afuera.NO;
            boolean primera = true;
            do {
                d0 = rnd.nextInt(20) + 1;
                d1 = rnd.nextInt(20) + 1;
                m0 = perdioUltima != null && perdioUltima == 0 ? r.malusPelotaLibre : 0;
                m1 = perdioUltima != null && perdioUltima == 1 ? r.malusPelotaLibre : 0;
                if (primera && d0 - m0 + cerca[0] == d1 - m1 + cerca[1]) af = afueraPorEmpate(pos);
                primera = false;
            } while (af == Afuera.NO && d0 - m0 + cerca[0] == d1 - m1 + cerca[1]);
            int t0 = d0 - m0 + cerca[0], t1 = d1 - m1 + cerca[1];
            Tirada.Lado la = new Tirada.Lado(nombres[0], 0, "d20", d0, 0, cerca[0] - m0, textoLibre(cerca[0], m0), t0);
            Tirada.Lado lb = new Tirada.Lado(nombres[1], 1, "d20", d1, 0, cerca[1] - m1, textoLibre(cerca[1], m1), t1);
            if (af != Afuera.NO) {
                log("libre", "Pelota libre: Azul " + t0 + " vs Rojo " + t1 + " → empate, se va afuera.",
                        new Tirada("Pelota libre", la, lb, false, "Empate: se va afuera"));
                if (af == Afuera.CORNER) darCorner(eA, pos);
                else {
                    lateral(eD, pos);
                    portadorNuevo = 0;
                    cambio = true;
                }
                perdioUltima = null;
            } else {
                int ganador = t0 > t1 ? 0 : 1;
                jugada.libreGana = ganador;
                if (ganador == con && op.tipo() == Opcion.Tipo.PASE) portador = s.numOpcion[ia];
                log("libre", "Pelota libre: Azul " + t0 + " vs Rojo " + t1 + " → la agarra " + nombres[ganador] + ".",
                        new Tirada("Pelota libre", la, lb, ganador == 0, "La agarra " + nombres[ganador]));
                if (ganador != con) {
                    cambio = true;
                    sumar("Pelotas recuperadas", ganador);
                }
            }
        }

        if (cambio) {
            portador = portadorNuevo;
            con = 1 - con;
            pos = r.espejo(pos);
            persistente = null;
            inc("cambios_posesion");
            log("info", "Cambio de posesión: ahora ataca " + nombres[con] + ".");
        } else {
            boolean paseOk = "pase_ok".equals(jugada.resultado);
            // si el libre marcaba/protegia justo donde recibio, ahora queda encima del que tiene la pelota
            if (paseOk && nuevoPers != null && nuevoPers.zona().equals(op.zona())) nuevoPers = null;
            persistente = nuevoPers;
            if (nuevoPers != null)
                log("info", "El defensor de " + D + " se queda " + (nuevoPers.tipo() == AccionDef.Tipo.MARCAR
                        ? "marcando en " : "protegiendo ") + etiqueta(nuevoPers.zona()) + " también el próximo turno.");
            boolean soloDesmarcado = paseOk && s.desmarca[ia] && !r.enArea(op.zona());
            if (paseOk && jugada.desmarque)
                log("info", soloDesmarcado ? "🏃 El #" + s.numOpcion[ia] + " recibe solo: se sacó de encima a su marcador."
                        : "🏃 En el área su marcador lo alcanza: lo tiene encima el próximo turno.");
            arrastre = calcularArrastre(s, op, acc, paseOk && !soloDesmarcado);
            long enc = arrastre.stream().filter(d -> d.rol().equals("encima")).count();
            if (enc > 0)
                log("info", (enc == 1 ? "Un defensor de " : enc + " defensores de ") + D
                        + " lo venía" + (enc == 1 ? "" : "n") + " marcando y queda" + (enc == 1 ? "" : "n")
                        + " encima del que recibió.");
        }
        cerrarTurno();
    }

    // ------------------------------------------------------------------
    // Juego aereo
    // ------------------------------------------------------------------

    private enum Retencion { RETIENE, REBOTE, CORNER }

    /** Despues de atajar: Retencion + d10. Se la queda, da rebote (pelota libre) o, si sale muy mal, la manda al corner. */
    private Retencion retencion(int eD) {
        int vz = voz(eD, 1);
        int d = d10(), b = Prob.bonus(arqueros[eD].retencion()), t = d + b + vz;
        Tirada.Lado la = new Tirada.Lado("Arquero " + nombres[eD], eD, "Retención", d, b, vz, conCapitan(eD, "", vz, 0), t);
        Tirada.Lado lb = new Tirada.Lado("Dificultad", -1, "retener (≤" + r.retencionCorner + " córner)", -1, 0, 0, "", r.umbralRetencion);
        if (t >= r.umbralRetencion) {
            log("mal", "Retención: " + t + " vs " + r.umbralRetencion + " → el arquero se queda con la pelota y saca él.",
                    new Tirada("Retención del arquero", la, lb, true, "Se queda con la pelota"));
            return Retencion.RETIENE;
        }
        if (t <= r.retencionCorner) {
            log("info", "Retención: " + t + " (" + r.retencionCorner + " o menos) → se le escapa al córner.",
                    new Tirada("Retención del arquero", la, lb, false, "Se le escapa: córner"));
            return Retencion.CORNER;
        }
        log("libre", "Retención: " + t + " vs " + r.umbralRetencion + " → rebote, pelota libre.",
                new Tirada("Retención del arquero", la, lb, false, "Rebote: pelota libre"));
        return Retencion.REBOTE;
    }

    /** Se tiro a otra columna y gano con Atajada: Reflejos + d10 para llegar (mas dificil si se tiro al otro palo). */
    private boolean llegaConReflejos(int eD, int colsLejos) {
        int u = r.umbralReflejos[Math.min(colsLejos, r.umbralReflejos.length) - 1];
        int vz = voz(eD, 1), mur = muralla(eD);
        int d = d10(), b = Prob.bonus(arqueros[eD].reflejos()), t = d + b + vz + mur;
        boolean llega = t >= u;
        Tirada.Lado la = new Tirada.Lado("Arquero " + nombres[eD], eD, "Reflejos", d, b, vz + mur, conCapitan(eD, "", vz, mur), t);
        Tirada.Lado lb = new Tirada.Lado("Dificultad", -1, colsLejos == 1 ? "columna de al lado" : "el otro palo", -1, 0, 0, "", u);
        log(llega ? "duelo" : "ok", "Reflejos: " + t + " vs " + u + (llega ? " → ¡llega y ataja!" : " → no llega."),
                new Tirada("Reflejos del arquero", la, lb, llega, llega ? "Llega y ataja" : "No llega"));
        return llega;
    }

    /** El arquero ataja pero se le escapa: corner para el que pateo, del lado al que fue el tiro. */
    private void cornerTrasAtajada(int eA, int zonaTiro) {
        int col = zonaTiro % 3;
        int lado = col == 0 ? 0 : col == 2 ? r.columnas - 1 : (rnd.nextBoolean() ? 0 : r.columnas - 1);
        inc("corner_arquero_suelta");
        darCorner(eA, new Pos(0, lado));
    }

    private enum Afuera { NO, LATERAL, CORNER }

    /**
     * Empate en p (relativa al que ataca): con chance probAfuera la pelota se va.
     * En la linea de fondo rival (fila 0, incluye el area) es corner; en la banda, lateral. En el resto sigue en juego.
     */
    private Afuera afueraPorEmpate(Pos p) {
        boolean fondo = p.fila() == 0, banda = p.col() == 0 || p.col() == r.columnas - 1;
        if (!fondo && !banda) return Afuera.NO;
        if (rnd.nextDouble() >= r.probAfuera) return Afuera.NO;
        inc("empate_afuera");
        return fondo ? Afuera.CORNER : Afuera.LATERAL;
    }

    /** Corner para eA del lado de p (relativa a eA): la proxima fase es el corner. */
    private void darCorner(int eA, Pos p) {
        int lado = p.col() <= 1 ? 0 : r.columnas - 1;
        jugada.resultado = "corner";
        cornerLado = lado;
        pos = new Pos(0, lado);
        sumar("Corners", eA);
        fase = Fase.CORNER;
        log("info", "Córner para " + nombres[eA] + ".");
    }

    /** Saque de banda para el equipo e en p (relativa al que ataca ahora): la jugada arranca ahi, normal. El que llama cambia la posesion si hace falta. */
    private void lateral(int e, Pos p) {
        jugada.resultado = "lateral";
        inc("lateral_afuera");
        pos = p;
        log("info", "Lateral para " + nombres[e] + " en " + etiqueta(p) + ".");
    }

    /**
     * Centro al area (no el corner): el punto de la grilla fina adonde va define cuanto le cuesta salir al arquero
     * (area chica facil, borde del area nunca). Un pelotazo desde lejos lo sale a cortar seguro.
     */
    private boolean arqueroSaleAlCentro(int eD, Pos desde, Pos dest, Corner.Punto punto) {
        if (punto == null) punto = Bots.puntoCentro(this, dest);
        jugada.puntoCentro = puntoPantalla(punto);
        String donde = NOMBRE_FILA_CENTRO[punto.fila()];
        if (Situacion.distancia(desde, dest) >= r.distPelotazo) {
            inc("centro_pelotazo");
            log("info", "Pelotazo desde lejos al " + donde + ": el arquero de " + nombres[eD] + " lo ve venir y sale a cortarlo.");
            return true;
        }
        int u = r.umbralSalidaCentro[Math.min(punto.fila(), r.umbralSalidaCentro.length - 1)];
        if (u > 20) {
            log("ok", "Centro al " + donde + ": el arquero de " + nombres[eD] + " no llega a salir.");
            return false;
        }
        return arqueroSeUbica(eD, u);
    }

    /** Como se llama cada fila de la grilla fina del area (0 = la mas cerca del arco). */
    public static final String[] NOMBRE_FILA_CENTRO = {"área chica", "punto penal", "borde del área"};

    /** Centro al area: Posicionamiento + d10 contra el umbral para ver si el arquero sale a cortarlo. */
    private boolean arqueroSeUbica(int eD, int umbral) {
        int vz = voz(eD, 1);
        int d = d10(), b = Prob.bonus(arqueros[eD].posicionamiento()), t = d + b + vz;
        boolean sale = t >= umbral;
        Tirada.Lado la = new Tirada.Lado("Arquero " + nombres[eD], eD, "Posicionamiento", d, b, vz, conCapitan(eD, "", vz, 0), t);
        Tirada.Lado lb = new Tirada.Lado("Dificultad", -1, "salir", -1, 0, 0, "", umbral);
        log(sale ? "info" : "ok", "Posicionamiento del arquero de " + nombres[eD] + ": " + t + " vs " + umbral
                        + (sale ? " → sale a cortar." : " → se queda en el arco."),
                new Tirada("Posicionamiento", la, lb, sale, sale ? "Sale a cortar" : "Se queda en el arco"));
        return sale;
    }

    /** Sale el arquero a cortar un centro: Atajada contra el Salto del atacante (empate: gana el arquero). */
    private boolean arqueroCorta(Stats sa, Stats sd, int eA, int eD, int atkNum) {
        int vzK = voz(eD, 1), mur = muralla(eD), vzA = voz(eA, atkNum), tA = torre(eA, atkNum), daA = dominioAereo(eA);
        int duK = duelista(eD, 1), duA = duelista(eA, atkNum); // arquero contra uno solo: 1 contra 1
        int dk = d10(), bk = Prob.bonus(arqueros[eD].atajada()), tk = dk + bk + vzK + mur + duK;
        int da = d10(), ba = Prob.bonus(stats(eA, atkNum).salto()), ta = da + ba + vzA + tA + duA + daA;
        boolean gana = tk >= ta;
        Tirada.Lado la = new Tirada.Lado("Arquero " + nombres[eD], eD, "Atajada", dk, bk, vzK + mur + duK,
                conCapitan(eD, duK > 0 ? "⚔ duelista" : "", vzK, mur), tk);
        String txtA = tA > 0 && duA > 0 ? "🗼 torre + ⚔ duelista" : tA > 0 ? "🗼 torre" : duA > 0 ? "⚔ duelista" : "";
        if (daA > 0) txtA += (txtA.isEmpty() ? "" : " + ") + "Ⓒ dominio aéreo";
        Tirada.Lado lb = new Tirada.Lado(nombres[eA] + " #" + atkNum, eA, "Salto", da, ba, vzA + tA + duA + daA,
                conCapitan(eA, txtA, vzA, 0), ta);
        log(gana ? "mal" : "ok", "¡Sale el arquero de " + nombres[eD] + " a cortar! " + tk + " vs " + ta
                        + (gana ? " → la agarra." : " → no llega, sigue la jugada."),
                new Tirada("Sale el arquero", la, lb, gana, gana ? "El arquero la agarra" : "No llega"));
        if (gana) inc("arquero_corta");
        return gana;
    }

    /**
     * Pelota libre sin ventajas de cercania (en el aire), en pos: d20 contra d20. Devuelve el equipo que la agarra.
     * Si empatan cerca de la banda o del fondo, se puede ir afuera: lateral (devuelve el que defiende, la pelota queda en pos)
     * o corner (devuelve el que ataca y la proxima fase es el corner).
     */
    private int sorteoLibre(Integer perdio) {
        int d0, d1, m0, m1;
        Afuera af = Afuera.NO;
        boolean primera = true;
        do {
            d0 = rnd.nextInt(20) + 1;
            d1 = rnd.nextInt(20) + 1;
            m0 = perdio != null && perdio == 0 ? r.malusPelotaLibre : 0;
            m1 = perdio != null && perdio == 1 ? r.malusPelotaLibre : 0;
            if (primera && d0 - m0 == d1 - m1) af = afueraPorEmpate(pos);
            primera = false;
        } while (af == Afuera.NO && d0 - m0 == d1 - m1);
        int t0 = d0 - m0, t1 = d1 - m1, g = t0 > t1 ? 0 : 1;
        inc("pelotas_libres");
        Tirada.Lado la = new Tirada.Lado(nombres[0], 0, "d20", d0, 0, -m0, m0 > 0 ? "−" + m0 + " perdió la última" : "", t0);
        Tirada.Lado lb = new Tirada.Lado(nombres[1], 1, "d20", d1, 0, -m1, m1 > 0 ? "−" + m1 + " perdió la última" : "", t1);
        if (af != Afuera.NO) {
            log("libre", "Pelota libre: Azul " + t0 + " vs Rojo " + t1 + " → empate, se va afuera.",
                    new Tirada("Pelota libre", la, lb, false, "Empate: se va afuera"));
            if (af == Afuera.CORNER) {
                darCorner(con, pos);
                return con;
            }
            lateral(1 - con, pos);
            return 1 - con;
        }
        log("libre", "Pelota libre: Azul " + t0 + " vs Rojo " + t1 + " → la agarra " + nombres[g] + ".",
                new Tirada("Pelota libre", la, lb, g == 0, "La agarra " + nombres[g]));
        return g;
    }

    /** Cambia la posesion (pos en coordenadas del que atacaba). */
    private void cambiarPosesion(int portadorNuevo) {
        portador = portadorNuevo;
        con = 1 - con;
        pos = r.espejo(pos);
        persistente = null;
        arrastre = new ArrayList<>();
        rapidaDefs = null;
        inc("cambios_posesion");
        log("info", "Cambio de posesión: ahora ataca " + nombres[con] + ".");
    }

    private static int numEnLista(List<Pos> zonas, List<Integer> nums, Pos z) {
        for (int k = 0; k < zonas.size(); k++) if (zonas.get(k).equals(z)) return nums.get(k);
        return 0;
    }

    private static int defEn(List<Defensor> defs, Pos z) {
        for (Defensor d : defs) if (d.zona().equals(z)) return d.num();
        return 0;
    }

    private String describir(Aereo.Accion a) {
        return switch (a.tipo()) {
            case PASE -> "pase de cabeza a " + etiqueta(a.destino());
            case TIRO -> "cabezazo al arco";
            case CONTROL -> "control aéreo";
            case DESPEJE -> "despejar";
        };
    }

    /** Valida lo que eligio cada uno en el duelo aereo. */
    public boolean valida(Aereo.Accion a, boolean ataca) {
        if (a == null || aereo == null) return false;
        return switch (a.tipo()) {
            case PASE -> a.destino() != null && (ataca ? aereo.companeros().contains(a.destino())
                    : aereo.casillasDefensores().contains(a.destino()));
            case TIRO -> ataca && aereo.puedeRematar(r) && a.zona() >= -1 && a.zona() <= 5;
            case CONTROL -> ataca;
            case DESPEJE -> !ataca;
        };
    }

    /**
     * Resuelve el duelo aereo: los dos eligieron en secreto que hacer si lo ganan. Salto + d10 (+2 si ya estaba
     * en la casilla, -2 si quiere controlarla); empate = pelota libre; ganar por 2 o menos = su accion con -2.
     * zonaArquero: a donde se tira el arquero si hay cabezazo al arco (relativa al que ataca); -1 = la elige el bot.
     */
    public void resolverAereo(Aereo.Accion aa, Aereo.Accion ad, int zonaArquero) {
        if (terminado) throw new IllegalStateException("El partido terminó");
        if (fase != Fase.AEREO) throw new IllegalStateException("No hay ningún duelo aéreo");
        if (!valida(aa, true) || !valida(ad, false)) throw new IllegalArgumentException("Acción inválida en el duelo aéreo");
        eventos = new ArrayList<>();
        Aereo a = aereo;
        // el duelo es entre los dos que saltan: cada uno con sus stats
        Stats sa = stats(con, a.atkNum()), sd = stats(1 - con, a.defNum());
        int eA = con, eD = 1 - con;
        murallaActiva = capitanEnArea(eD, a.defensores(), a.defNum(), a.celda())
                || capitanEnArea(eD, List.of(), a.def2Num(), a.celda());
        String A = nombres[eA], D = nombres[eD], donde = etiqueta(a.celda());
        corrio = null;
        jugada = new Jugada(eA, Opcion.Tipo.CENTRO, absoluta(a.celda()), null, AccionDef.Tipo.PROTEGER, null);
        jugada.fase = "aereo";
        jugada.aereoAtkNum = a.atkNum();
        jugada.aereoDefNum = a.defNum();
        jugada.aereoDef2Num = a.def2Num();
        jugada.accionAtk = aa.tipo().name().toLowerCase();
        jugada.accionDef = ad.tipo().name().toLowerCase();
        inc("aereo_" + aa.tipo() + "_" + ad.tipo());
        log("eleccion", A + " (#" + a.atkNum() + ") elige " + describir(aa) + ".");
        log("eleccion", D + " (#" + a.defNum() + (a.def2Num() != 0 ? " y #" + a.def2Num() : "") + ") elige " + describir(ad) + ".");

        // el duelo: Salto contra Salto
        int mc = aa.tipo() == Aereo.Accion.Tipo.CONTROL ? r.malusControlAereo : 0;
        int vzA = voz(eA, a.atkNum()), vzD = voz(eD, a.defNum());
        int tA = torreAtk(a), tD = torreDef(a); // Torre: +bonusTorre al Salto
        int[] du = duelistaAereo(a); // Duelista: solo si es 1 contra 1
        int caA = dominioAereo(eA), caD = dominioAereo(eD); // capitan con Dominio aereo: +1 a todo el equipo
        int da = d10(), ba = Prob.bonus(sa.salto()), xa = a.ventajaAtk() - mc + vzA + tA + du[0] + caA, ta = da + ba + xa;
        int dd = d10(), bd = Prob.bonus(sd.salto()), xd = a.ventajaDef() + vzD + tD + du[1] + caD, td = dd + bd + xd;
        List<String> ma = new ArrayList<>();
        if (a.ventajaAtk() > 0) ma.add("ventaja");
        if (mc > 0) ma.add("control");
        String txtA = String.join(" − ", ma);
        if (tA > 0) txtA += (txtA.isEmpty() ? "" : " + ") + "🗼 torre";
        String txtD = (a.ventajaDef() > 0 ? (a.def2Num() != 0 ? "2 contra 1" : "ventaja") : "");
        if (tD > 0) txtD += (txtD.isEmpty() ? "" : " + ") + "🗼 torre";
        if (du[0] > 0) txtA += (txtA.isEmpty() ? "" : " + ") + "⚔ duelista";
        if (du[1] > 0) txtD += (txtD.isEmpty() ? "" : " + ") + "⚔ duelista";
        if (caA > 0) txtA += (txtA.isEmpty() ? "" : " + ") + "Ⓒ dominio aéreo";
        if (caD > 0) txtD += (txtD.isEmpty() ? "" : " + ") + "Ⓒ dominio aéreo";
        Tirada.Lado la = new Tirada.Lado(A + " #" + a.atkNum(), eA, "Salto", da, ba, xa, conCapitan(eA, txtA, vzA, 0), ta);
        Tirada.Lado lb = new Tirada.Lado(D + " #" + a.defNum() + (a.def2Num() != 0 ? " y #" + a.def2Num() : ""), eD, "Salto",
                dd, bd, xd, conCapitan(eD, txtD, vzD, 0), td);
        String titulo = "Duelo aéreo en " + donde;
        boolean cambio = false, libre = false, rapida = false;
        int portadorNuevo = 0;
        Integer perdio = null;
        fase = Fase.NORMAL;
        aereo = null;

        Afuera af = ta == td ? afueraPorEmpate(a.celda()) : Afuera.NO;
        if (af != Afuera.NO) {
            log("libre", titulo + ": " + ta + " vs " + td + " → empate, la pelota se va afuera.",
                    new Tirada(titulo, la, lb, false, "Empate: se va afuera"));
            if (af == Afuera.CORNER) darCorner(eA, a.celda());
            else {
                lateral(eD, a.celda());
                cambio = true;
            }
        } else if (ta == td) {
            jugada.resultado = "aereo_empate";
            log("libre", titulo + ": " + ta + " vs " + td + " → empate, nadie la toca limpia: pelota libre.",
                    new Tirada(titulo, la, lb, false, "Empate: pelota libre"));
            pos = a.celda();
            libre = true;
        } else {
            boolean ganaAtk = ta > td;
            int desv = Math.abs(ta - td) <= r.margenDesventaja ? r.desventajaAereo : 0;
            jugada.aereoGana = ganaAtk ? eA : eD;
            jugada.desventaja = desv > 0;
            sumar("Duelos aéreos ganados", ganaAtk ? eA : eD);
            log("duelo", titulo + ": " + ta + " vs " + td + " → gana " + (ganaAtk ? A : D)
                            + (desv > 0 ? " por poco (−" + desv + " a lo que haga)." : "."),
                    new Tirada(titulo, la, lb, ganaAtk, "Gana " + (ganaAtk ? A : D) + (desv > 0 ? " por poco" : "")));
            String txtDesv = desv > 0 ? "por poco" : "";
            if (ganaAtk) {
                switch (aa.tipo()) {
                    case PASE -> {
                        Pos dest = aa.destino();
                        jugada.destino = absoluta(dest);
                        int cover = 0;
                        for (Defensor d : a.defensores()) if (d.zona().equals(dest)) cover++;
                        int u = r.umbralPase[Math.min(cover, 3)];
                        int vz = voz(eA, a.atkNum());
                        int d = d10(), b = Prob.bonus(sa.cabezazo()), t = d + b - desv + vz;
                        Tirada.Lado pa = new Tirada.Lado(A + " #" + a.atkNum(), eA, "Pase de cabeza", d, b, vz - desv, conCapitan(eA, txtDesv, vz, 0), t);
                        Tirada.Lado pb = new Tirada.Lado("Dificultad", -1, cover == 0 ? "sin marca" : cover + " cubriendo", -1, 0, 0, "", u);
                        pos = dest;
                        if (t >= u) {
                            jugada.resultado = "pase_ok";
                            portador = numEnLista(a.companeros(), a.companerosNum(), dest);
                            log("ok", "Pase de cabeza a " + etiqueta(dest) + ": " + t + " vs " + u + " → lo recibe.",
                                    new Tirada("Pase de cabeza", pa, pb, true, "Completado"));
                            rapida = true;
                        } else if (cover > 0) {
                            jugada.resultado = "pase_cortado";
                            portadorNuevo = defEn(a.defensores(), dest);
                            log("mal", "Pase de cabeza a " + etiqueta(dest) + ": " + t + " vs " + u + " → ¡cortado!",
                                    new Tirada("Pase de cabeza", pa, pb, false, "Cortado: recupera " + D));
                            cambio = true;
                        } else {
                            jugada.resultado = "pase_libre";
                            log("libre", "Pase de cabeza a " + etiqueta(dest) + ": " + t + " vs " + u + " → impreciso.",
                                    new Tirada("Pase de cabeza", pa, pb, false, "Impreciso: pelota libre"));
                            libre = true;
                            perdio = eA;
                        }
                    }
                    case TIRO -> {
                        inc("tiros");
                        inc("cabezazos");
                        sumar("Tiros al arco", eA);
                        int zt = aa.zona() >= 0 ? aa.zona() : Bots.apuntarCabeza(this, a.celda());
                        int zk = zonaArquero >= 0 ? zonaArquero : Bots.atajarCabeza(this, a.celda());
                        int cruz = a.celda().col() <= 1 ? 2 : 0;
                        jugada.zonaTiro = zonaAbs(zt);
                        jugada.zonaArquero = zonaAbs(zk);
                        jugada.colCruzada = colAbs(cruz);
                        boolean adivina = zk == zt; // adivina la zona exacta: ataja seguro
                        int colsLejos = Math.abs(zk % 3 - zt % 3);
                        int gk = !adivina && colsLejos == 0 ? r.bonusArqueroColumna : 0;
                        int vzK = voz(eD, 1), mur = muralla(eD); // vzA: la Voz de mando del que cabecea (de arriba)
                        int dt = d10(), bt = Prob.bonus(sa.cabezazo()), tt = dt + bt - desv + vzA;
                        int vue = vuelo(eD, zt); // Vuelo: cabezazo a una esquina
                        int dk = d10(), bk = Prob.bonus(arqueros[eD].atajada()), tk = dk + bk + gk + vzK + mur + vue;
                        log("eleccion", "Cabecea " + nombreZonaArco(zt) + "; el arquero se tira " + nombreZonaArco(zk) + ".");
                        Tirada.Lado ra = new Tirada.Lado(A + " #" + a.atkNum(), eA, "Cabezazo", dt, bt, vzA - desv, conCapitan(eA, txtDesv, vzA, 0), tt);
                        Tirada.Lado rb = new Tirada.Lado("Arquero " + D, eD, "Atajada", dk, bk, gk + vzK + mur + vue,
                                conCapitan(eD, gk > 0 && vue > 0 ? "adivinó el lado + 🦅 vuelo" : gk > 0 ? "adivinó el lado"
                                        : vue > 0 ? "🦅 vuelo" : "", vzK, mur), tk);
                        boolean gol = !adivina && tt > tk;
                        if (!adivina && !gol) {
                            log("duelo", "Cabezazo: " + tt + " vs " + tk + " → " + (colsLejos > 0 ? "la ataja si llega." : "ataja el arquero."),
                                    new Tirada("Cabezazo al arco", ra, rb, false, colsLejos > 0 ? "La ataja si llega" : "Ataja el arquero"));
                            if (colsLejos > 0) gol = !llegaConReflejos(eD, colsLejos);
                        }
                        if (gol) {
                            jugada.resultado = "gol";
                            goles[eA]++;
                            inc("goles");
                            inc("goles_cabeza");
                            if (tt > tk) log("gol", "Cabezazo: " + tt + " vs " + tk + " → ¡GOOOL de cabeza de " + A + "! ("
                                    + goles[0] + " - " + goles[1] + ")", new Tirada("Cabezazo al arco", ra, rb, true, "¡GOL de " + A + "!"));
                            else log("gol", "🧤 El arquero no llega: ¡GOOOL de cabeza de " + A + "! ("
                                    + goles[0] + " - " + goles[1] + ")");
                            portador = 0;
                            con = eD;
                            pos = new Pos(2, rnd.nextInt(r.columnas));
                            persistente = null;
                            perdioUltima = null;
                            log("info", "Saca " + nombres[con] + " desde el medio.");
                            cerrarTurno();
                            return;
                        }
                        sumar("Atajadas", eD);
                        if (adivina) log("duelo", "🧤 ¡El arquero adivinó la zona exacta: atajada!");
                        switch (retencion(eD)) {
                            case RETIENE -> {
                                jugada.resultado = "atajada";
                                pos = new Pos(0, rnd.nextBoolean() ? 1 : 2);
                                cambio = true;
                                saqueArquero = true;
                            }
                            case REBOTE -> {
                                jugada.resultado = "rebote";
                                List<Integer> cols = new ArrayList<>(r.areaCols);
                                pos = new Pos(rnd.nextInt(2), cols.get(rnd.nextInt(cols.size())));
                                jugada.reboteEn = absoluta(pos);
                                libre = true;
                            }
                            case CORNER -> cornerTrasAtajada(eA, zt);
                        }
                    }
                    case CONTROL -> {
                        jugada.resultado = "control";
                        pos = a.celda();
                        portador = a.atkNum();
                        ventajaMover = r.bonusTrasControl;
                        log("ok", "El #" + a.atkNum() + " de " + A + " la baja con el pecho y se queda con la pelota en " + donde
                                + ": el próximo turno tiene +" + r.bonusTrasControl + " para moverse.");
                        rapida = true;
                    }
                    default -> throw new IllegalStateException();
                }
            } else {
                switch (ad.tipo()) {
                    case PASE -> {
                        Pos dest = ad.destino();
                        jugada.destino = absoluta(dest);
                        int cover = 0;
                        for (Pos c : a.companeros()) if (c.equals(dest)) cover++;
                        int u = r.umbralPase[Math.min(cover, 3)];
                        int vz = voz(eD, a.defNum());
                        int d = d10(), b = Prob.bonus(sd.cabezazo()), t = d + b - desv + vz;
                        Tirada.Lado pa = new Tirada.Lado(D + " #" + a.defNum(), eD, "Pase de cabeza", d, b, vz - desv, conCapitan(eD, txtDesv, vz, 0), t);
                        Tirada.Lado pb = new Tirada.Lado("Dificultad", -1, cover == 0 ? "sin marca" : cover + " cubriendo", -1, 0, 0, "", u);
                        pos = dest;
                        if (t >= u) {
                            jugada.resultado = "def_pase_ok";
                            portadorNuevo = defEn(a.defensores(), dest);
                            log("ok", "Pase de cabeza de " + D + " a " + etiqueta(dest) + ": " + t + " vs " + u + " → se la queda " + D + ".",
                                    new Tirada("Pase de cabeza", pa, pb, true, "Completado: es de " + D));
                            sumar("Pelotas recuperadas", eD);
                            cambio = true;
                        } else if (cover > 0) {
                            jugada.resultado = "def_pase_cortado";
                            portador = numEnLista(a.companeros(), a.companerosNum(), dest);
                            log("mal", "Pase de cabeza de " + D + " a " + etiqueta(dest) + ": " + t + " vs " + u + " → la corta " + A + ".",
                                    new Tirada("Pase de cabeza", pa, pb, false, "Cortado: sigue " + A));
                            rapida = true;
                        } else {
                            jugada.resultado = "def_pase_libre";
                            log("libre", "Pase de cabeza de " + D + ": " + t + " vs " + u + " → impreciso.",
                                    new Tirada("Pase de cabeza", pa, pb, false, "Impreciso: pelota libre"));
                            libre = true;
                        }
                    }
                    case DESPEJE -> {
                        int vz = voz(eD, a.defNum());
                        int d = d10(), b = Prob.bonus(sd.cabezazo()), t = d + b - desv + vz;
                        boolean enArea = r.enArea(a.celda());
                        Tirada.Lado pa = new Tirada.Lado(D + " #" + a.defNum(), eD, "Despeje", d, b, vz - desv, conCapitan(eD, txtDesv, vz, 0), t);
                        int lado = a.celda().col() <= 1 ? 0 : r.columnas - 1;
                        if (t <= r.despejeCorto) {
                            // la saca corta: cae en una casilla vecina y se pelea
                            List<Pos> vec = new ArrayList<>();
                            for (int f = 0; f < r.filas; f++)
                                for (int c = 0; c < r.columnas; c++)
                                    if (Situacion.distancia(new Pos(f, c), a.celda()) == 1) vec.add(new Pos(f, c));
                            pos = vec.get(rnd.nextInt(vec.size()));
                            jugada.resultado = "despeje_corto";
                            log("libre", "Despeje: " + t + " (" + r.despejeCorto + " o menos) → la saca corta, cae en "
                                    + etiqueta(pos) + ": pelota libre.", new Tirada("Despeje", pa, despejeLado(), false, "Corto: pelota libre"));
                            libre = true;
                        } else if (t < r.despejeLargo && enArea) {
                            jugada.resultado = "corner";
                            cornerLado = lado;
                            pos = new Pos(0, lado);
                            log("info", "Despeje: " + t + " → la manda al córner. Córner para " + A + ".",
                                    new Tirada("Despeje", pa, despejeLado(), true, "Al córner"));
                            sumar("Corners", eA);
                            fase = Fase.CORNER;
                        } else {
                            // lateral para el que ataca: por la banda mas cercana (un despeje largo de afuera del area, mas lejos)
                            int fila = a.celda().fila() + (t >= r.despejeLargo && !enArea ? 1 : 0);
                            pos = new Pos(Math.min(r.filas - 1, fila), lado);
                            jugada.resultado = "lateral";
                            portador = 0;
                            log("info", "Despeje: " + t + " → la saca por la banda. Lateral para " + A + " en " + etiqueta(pos) + ".",
                                    new Tirada("Despeje", pa, despejeLado(), true, t >= r.despejeLargo ? "Largo: lateral" : "Lateral"));
                        }
                        jugada.destino = absoluta(pos);
                    }
                    default -> throw new IllegalStateException();
                }
            }
        }
        if (libre) {
            // los que estaban en el duelo aereo y alrededor
            Map<Integer, Pos> enAtk = new HashMap<>(), enDef = new HashMap<>();
            enAtk.put(a.atkNum(), a.celda());
            for (int i = 0; i < a.companeros().size(); i++) enAtk.putIfAbsent(a.companerosNum().get(i), a.companeros().get(i));
            enDef.put(a.defNum(), a.celda());
            if (a.def2Num() != 0) enDef.put(a.def2Num(), a.celda());
            for (Defensor d : a.defensores()) if (d.num() != 0) enDef.putIfAbsent(d.num(), d.zona());
            int[] recu = "pase_libre".equals(jugada.resultado) ? null : recuperador(pos, enAtk, enDef); // no en un pase de cabeza impreciso
            int g = recu != null ? recu[0] : sorteoLibre(perdio);
            jugada.libreGana = g;
            if (g != con) {
                cambio = true;
                portadorNuevo = recu != null ? recu[1] : 0;
                sumar("Pelotas recuperadas", g);
            } else {
                portador = recu != null ? recu[1] : 0;
            }
        }
        if (cambio) {
            cambiarPosesion(portadorNuevo);
        } else if (rapida) {
            // jugada rapida: todos quedan donde estaban; el que gano el duelo queda en la casilla
            rapidaDefs = new ArrayList<>(a.defensores());
            rapidaDefs.add(new Defensor(a.celda(), "protege", false, a.defNum()));
            if (a.def2Num() != 0) rapidaDefs.add(new Defensor(a.celda(), "protege", false, a.def2Num()));
            rapidaComp = new ArrayList<>(a.companeros());
            rapidaCompNum = new ArrayList<>(a.companerosNum());
            rapidaComp.add(a.celda());
            rapidaCompNum.add(a.atkNum());
            log("info", "⚡ Jugada rápida: todos quedan donde estaban.");
        }
        persistente = null;
        arrastre = new ArrayList<>();
        cerrarTurno();
    }

    private Tirada.Lado despejeLado() {
        return new Tirada.Lado("Tabla", -1, "≤" + r.despejeCorto + " libre · " + (r.despejeCorto + 1) + "-" + (r.despejeLargo - 1)
                + " córner/lateral · " + r.despejeLargo + "+ largo", -1, 0, 0, "", r.despejeCorto + 1);
    }

    // ------------------------------------------------------------------
    // Corner
    // ------------------------------------------------------------------

    /** Arma el corner: de 1 a 3 atacantes y de 1 a 3 defensores en la grilla fina del area; los defensores tienden a pegarse. */
    private Corner generarCorner() {
        List<Corner.Punto> libres = new ArrayList<>();
        for (int f = 0; f < r.cornerFilas; f++) for (int c = 0; c < r.cornerCols; c++) libres.add(new Corner.Punto(f, c));
        Collections.shuffle(libres, rnd);
        int nA = 1 + rnd.nextInt(3), nD = 1 + rnd.nextInt(3);
        List<Corner.Punto> atk = new ArrayList<>();
        for (int k = 0; k < nA; k++) atk.add(libres.remove(0));
        List<Corner.Punto> def = new ArrayList<>();
        for (int k = 0; k < nD; k++) {
            Corner.Punto obj = atk.get(k % nA);
            Corner.Punto elegido = null;
            if (rnd.nextDouble() < 0.75) // se pega a su marca
                for (Corner.Punto p : libres) if (p.distancia(obj) <= 1) { elegido = p; break; }
            if (elegido == null) elegido = libres.get(0);
            libres.remove(elegido);
            def.add(elegido);
        }
        // el que patea sale de la esquina; los que cabecean, de los que juegan cerca del area (la plantilla)
        List<Integer> na = numeros(), nd = numeros();
        pos = new Pos(0, cornerLado);
        // si la plantilla tiene pateador, patea el; si no, el que juega mas cerca de esa esquina
        int fijo = planteles[con].pateador;
        int pateador = fijo != 0 && na.remove((Integer) fijo) ? fijo : sacarPorPuesto(na, con, pos);
        portador = pateador;
        List<Integer> numA = new ArrayList<>(), numD = new ArrayList<>();
        for (Corner.Punto p : atk) numA.add(sacarPorPuesto(na, con, enArea(p)));
        for (Corner.Punto p : def) numD.add(sacarPorPuesto(nd, 1 - con, enArea(p)));
        return new Corner(cornerLado, atk, numA, def, numD, rnd.nextInt(nD), pateador);
    }

    /** Casilla del area (fila 0, relativa al que ataca) que corresponde a un punto de la grilla fina del corner. */
    private Pos enArea(Corner.Punto p) {
        List<Integer> cols = new ArrayList<>(new java.util.TreeSet<>(r.areaCols));
        return new Pos(0, cols.get(Math.min(cols.size() - 1, p.col() * cols.size() / r.cornerCols)));
    }

    /** El punto como se ve en la pantalla (fila 0 = arriba): para el que ataca hacia abajo se da vuelta. */
    public int[] puntoPantalla(Corner.Punto p) {
        return con == 0 ? new int[]{p.fila(), p.col()} : new int[]{r.cornerFilas - 1 - p.fila(), r.cornerCols - 1 - p.col()};
    }

    public Corner.Punto puntoDesdePantalla(int f, int c) {
        return con == 0 ? new Corner.Punto(f, c) : new Corner.Punto(r.cornerFilas - 1 - f, r.cornerCols - 1 - c);
    }

    /**
     * Patea el corner: el que ataca elige a que compañero (k); el que defiende puede mover a su defensor 1 punto (o null).
     * El centro se tira con Pase contra 8 / 11 / 13 segun cuantos defensores esten pegados al receptor.
     * Si sale bien, siempre hay duelo aereo (el turno siguiente): contra el pegado, o contra el mas cercano si nadie lo marca.
     */
    public void resolverCorner(int k, Corner.Punto mover) {
        if (terminado) throw new IllegalStateException("El partido terminó");
        if (fase != Fase.CORNER) throw new IllegalStateException("No hay ningún córner");
        Corner cn = corner;
        if (k < 0 || k >= cn.atacantes().size()) throw new IllegalArgumentException("Receptor inválido");
        Corner.Punto ctrl = cn.defensores().get(cn.controlado());
        if (mover != null && (mover.distancia(ctrl) > 1 || mover.fila() < 0 || mover.fila() >= r.cornerFilas
                || mover.col() < 0 || mover.col() >= r.cornerCols)) throw new IllegalArgumentException("Movimiento inválido");
        eventos = new ArrayList<>();
        Stats sa = atk(), sd = def();
        int eA = con, eD = 1 - con;
        String A = nombres[eA], D = nombres[eD];
        corrio = null;
        // Muralla: en el corner todos los que defienden estan en el area
        murallaActiva = planteles[eD].capitanNum == 1 || cn.defNums().contains(planteles[eD].capitanNum);
        List<Corner.Punto> defs = new ArrayList<>(cn.defensores());
        if (mover != null) defs.set(cn.controlado(), mover);
        Corner.Punto rec = cn.atacantes().get(k);
        int recNum = cn.atkNums().get(k);
        Pos celda = rec.casilla();
        jugada = new Jugada(eA, Opcion.Tipo.CENTRO, absoluta(pos), absoluta(celda), AccionDef.Tipo.PROTEGER, null);
        jugada.fase = "corner";
        jugada.cornerReceptor = puntoPantalla(rec);
        jugada.cornerMovio = mover == null ? null : puntoPantalla(mover);
        jugada.aereoAtkNum = recNum;
        inc("corners");
        log("eleccion", A + " patea el córner al #" + recNum + ".");
        int ctrlNum = cn.defNums().get(cn.controlado());
        log("eleccion", D + " (#" + ctrlNum + ") " + (mover == null || mover.equals(ctrl) ? "se queda donde está." : "se mueve un paso."));

        int peg = Corner.pegados(rec, defs);
        int u = r.umbralCorner[Math.min(peg, r.umbralCorner.length - 1)];
        int vz = voz(eA, portador);
        int d = d10(), b = Prob.bonus(sa.pelotaParada()), t = d + b + vz;
        Tirada.Lado la = new Tirada.Lado(A, eA, "Pelota parada", d, b, vz, conCapitan(eA, "", vz, 0), t);
        Tirada.Lado lb = new Tirada.Lado("Dificultad", -1, peg == 0 ? "receptor solo" : peg + " pegado" + (peg == 1 ? "" : "s"), -1, 0, 0, "", u);
        pos = celda;
        boolean cambio = false;
        int portadorNuevo = 0;
        fase = Fase.NORMAL;
        corner = null;
        if (t < u) {
            jugada.resultado = "corner_malo";
            log("libre", "Córner: " + t + " vs " + u + " → sale mal, pelota libre en el área.",
                    new Tirada("Córner", la, lb, false, "Sale mal: pelota libre"));
            Map<Integer, Pos> enAtk = new HashMap<>(), enDef = new HashMap<>();
            for (int i = 0; i < cn.atacantes().size(); i++) enAtk.putIfAbsent(cn.atkNums().get(i), cn.atacantes().get(i).casilla());
            for (int i = 0; i < cn.defensores().size(); i++) enDef.putIfAbsent(cn.defNums().get(i), cn.defensores().get(i).casilla());
            int[] recu = recuperador(pos, enAtk, enDef);
            int g = recu != null ? recu[0] : sorteoLibre(eA);
            jugada.libreGana = g;
            if (g != con) {
                cambio = true;
                if (recu != null) portadorNuevo = recu[1];
            } else portador = recu != null ? recu[1] : recNum;
        } else {
            log("ok", "Córner: " + t + " vs " + u + " → sale bien hacia el #" + recNum + ".",
                    new Tirada("Córner", la, lb, true, "Sale bien"));
            int uSale = rec.fila() == 0 ? r.umbralPosicionamientoAreaChica : r.umbralPosicionamiento;
            if (arqueroSeUbica(eD, uSale)) {
                jugada.arqueroSale = true;
                if (arqueroCorta(sa, sd, eA, eD, recNum)) {
                    jugada.arqueroGana = true;
                    jugada.resultado = "corner_arquero";
                    saqueArquero = true;
                    pos = new Pos(0, celda.col());
                    sumar("Pelotas recuperadas", eD);
                    cambio = true;
                }
            }
            if (!cambio) {
                // siempre hay duelo aereo: contra el pegado (con ayuda si son dos) o contra el mas cercano
                int mejor = 0;
                for (int i = 1; i < defs.size(); i++) if (defs.get(i).distancia(rec) < defs.get(mejor).distancia(rec)) mejor = i;
                int defNum = cn.defNums().get(mejor);
                int vAtk = peg == 0 ? r.ventajaAereo : 0;
                int vDef = peg > 1 ? r.bonusDefensorExtra * (peg - 1) : 0;
                List<Defensor> quedan = new ArrayList<>();
                for (int i = 0; i < defs.size(); i++)
                    if (i != mejor) quedan.add(new Defensor(defs.get(i).casilla(), "protege", false, cn.defNums().get(i)));
                List<Pos> comp = new ArrayList<>();
                List<Integer> compNum = new ArrayList<>();
                for (int i = 0; i < cn.atacantes().size(); i++)
                    if (i != k) {
                        comp.add(cn.atacantes().get(i).casilla());
                        compNum.add(cn.atkNums().get(i));
                    }
                aereo = new Aereo(celda, recNum, celda, defNum, defs.get(mejor).casilla(), vAtk, vDef, quedan, comp, compNum, 0);
                jugada.aereoDefNum = defNum;
                jugada.resultado = "corner_aereo";
                fase = Fase.AEREO;
                log("duelo", "¡Duelo aéreo en " + etiqueta(celda) + "! El #" + recNum + " de " + A + " contra el #" + defNum + " de " + D
                        + (peg == 0 ? " (nadie lo marcaba: +" + r.ventajaAereo + " para " + A + ")"
                        : peg > 1 ? " (con ayuda: +" + vDef + " para " + D + ")" : "") + ". Se juega el próximo turno.");
            }
        }
        if (cambio) cambiarPosesion(portadorNuevo);
        persistente = null;
        arrastre = new ArrayList<>();
        cerrarTurno();
    }

    private static String textoLibre(int cerca, int malus) {
        List<String> l = new ArrayList<>();
        if (cerca > 0) l.add("+" + cerca + (cerca == 1 ? " jugador cerca" : " jugadores cerca"));
        if (malus > 0) l.add("−" + malus + " perdió la última");
        return String.join(", ", l);
    }

    /**
     * Que defensores siguen en la proxima situacion (si no cambio la posesion), para que la defensa no "desaparezca":
     * - los que marcaban/protegian donde se recibio el pase quedan encima del que tiene la pelota
     *   (salvo que se haya desmarcado afuera del area: ahi se queda solo, paseOk llega en false);
     * - en el ultimo tercio (cerca del arco que defienden) los que ya estaban ahi se quedan en su lugar.
     */
    private List<Defensor> calcularArrastre(Situacion s, Opcion op, AccionDef acc, boolean paseOk) {
        List<Defensor> l = new ArrayList<>();
        if (paseOk) {
            for (Defensor d : s.defensores)
                if (d.zona().equals(op.zona())) l.add(new Defensor(pos, "encima", false, d.num())); // incluido el ultimo hombre
            if (acc.tipo() != AccionDef.Tipo.PRESIONAR && op.zona().equals(acc.zona()))
                l.add(new Defensor(pos, "encima", false, s.libreNum));
        }
        if (pos.fila() <= r.filaMaxOffside) {
            for (Defensor d : s.defensores) {
                if (d.zona().equals(pos) || d.rol().equals("ultimo") || d.persistente()) continue;
                if (d.zona().fila() > r.filaMaxOffside) continue;
                // solo se queda si sigue siendo util: cerca de la pelota o en el centro del area; si no, se reubica
                if (Situacion.distancia(d.zona(), pos) > 1 && !r.enZonaTiro(d.zona())) continue;
                // ya no marca a nadie en particular (los receptores cambian): se queda protegiendo su casilla
                l.add(new Defensor(d.zona(), "protege", false, d.num()));
            }
        }
        return l;
    }

    private void cerrarTurno() {
        // recuperan energia (hasta el maximo) solo los que estuvieron en juego este turno, menos el que corrio
        for (int e = 0; e < 2; e++) {
            for (int n : presentes[e]) {
                if (n < r.primerNumero() || n >= energia[e].length) continue;
                if (corrio != null && corrio[0] == e && corrio[1] == n) continue;
                energia[e][n] = Math.min(r.energiaMax, energia[e][n] + r.energiaPorTurno);
            }
            presentes[e].clear();
        }
        corrio = null;
        turno++;
        if (turno >= r.turnosPartido) {
            terminado = true;
            String res = goles[0] == goles[1] ? "Empate" : "Gana " + (goles[0] > goles[1] ? nombres[0] : nombres[1]);
            log("fin", "Final del partido: Azul " + goles[0] + " - " + goles[1] + " Rojo. " + res + ".");
            return;
        }
        if (fase == Fase.NORMAL) sit = generar();
        else if (fase == Fase.CORNER) corner = generarCorner();
        marcarPresentes();
    }

    /** Los que juegan el corner o el duelo aereo de este turno tambien estan en juego (recuperan energia al cerrarlo). */
    private void marcarPresentes() {
        if (fase == Fase.AEREO && aereo != null) {
            presentes[con].add(aereo.atkNum());
            presentes[con].addAll(aereo.companerosNum());
            presentes[1 - con].add(aereo.defNum());
            if (aereo.def2Num() != 0) presentes[1 - con].add(aereo.def2Num());
            for (Defensor d : aereo.defensores()) if (d.num() != 0) presentes[1 - con].add(d.num());
        } else if (fase == Fase.CORNER && corner != null) {
            presentes[con].add(corner.pateador());
            presentes[con].addAll(corner.atkNums());
            presentes[1 - con].addAll(corner.defNums());
        }
    }
}
