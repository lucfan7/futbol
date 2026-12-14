package futbol.motor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Lo que hay en la cancha en un turno: pelota, flechas del atacante y defensores ya ubicados. */
public class Situacion {
    public final Pos pelota;
    public final List<Opcion> opciones;
    /** cover[i] = cuantos defensores visibles cubren la opcion i. */
    public final int[] cover;
    public final List<Defensor> defensores;
    /** Donde arranca el turno el defensor libre (el que se controla): una casilla vecina a la pelota. */
    public final Pos libre;
    /** Fila (relativa al atacante) del defensor mas atrasado, contando al libre: la linea del offside. */
    public final int lineaOffside;
    /** offside[i] = el receptor del pase i esta en fuera de juego. */
    public final boolean[] offside;
    /**
     * Defensores pegados al de la pelota (lo venian marcando cuando recibio). Son una presion fija:
     * restan a pases y tiros, y cualquier avance es duelo contra ellos.
     */
    public final int encima;

    /** Numero de camiseta del defensor controlado y su energia al empezar el turno. */
    public int libreNum;
    public int libreEnergia;
    /** Numero del que tiene la pelota, y de cada receptor (numOpcion[i], 0 si la opcion no es un pase). */
    public int portador;
    public int[] numOpcion;
    /** Energia del que tiene la pelota al empezar el turno (tirar y centrar gastan). */
    public int portadorEnergia;
    /** Arquero del que defiende (para la chance de gol). */
    public Arquero arquero = Arquero.todas(70);
    /** La pelota la tiene el arquero: centrar no gasta energia. */
    public boolean saqueArquero;
    /** El controlado tiene Ancla: se mueve poco, pero quieto defiende mejor su casilla. */
    public boolean libreAncla;
    /** oculta[i] = el que defiende no ve la opcion i (la extra de Metavision, o un pase a alguien con humo). */
    public boolean[] oculta;
    /**
     * corre[i] = el pase i es al espacio (Metavision): un compañero que ya esta en la casilla corre[i]
     * pica hacia la zona del pase para recibirlo. null si es un pase al pie.
     */
    public Pos[] corre;
    /**
     * Humo: camiseta del que ataca -> por que esta con humo ("sigilo" o "estrella"). Los pases a el no los ve
     * el que defiende (oculta[i]), salvo que su controlado tenga Metavision.
     */
    public java.util.Map<Integer, String> humo = new java.util.HashMap<>();
    /**
     * desmarca[i] = el receptor del pase i tiene Desmarcarse: +r.bonusDesmarque a la tirada del pase.
     * coverAntes[i] = los defensores (visibles) que lo cubren.
     */
    public boolean[] desmarca;
    public int[] coverAntes;
    /** La Estrella del que ataca se activo este turno (gasto una carga). */
    public boolean estrellaNueva;
    /** Camisetas de los defensores con la habilidad Central (tapan su lado del arco con -2 en vez de -1). */
    public java.util.Set<Integer> centrales = new java.util.HashSet<>();

    private final Reglas reglas;

    /**
     * El cover de cada opcion sale de los defensores: "protege" tapa pases y avances a su casilla, "marca" solo el pase.
     */
    public Situacion(Pos pelota, Pos libre, List<Opcion> opciones, List<Defensor> defensores, Reglas r) {
        this.reglas = r;
        this.pelota = pelota;
        this.libre = libre;
        this.opciones = opciones;
        this.defensores = defensores;
        int enc = 0;
        for (Defensor d : defensores) if (d.rol().equals("encima")) enc++;
        this.encima = enc;
        this.numOpcion = new int[opciones.size()];
        this.oculta = new boolean[opciones.size()];
        this.corre = new Pos[opciones.size()];
        this.desmarca = new boolean[opciones.size()];
        this.coverAntes = new int[opciones.size()];
        this.cover = new int[opciones.size()];
        for (int i = 0; i < opciones.size(); i++) {
            Opcion o = opciones.get(i);
            if (o.tipo() == Opcion.Tipo.TIRO || o.tipo() == Opcion.Tipo.CENTRO) continue;
            for (Defensor d : defensores) {
                if (d.rol().equals("encima")) continue; // el que esta encima se cuenta aparte (como presion fija)
                // "protege" y "ultimo" tapan pases y avances a su casilla; "marca" solo el pase a ese jugador
                if (d.zona().equals(o.zona()) && (!d.rol().equals("marca") || o.tipo() == Opcion.Tipo.PASE)) cover[i]++;
            }
        }

        int linea = libre.fila();
        for (Defensor d : defensores) linea = Math.min(linea, d.zona().fila());
        this.lineaOffside = linea;
        this.offside = new boolean[opciones.size()];
        for (int i = 0; i < opciones.size(); i++) {
            Opcion o = opciones.get(i);
            // adelantado respecto del ultimo defensor y de la pelota, y en campo rival (en la fila del medio no hay offside)
            offside[i] = o.tipo() == Opcion.Tipo.PASE && o.zona().fila() < lineaOffside
                    && o.zona().fila() < pelota.fila() && o.zona().fila() <= r.filaMaxOffside;
        }
        // (centro: no hay offside; los compañeros adelantados simplemente no pueden ir a buscarlo, ver receptorCentro)
    }

    /**
     * Convierte el pase i en un pase al espacio: el receptor arranca en `desde` y pica a la zona del pase.
     * El offside se mira donde estaba al salir el pase (asi una buena diagonal rompe la linea),
     * el que lo marcaba en `desde` lo sigue, y los que protegen la casilla de destino lo esperan ahi.
     */
    public void marcarCorrida(int i, Pos desde) {
        corre[i] = desde;
        Pos z = opciones.get(i).zona();
        int c = 0;
        for (Defensor d : defensores) {
            if (d.rol().equals("encima")) continue;
            if (d.rol().equals("marca") ? d.zona().equals(desde) : d.zona().equals(z)) c++;
        }
        cover[i] = c;
        offside[i] = desde.fila() < lineaOffside && desde.fila() < pelota.fila() && desde.fila() <= reglas.filaMaxOffside;
    }

    /** Ballesta cargada del que tiene la pelota: lo que suma a su tiro (lo pone Partido). */
    public int bonusTiro;

    /** Desmarcarse: el pase i tiene +r.bonusDesmarque (se llama despues de marcarCorrida). */
    public void desmarcar(int i) {
        desmarca[i] = true;
        coverAntes[i] = cover[i];
    }

    /** Lo que suma Desmarcarse al pase i. */
    public int bonusDesmarque(int i) {
        return desmarca[i] ? reglas.bonusDesmarque : 0;
    }

    /** Donde esta parado el receptor del pase i antes del pase (en un pase al espacio, de donde sale corriendo). */
    public Pos zonaReceptor(int i) {
        return corre[i] != null ? corre[i] : opciones.get(i).zona();
    }

    // ------------------------------------------------------------------
    // Centros
    // ------------------------------------------------------------------

    /**
     * Quien va a buscar el centro i: el compañero (opcion de pase) mas cercano, en esa casilla o una vecina.
     * Los que estan en offside no pueden ir. -1 si nadie.
     */
    public int receptorCentro(int i) {
        Pos z = opciones.get(i).zona();
        int mejor = -1, dMejor = 99;
        for (int j = 0; j < opciones.size(); j++) {
            Opcion o = opciones.get(j);
            if (o.tipo() != Opcion.Tipo.PASE || offside[j] || corre[j] != null) continue; // el que pica ya esta en su pase al pie
            int d = distancia(o.zona(), z);
            if (d <= 1 && d < dMejor) {
                mejor = j;
                dMejor = d;
            }
        }
        return mejor;
    }

    /** Donde queda el controlado despues de su accion (para ver si llega a un centro). */
    public Pos dondeQuedaLibre(AccionDef acc) {
        if (acc == null || acc.tipo() == AccionDef.Tipo.DESCANSAR) return libre;
        if (acc.tipo() == AccionDef.Tipo.PRESIONAR) return pelota;
        return acc.zona();
    }

    /** Como defensorCentro pero sin contar al controlado (cuando el sigue a su marca aparte). */
    public int[] defensorCentroSinLibre(int i) {
        Pos z = opciones.get(i).zona();
        int[] mejor = null;
        int dMejor = 99;
        for (Defensor d : defensores) {
            int dd = distancia(d.zona(), z);
            if (dd <= 1 && dd < dMejor) {
                mejor = new int[]{d.zona().fila(), d.zona().col(), d.num()};
                dMejor = dd;
            }
        }
        return mejor;
    }

    /** Defensor que va a buscar el centro i: {fila, col, camiseta} del mas cercano (en la casilla o vecina), o null. */
    public int[] defensorCentro(int i, AccionDef acc) {
        Pos z = opciones.get(i).zona();
        int[] mejor = null;
        int dMejor = 99;
        for (Defensor d : defensores) {
            int dd = distancia(d.zona(), z);
            if (dd <= 1 && dd < dMejor) {
                mejor = new int[]{d.zona().fila(), d.zona().col(), d.num()};
                dMejor = dd;
            }
        }
        Pos pl = dondeQuedaLibre(acc);
        int dl = distancia(pl, z);
        if (dl <= 1 && dl < dMejor) mejor = new int[]{pl.fila(), pl.col(), libreNum};
        return mejor;
    }

    /** Distancia en casillas (contando diagonales como 1). */
    public static int distancia(Pos a, Pos b) {
        return Math.max(Math.abs(a.fila() - b.fila()), Math.abs(a.col() - b.col()));
    }

    /**
     * Casillas que un pase a distancia 2 cruza por el piso. Un pase a 3 o mas va por arriba: no cruza ninguna.
     * Recto o en diagonal es una casilla; en "L" son las dos del medio.
     */
    public static Set<Pos> intermedias(Pos a, Pos b) {
        Set<Pos> s = new LinkedHashSet<>();
        if (distancia(a, b) != 2) return s;
        double mf = (a.fila() + b.fila()) / 2.0, mc = (a.col() + b.col()) / 2.0;
        for (int f : new int[]{(int) Math.floor(mf), (int) Math.ceil(mf)})
            for (int c : new int[]{(int) Math.floor(mc), (int) Math.ceil(mc)}) {
                Pos p = new Pos(f, c);
                if (!p.equals(a) && !p.equals(b)) s.add(p);
            }
        return s;
    }

    /**
     * Casilla del camino del pase i donde hay un defensor que molesta (incluido el defensor libre si eligio ir ahi),
     * o null si el camino esta limpio.
     */
    public Pos interpuesto(int i, AccionDef acc) {
        Opcion o = opciones.get(i);
        if (o.tipo() != Opcion.Tipo.PASE) return null;
        for (Pos p : intermedias(pelota, o.zona())) {
            for (Defensor d : defensores) if (d.zona().equals(p)) return p;
            if (acc != null && acc.tipo() != AccionDef.Tipo.PRESIONAR && p.equals(acc.zona())) return p;
        }
        return null;
    }

    /**
     * Probabilidad de exito de la opcion i si el defensor libre elige acc (null = solo lo que se ve).
     */
    public double prob(int i, AccionDef acc, Reglas r, Stats atk, Stats def) {
        Opcion o = opciones.get(i);
        boolean presion = acc != null && acc.tipo() == AccionDef.Tipo.PRESIONAR;
        int peso = acc == null ? 0 : pesoLibre(acc, r);
        int c = cover[i] + (acc != null && afecta(acc, i) ? peso : 0);
        int malus = malusPresion(acc, r);
        return switch (o.tipo()) {
            case PASE -> {
                if (offside[i]) yield 0.0;
                int m = malus + (interpuesto(i, acc) != null ? r.malusPaseInterpuesto : 0) - bonusDesmarque(i);
                yield Prob.supera(Prob.bonus(atk.pase()) - m, r.umbralPase[Math.min(c, 3)]);
            }
            case AVANCE -> {
                int n = c + (presion ? peso : 0) + encima;
                yield n == 0 ? 1.0
                        : Prob.ganaDuelo(Prob.bonus(atk.regate()),
                        Prob.bonus(def.defensa()) + r.bonusDefensorExtra * (n - 1) - malusCansadoDuelo(acc, i, r)
                                + bonusAncla(acc, i, r));
            }
            case TIRO -> {
                // el que patea elige una columna libre (siempre hay al menos una: se tapan dos como mucho);
                // pateando a un costado, el arquero se tira a una de las 6 zonas (al azar):
                // zona exacta (1/6) ataja seguro; misma columna (1/6) solo Atajada +1;
                // columna del medio (2/6) y el otro palo (2/6): Atajada y ademas Reflejos para llegar
                int bt = Prob.bonus(atk.tiro()) + bonusTiro - malusPresionTiro(acc, r) - r.malusTiro(pelota) - malusSinEnergia(i);
                int bk = Prob.bonus(arquero.atajada()), bf = Prob.bonus(arquero.reflejos());
                double normal = Prob.ganaDuelo(bt, bk);
                double vecina = normal + (1 - normal) * (1 - Prob.supera(bf, r.umbralReflejos[0]));
                double palo = normal + (1 - normal) * (1 - Prob.supera(bf, r.umbralReflejos[1]));
                yield (Prob.ganaDuelo(bt, bk + r.bonusArqueroColumna) + 2 * vecina + 2 * palo) / 6.0;
            }
            case CENTRO -> {
                // chance de que un compañero se quede con la pelota: que salga bien el centro y que gane el duelo aereo
                int j = receptorCentro(i);
                if (offside[i] || j < 0) yield 0.0;
                int lejos = distancia(pelota, o.zona()) >= 3 ? r.malusCentroLejos : 0;
                double sale = Prob.supera(Prob.bonus(atk.pase()) - lejos - malusSinEnergia(i), r.umbralCentro);
                int[] dc = defensorCentro(i, acc);
                if (dc == null) yield sale;
                int va = opciones.get(j).zona().equals(o.zona()) ? r.ventajaAereo : 0;
                int vd = dc[0] == o.zona().fila() && dc[1] == o.zona().col() ? r.ventajaAereo : 0;
                yield sale * Prob.ganaDuelo(Prob.bonus(atk.salto()) + va, Prob.bonus(def.salto()) + vd);
            }
        };
    }

    // ------------------------------------------------------------------
    // Tiro: columnas del arco (relativas al que ataca: 0 = su izquierda, 2 = su derecha)
    // ------------------------------------------------------------------

    /** Columna del arco "cruzada": la del lado contrario a donde esta el que patea. */
    public int colCruzada() {
        return pelota.col() <= 1 ? 2 : 0;
    }

    /** Columna del arco "recta": la de su mismo lado. */
    public int colRecta() {
        return 2 - colCruzada();
    }

    /**
     * La casilla de adelante del que patea (entre el y el arco), o null si ya esta en la fila del arco.
     * Desde una banda (columna A o D) el arco queda en diagonal: la de adelante es la de la fila siguiente hacia el centro
     * (desde A2, B1; desde D2, C1), no la del rincon.
     */
    public Pos frente() {
        if (pelota.fila() < 1) return null;
        int c = pelota.col() == 0 ? 1 : pelota.col() == reglas.columnas - 1 ? reglas.columnas - 2 : pelota.col();
        return new Pos(pelota.fila() - 1, c);
    }

    /**
     * Columnas del arco tapadas: un defensor en la casilla del que patea tapa el cruzado (patear cruzado le pasa
     * por delante); uno en la casilla de adelante tapa el recto. Incluye al controlado si protege/marca ahi.
     */
    public java.util.Set<Integer> columnasTapadas(AccionDef acc) {
        java.util.Set<Integer> s = new java.util.TreeSet<>();
        int[] m = malusColumnas(acc);
        for (int c = 0; c < 3; c++) if (m[c] > 0) s.add(c);
        return s;
    }

    /**
     * Lo que resta patear a cada columna del arco (0 = izquierda del que patea): cada defensor que tapa ese lado
     * resta malusColumnaTapada (-1), o malusColumnaCentral (-2) si tiene la habilidad Central. Se suman.
     */
    public int[] malusColumnas(AccionDef acc) {
        int[] m = new int[3];
        Pos fr = frente();
        for (Defensor d : defensores) {
            int v = centrales.contains(d.num()) ? reglas.malusColumnaCentral : reglas.malusColumnaTapada;
            if (d.zona().equals(pelota)) m[colCruzada()] += v;
            if (fr != null && d.zona().equals(fr)) m[colRecta()] += v;
        }
        if (fr != null && acc != null && acc.tipo() != AccionDef.Tipo.PRESIONAR && fr.equals(acc.zona()))
            m[colRecta()] += centrales.contains(libreNum) ? reglas.malusColumnaCentral : reglas.malusColumnaTapada;
        return m;
    }

    /** Si el controlado presiona, ¿llega a tiempo? A 2 casillas llega tarde y no molesta al tiro. */
    public boolean presionLlega(AccionDef acc) {
        return acc != null && acc.tipo() == AccionDef.Tipo.PRESIONAR && distancia(libre, pelota) <= 1;
    }

    /** Casillas donde pararse tapa el tiro: la de adelante del que patea (sirve para el mapa de peligro). */
    public List<Pos> carrilTiro(Reglas r) {
        List<Pos> l = new ArrayList<>();
        if (frente() != null) l.add(frente());
        return l;
    }

    /** Cuantos defensores hay en la linea de tiro (incluido el libre si elige ir ahi), con el tope de las reglas. */
    public int bloqueos(AccionDef acc, Reglas r) {
        List<Pos> carril = carrilTiro(r);
        int n = 0;
        for (Defensor d : defensores) if (carril.contains(d.zona())) n++;
        if (acc != null && acc.tipo() != AccionDef.Tipo.PRESIONAR && carril.contains(acc.zona())) n++;
        return Math.min(n, r.maxBloqueoTiro);
    }

    /** Lo que restan a pases y tiros la presion del libre y los que estan encima (cada fuente resta una vez). */
    public int malusPresion(AccionDef acc, Reglas r) {
        // presionar solo sirve si el de la pelota avanza: si pasa, la suelta antes de que llegue el controlado.
        // Los que ya estan encima si molestan.
        return encima > 0 ? r.malusPresion : 0;
    }

    /**
     * Lo que restan al tiro los que estan encima: -1 por cada uno, con tope. El controlado que sale a presionar
     * llega tarde: patea antes. Solo dentro del area: de afuera no hay presion (el tiro ya es dificil de por si).
     */
    public int malusPresionTiro(AccionDef acc, Reglas r) {
        if (!r.enArea(pelota)) return 0;
        int n = encima;
        return Math.min(n * r.malusPresion, r.maxMalusPresionTiro);
    }

    /** Lo que muestra la interfaz al atacante: solo cuenta los defensores que se ven. */
    public double probVisible(int i, Reglas r, Stats atk, Stats def) {
        return prob(i, null, r, atk, def);
    }

    /** Si el defensor controlado eligiera acc, cuanto quedaria la opcion i. */
    public double probSi(int i, AccionDef acc, Reglas r, Stats atk, Stats def) {
        return prob(i, acc, r, atk, def);
    }

    // ------------------------------------------------------------------
    // Energia del defensor controlado
    // ------------------------------------------------------------------

    /**
     * Hasta cuantas casillas se puede mover el controlado: las que le paga la energia (cada movimiento
     * cuesta las casillas mas costoExtraMover), pero siempre al menos 1.
     */
    public int alcance() {
        int a = Math.max(1, libreEnergia - reglas.costoExtraMover);
        return libreAncla ? Math.min(a, reglas.alcanceAncla) : a;
    }

    /** Ancla: el controlado se quedo quieto en su casilla y le avanzan ahi (opcion i): + a su Defensa. */
    public int bonusAncla(AccionDef acc, int i, Reglas r) {
        return libreAncla && acc != null && acc.tipo() == AccionDef.Tipo.DESCANSAR && afecta(acc, i) ? r.bonusAnclaQuieto : 0;
    }

    /** Casillas que se mueve el controlado con la accion (la diagonal cuenta 1). Descansar no se mueve. */
    public int casillas(AccionDef acc) {
        return switch (acc.tipo()) {
            case PRESIONAR -> distancia(libre, pelota);
            case DESCANSAR -> 0;
            default -> distancia(libre, acc.zona());
        };
    }

    /** Energia que gasta la accion: 1 por casilla, mas costoExtraMover si se mueve. Quedarse en su casilla no gasta. */
    public int costo(AccionDef acc) {
        int n = casillas(acc);
        return n == 0 ? 0 : n + reglas.costoExtraMover;
    }

    // ------------------------------------------------------------------
    // Energia del que tiene la pelota
    // ------------------------------------------------------------------

    /** Energia que gasta la opcion i: tiro (desde el area o de afuera) y centro (por casilla). Pases y avances, nada. */
    public int costoAtk(int i) {
        if (saqueArquero) return 0;
        Opcion o = opciones.get(i);
        return switch (o.tipo()) {
            case TIRO -> reglas.enArea(pelota) ? reglas.costoTiroArea : reglas.costoTiroAfuera;
            case CENTRO -> distancia(pelota, o.zona()) * reglas.costoCentroPorCasilla;
            default -> 0;
        };
    }

    /** La opcion i cuesta mas energia de la que tiene el de la pelota: se puede igual, con malus. */
    public boolean sinEnergia(int i) {
        return costoAtk(i) > portadorEnergia;
    }

    public int malusSinEnergia(int i) {
        return sinEnergia(i) ? reglas.malusAtkSinEnergia : 0;
    }

    /** Se mueve sin la energia suficiente (solo puede pasar moviendose 1 con 0 de energia): rinde menos. */
    public boolean cansado(AccionDef acc) {
        return acc != null && costo(acc) > libreEnergia;
    }

    /** Cuanto pesa el controlado cuando adivina la jugada. */
    public int pesoLibre(AccionDef acc, Reglas r) {
        return cansado(acc) ? r.pesoControladoCansado : r.pesoControlado;
    }

    /** Malus a la Defensa en el duelo del avance i si el controlado esta cansado y participa del duelo. */
    public int malusCansadoDuelo(AccionDef acc, int i, Reglas r) {
        if (acc == null || !cansado(acc)) return 0;
        boolean participa = acc.tipo() == AccionDef.Tipo.PRESIONAR || afecta(acc, i);
        return participa ? r.malusDefensaCansado : 0;
    }

    /** Proteger la casilla donde ya esta es descansar. */
    public AccionDef normalizar(AccionDef acc) {
        if (acc.tipo() == AccionDef.Tipo.PROTEGER && libre.equals(acc.zona())) return AccionDef.descansar(libre);
        if (acc.tipo() == AccionDef.Tipo.DESCANSAR) return AccionDef.descansar(libre);
        return acc;
    }

    /** Todas las acciones que puede hacer el controlado este turno (las que le alcanza la energia). */
    public List<AccionDef> accionesValidas(Reglas r) {
        List<AccionDef> l = new ArrayList<>();
        l.add(AccionDef.descansar(libre));
        if (valida(AccionDef.presionar(), r)) l.add(AccionDef.presionar());
        for (Pos z : receptores()) {
            AccionDef a = new AccionDef(AccionDef.Tipo.MARCAR, z);
            if (valida(a, r) && !l.contains(a)) l.add(a);
        }
        for (int f = 0; f < r.filas; f++)
            for (int c = 0; c < r.columnas; c++) {
                AccionDef a = new AccionDef(AccionDef.Tipo.PROTEGER, new Pos(f, c));
                if (!a.zona().equals(libre) && valida(a, r)) l.add(a);
            }
        return l;
    }

    /** Marcar afecta el pase a ese jugador; proteger (o descansar) afecta pases y avances hacia esa casilla. */
    public boolean afecta(AccionDef acc, int i) {
        if (acc.tipo() == AccionDef.Tipo.PRESIONAR) return false;
        Opcion o = opciones.get(i);
        if (o.tipo() == Opcion.Tipo.CENTRO) return false; // al centro se lo disputa en el aire, no se "lee"
        // marcar sigue al jugador: en un pase al espacio, al que sale de corre[i]; proteger cuida la casilla de destino
        if (acc.tipo() == AccionDef.Tipo.MARCAR) return o.tipo() == Opcion.Tipo.PASE && zonaReceptor(i).equals(acc.zona());
        if (!o.zona().equals(acc.zona())) return false;
        return o.tipo() != Opcion.Tipo.TIRO;
    }

    /** Zonas de los jugadores rivales sin pelota que se pueden marcar (los receptores que ve el que defiende). */
    public List<Pos> receptores() {
        List<Pos> l = new ArrayList<>();
        for (int i = 0; i < opciones.size(); i++)
            if (opciones.get(i).tipo() == Opcion.Tipo.PASE && !oculta[i] && corre[i] == null) l.add(opciones.get(i).zona());
        return l;
    }

    /**
     * Valida una accion del defensor. Marcar: a un jugador rival sin pelota.
     * Proteger: cualquier casilla de la cancha menos la de la pelota (aunque no tenga sentido).
     */
    public boolean valida(AccionDef acc, Reglas r) {
        boolean ok = switch (acc.tipo()) {
            case PRESIONAR -> true;
            case DESCANSAR -> acc.zona() == null || acc.zona().equals(libre);
            case MARCAR -> acc.zona() != null && receptores().contains(acc.zona());
            case PROTEGER -> acc.zona() != null && !acc.zona().equals(pelota)
                    && acc.zona().fila() >= 0 && acc.zona().fila() < r.filas
                    && acc.zona().col() >= 0 && acc.zona().col() < r.columnas;
        };
        // no puede ir mas lejos de lo que le da la energia
        return ok && (acc.tipo() == AccionDef.Tipo.DESCANSAR || casillas(acc) <= alcance());
    }
}
