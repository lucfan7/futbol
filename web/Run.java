package futbol.web;

import futbol.motor.Partido;
import futbol.motor.Pos;
import futbol.motor.Reglas;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Una partida del modo roguelike: arrancas con el mazo base (data/mazo_base.txt) y vas por temporadas.
 * Cada temporada es un recorrido (salida, tres ramas y el jefe al final); en cada casilla hay un partido o un fichaje.
 * Antes de empezar elegis la directiva: cuanto mas exigente, mas dificiles los objetivos de cada partido.
 * Si no cumplis lo que pide la directiva perdes una vida; sin vidas se termina. Cuantas vidas tenes depende de la
 * tolerancia que elijas (abundante, moderada o critica) y de la directiva: data/tolerancia.txt.
 */
final class Run {
    enum Directiva {
        PACIENTE("Paciente", "Un objetivo concreto por partido, de los accesibles."),
        AMBICIOSA("Ambiciosa", "Dos objetivos concretos por partido."),
        EXIGENTE("Exigente", "Tres objetivos y más altos. Muy jodida.");

        final String nombre, descripcion;

        Directiva(String nombre, String descripcion) {
            this.nombre = nombre;
            this.descripcion = descripcion;
        }
    }

    /** Cuantos corazones te banca la directiva: abundante (los que mas), moderada o critica (los que menos). */
    enum Tolerancia {
        ABUNDANTE("Abundante"), MODERADA("Moderada"), CRITICA("Crítica");

        final String nombre;

        Tolerancia(String nombre) {
            this.nombre = nombre;
        }
    }

    /** Si falta data/tolerancia.txt o algun numero: {abundante, moderada, critica} por directiva. */
    private static final int[][] CORAZONES_POR_DEFECTO = {{5, 3, 1}, {6, 4, 2}, {7, 5, 3}};

    /** Los corazones con los que arranca una partida con esta directiva y tolerancia (data/tolerancia.txt). */
    static int corazones(Directiva d, Tolerancia t) {
        for (Map<String, String> f : Datos.filas("tolerancia.txt")) {
            if (!d.name().equalsIgnoreCase(f.getOrDefault("directiva", ""))) continue;
            String v = f.get(t.name().toLowerCase());
            if (v != null && v.matches("\\d+")) return Math.max(1, Integer.parseInt(v));
        }
        return CORAZONES_POR_DEFECTO[d.ordinal()][t.ordinal()];
    }

    /** La tabla de corazones para la pantalla de elegir: {"paciente": {"abundante": 5, ...}, ...}. */
    static void jsonTolerancias(Json j) {
        j.obj("tolerancias");
        for (Directiva d : Directiva.values()) {
            j.obj(d.name().toLowerCase());
            for (Tolerancia t : Tolerancia.values()) j.num(t.name().toLowerCase(), corazones(d, t));
            j.cerrar();
        }
        j.cerrar();
    }

    /** Lo que pide la directiva en un partido: tipo ("ganar", "diferencia", "goles", "pases", "invicto", "duelos", "aereos") y cuanto. */
    record Objetivo(String tipo, int n, String texto) {
    }

    /** Una casilla del recorrido: x/y de 0 a 1 para dibujarla, tipo ("inicio", "partido", "fichaje", "jefe") y a donde se sigue. */
    static final class Nodo {
        final int id, profundidad;
        final double x, y;
        final List<Integer> siguientes = new ArrayList<>();
        String tipo;
        boolean hecho;
        /** El partido de esta casilla, armado al crear el recorrido (asi se puede mirar antes de elegirla). */
        Encuentro encuentro;

        Nodo(int id, double x, double y, int profundidad, String tipo, int... siguientes) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.profundidad = profundidad;
            this.tipo = tipo;
            for (int s : siguientes) this.siguientes.add(s);
        }
    }

    /** El rival de un partido: su plantilla, nombre, calidad, cuantos turnos dura y los objetivos. */
    record Encuentro(Datos.Alineacion rival, String nombre, String calidad, int turnos, List<Objetivo> objetivos, boolean jefe,
                     String[] equipacion) {
    }

    static final String[] CALIDADES = {"bronze", "plata", "oro", "diamond"};
    static final int TEMPORADAS = 3;
    /** Chance de cada calidad en un fichaje segun la temporada: {bronce, plata, oro, diamante}. */
    static final int[][] PESOS_FICHAJE = {{55, 35, 9, 1}, {25, 45, 25, 5}, {10, 35, 42, 13}};

    final Random rnd;
    final Reglas reglas;
    final Directiva directiva;
    final Tolerancia tolerancia;
    final int vidasMax;
    int vidas, temporada = 1;
    /** Las cartas que tenes (ids de data/jugadores.txt). Solo ves estas. */
    final List<String> mazo = new ArrayList<>();
    Datos.Alineacion alineacion;
    List<Nodo> nodos;
    int actual;
    /** "mapa" (elegir casilla), "previa" (antes del partido), "partido", "fichaje", "ganada", "perdida". */
    String estado = "mapa";
    Encuentro encuentro;
    final List<String> ofertas = new ArrayList<>();
    /** Lo que paso en el ultimo partido (para mostrar al volver al recorrido). */
    String ultimo;
    /** La casilla de guardado de esta partida (1 a Guardado.CASILLAS; 0 = sin guardar). */
    int casilla;
    /** Fichajes que quedan antes de la primera temporada (arranca con FICHAJES_INICIALES). */
    int fichajesIniciales;
    static final int FICHAJES_INICIALES = 3;

    Run(Directiva directiva, Tolerancia tolerancia, Random rnd, Reglas r) {
        this.directiva = directiva;
        this.tolerancia = tolerancia;
        this.vidasMax = corazones(directiva, tolerancia);
        this.vidas = vidasMax;
        this.rnd = rnd;
        this.reglas = r;
        mazo.addAll(mazoBase());
        alineacion = alineacionPorDefecto(r);
        nuevoRecorrido();
        // antes de la temporada: unos fichajes seguidos, iguales a la casilla de fichaje
        fichajesIniciales = FICHAJES_INICIALES;
        prepararFichaje(null);
        estado = "fichaje";
    }

    /** Para cargar una partida guardada (Guardado): sin mazo, recorrido ni fichajes; los completa quien la carga. */
    Run(Directiva directiva, Tolerancia tolerancia, int vidasMax, Random rnd, Reglas r) {
        this.directiva = directiva;
        this.tolerancia = tolerancia;
        this.vidasMax = vidasMax;
        this.vidas = vidasMax;
        this.rnd = rnd;
        this.reglas = r;
    }

    // ------------------------------------------------------------------
    // Mazo y plantilla
    // ------------------------------------------------------------------

    /** data/mazo_base.txt: ids separados por comas o renglones (las lineas que empiezan con # se ignoran). */
    static List<String> mazoBase() {
        List<String> ids = new ArrayList<>();
        Set<String> existen = new HashSet<>();
        for (Datos.Jugador j : Datos.jugadores()) existen.add(j.id());
        String texto = Datos.texto("mazo_base.txt");
        if (texto != null)
            for (String linea : texto.split("\\R")) {
                if (linea.trim().startsWith("#")) continue;
                for (String id : linea.split("[,;\\s]+"))
                    if (existen.contains(id.trim()) && !ids.contains(id.trim())) ids.add(id.trim());
            }
        return ids;
    }

    /** El primer arquero del mazo y los primeros 6 de campo, en la formacion de las reglas. */
    Datos.Alineacion alineacionPorDefecto(Reglas r) {
        String arq = null;
        List<String> campo = new ArrayList<>();
        for (String id : mazo) {
            if (esArquero(id)) {
                if (arq == null) arq = id;
            } else if (campo.size() < r.jugadoresCampo) campo.add(id);
        }
        Pos[] puestos = new Pos[campo.size()];
        for (int k = 0; k < puestos.length; k++) puestos[k] = new Pos(r.formacion[k][0], r.formacion[k][1]);
        return new Datos.Alineacion(arq, campo.toArray(new String[0]), puestos, null, null);
    }

    static boolean esArquero(String id) {
        for (Datos.Jugador j : Datos.jugadores()) if (j.id().equals(id)) return j.arquero();
        return false;
    }

    // ------------------------------------------------------------------
    // Recorrido
    // ------------------------------------------------------------------

    /** La forma del recorrido: la salida arriba, tres ramas (dos se juntan) y el jefe abajo. En cada casilla, partido o fichaje. */
    void nuevoRecorrido() {
        nodos = new ArrayList<>();
        nodos.add(new Nodo(0, .48, .05, 0, "inicio", 1, 2, 3));
        nodos.add(new Nodo(1, .13, .30, 1, null, 4));
        nodos.add(new Nodo(2, .40, .30, 1, null, 5));
        nodos.add(new Nodo(3, .75, .30, 1, null, 6));
        nodos.add(new Nodo(4, .13, .56, 2, null, 7));
        nodos.add(new Nodo(5, .41, .56, 2, null, 7));
        nodos.add(new Nodo(6, .75, .52, 2, null, 8));
        nodos.add(new Nodo(7, .27, .76, 3, null, 9));
        nodos.add(new Nodo(8, .75, .76, 3, null, 9));
        nodos.add(new Nodo(9, .50, .94, 4, "jefe"));
        for (Nodo n : nodos) if (n.tipo == null) n.tipo = rnd.nextDouble() < 0.6 ? "partido" : "fichaje";
        // en cada rama hay por lo menos un partido (si no, se llega al jefe sin haber jugado)
        for (int[] rama : new int[][]{{1, 4, 7}, {2, 5, 7}, {3, 6, 8}}) {
            boolean hay = false;
            for (int k : rama) hay |= nodos.get(k).tipo.equals("partido");
            if (!hay) nodos.get(rama[rnd.nextInt(2)]).tipo = "partido";
        }
        // cada partido (y el jefe) se arma ahora: rival y objetivos se pueden mirar antes de elegir la casilla
        for (Nodo n : nodos)
            if (n.tipo.equals("jefe")) n.encuentro = jefe(reglas);
            else if (n.tipo.equals("partido")) n.encuentro = partidoAlAzar(n, reglas);
        nodos.get(0).hecho = true;
        actual = 0;
        estado = "mapa";
    }

    /** Ir a la casilla k (tiene que seguir a la actual). Prepara el partido o el fichaje. */
    void mover(int k, Reglas r) {
        if (!estado.equals("mapa")) throw new IllegalStateException("Primero terminá lo que estás haciendo");
        if (!nodos.get(actual).siguientes.contains(k)) throw new IllegalArgumentException("No se puede ir a esa casilla");
        actual = k;
        Nodo n = nodos.get(k);
        if (n.tipo.equals("fichaje")) {
            prepararFichaje(n);
            estado = "fichaje";
        } else {
            encuentro = n.encuentro != null ? n.encuentro : n.tipo.equals("jefe") ? jefe(r) : partidoAlAzar(n, r);
            estado = "previa";
        }
    }

    /** Calidad de los rivales: sube con la temporada y, dentro de ella, en la ultima casilla antes del jefe. */
    int nivel(Nodo n) {
        return Math.min(CALIDADES.length - 1, temporada - 1 + (n.profundidad >= 3 ? 1 : 0));
    }

    // ------------------------------------------------------------------
    // Partidos
    // ------------------------------------------------------------------

    /** Un rival de jugadores al azar de la calidad que toca (si no alcanzan, de las calidades vecinas). */
    Encuentro partidoAlAzar(Nodo n, Reglas r) {
        int nivel = nivel(n);
        List<Datos.Jugador> todos = Datos.jugadores();
        String arq = elegir(todos, true, nivel, 1).stream().findFirst().orElse(null);
        List<String> campo = elegir(todos, false, nivel, r.jugadoresCampo);
        int turnos = n.profundidad == 1 ? 24 : n.profundidad == 2 ? 28 : 32;
        String[] nombres = {"Deportivo Trucho", "Atlético Barrio", "Sportivo Potrero", "Club Social Ruta 3", "Unión Vecinal",
                "Racing de Abajo", "Juventud Unida", "Defensores del Pasto"};
        return new Encuentro(new Datos.Alineacion(arq, campo.toArray(new String[0]), null, null, null),
                nombres[rnd.nextInt(nombres.length)], CALIDADES[nivel], turnos, objetivos(nivel, false, turnos), false, null);
    }

    /** cuantos jugadores (arqueros o de campo) al azar: primero de la calidad nivel, despues de las mas cercanas. */
    List<String> elegir(List<Datos.Jugador> todos, boolean arqueros, int nivel, int cuantos) {
        List<String> out = new ArrayList<>();
        for (int dist = 0; dist < CALIDADES.length && out.size() < cuantos; dist++) {
            List<String> cand = new ArrayList<>();
            for (Datos.Jugador j : todos) {
                if (j.arquero() != arqueros || out.contains(j.id())) continue;
                int q = indiceCalidad(j.calidad());
                if (Math.abs(q - nivel) == dist) cand.add(j.id());
            }
            java.util.Collections.shuffle(cand, rnd);
            for (String id : cand) if (out.size() < cuantos) out.add(id);
        }
        return out;
    }

    static int indiceCalidad(String q) {
        if (q == null) return 0;
        q = q.toLowerCase();
        return q.startsWith("diam") ? 3 : q.equals("oro") ? 2 : q.equals("plata") ? 1 : 0;
    }

    /** El jefe de la temporada: un equipo armado a mano en data/jefes.txt. */
    Encuentro jefe(Reglas r) {
        int nivel = Math.min(CALIDADES.length - 1, temporada);
        for (Map<String, String> f : Datos.filas("jefes.txt")) {
            if (!String.valueOf(temporada).equals(f.get("temporada"))) continue;
            List<String> campo = new ArrayList<>();
            for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) if (f.get(String.valueOf(c)) != null) campo.add(f.get(String.valueOf(c)));
            // la equipacion del jefe: color principal, secundario y escudo (uno de los de por defecto o el de un club, "005")
            String[] eq = f.get("color1") == null ? null
                    : new String[]{f.get("color1"), f.getOrDefault("color2", "blanco"), f.getOrDefault("escudo", "clasico")};
            return new Encuentro(new Datos.Alineacion(f.get("arquero"), campo.toArray(new String[0]), null, null, null),
                    f.getOrDefault("nombre", "Jefe"), CALIDADES[nivel], 40, objetivos(nivel, true, 40), true, eq);
        }
        // sin jefe en el archivo: uno al azar de la calidad de arriba
        Encuentro e = partidoAlAzar(nodos.get(nodos.size() - 1), r);
        return new Encuentro(e.rival(), "El Jefe", CALIDADES[nivel], 40, objetivos(nivel, true, 40), true, null);
    }

    /**
     * Lo que pide la directiva: objetivos concretos (no siempre ganar), tantos como diga la directiva.
     * Cada cantidad sale de lo que pasa en un partido normal (Simulador, 32 turnos: la mediana) y se escala con los
     * turnos del partido; dificultad 0 = la mediana, cada punto mas, un escalon arriba (como el percentil 75, 90...).
     * Paciente: 1 objetivo, dificultad 0. Ambiciosa: 2, dificultad 0. Exigente: 3, dificultad 1.
     * Al jefe ademas siempre hay que ganarle, y sus objetivos son un escalon mas dificiles.
     */
    List<Objetivo> objetivos(int nivel, boolean jefe, int turnos) {
        int cuantos = switch (directiva) { case PACIENTE -> 1; case AMBICIOSA -> 2; case EXIGENTE -> 3; };
        int dif = (directiva == Directiva.EXIGENTE ? 1 : 0) + (jefe ? 1 : 0);
        double esc = turnos / 32.0;
        // {tipo, mediana en 32 turnos, cuanto sube por escalon}
        Object[][] pool = {
                {"goles", 2, 1}, {"tiros", 5, 1}, {"pases", 5, 1}, {"recuperadas", 5, 1}, {"duelos", 1, 1},
                {"aereos", 1, 1}, {"centros", 2, 1}, {"leidas", 3, 1}, {"atajadas", 3, 1}, {"invicto", 2, 1},
                {"ganar", 0, 0}, {"diferencia", 2, 1},
        };
        List<Object[]> opciones = new ArrayList<>(List.of(pool));
        java.util.Collections.shuffle(opciones, rnd);
        List<Objetivo> l = new ArrayList<>();
        if (jefe) l.add(new Objetivo("ganar", 0, "Ganarle al jefe"));
        for (Object[] o : opciones) {
            if (l.size() >= cuantos + (jefe ? 1 : 0)) break;
            String tipo = (String) o[0];
            boolean hayGanar = l.stream().anyMatch(x -> x.tipo().equals("ganar") || x.tipo().equals("diferencia"));
            if ((tipo.equals("ganar") || tipo.equals("diferencia")) && hayGanar) continue;
            if (tipo.equals("diferencia") && directiva != Directiva.EXIGENTE) continue; // ganar por varios, solo la exigente
            int base = (int) o[1], paso = (int) o[2];
            int n = switch (tipo) {
                case "ganar" -> 0;
                case "diferencia" -> 2 + (jefe ? 1 : 0);
                case "invicto" -> Math.max(0, (int) Math.round(base * esc) - dif); // como mucho n goles en contra
                default -> Math.max(1, (int) Math.round(base * esc) + dif * paso);
            };
            l.add(objetivo(tipo, n));
        }
        return l;
    }

    static Objetivo objetivo(String tipo, int n) {
        String txt = switch (tipo) {
            case "ganar" -> "Ganar el partido";
            case "diferencia" -> "Ganar por " + n + " goles o más";
            case "goles" -> "Meter " + n + " gol" + (n == 1 ? "" : "es") + " o más";
            case "tiros" -> "Patear " + n + " veces al arco";
            case "pases" -> "Completar " + n + " pases";
            case "recuperadas" -> "Recuperar " + n + " pelotas";
            case "duelos" -> "Ganar " + n + " duelo" + (n == 1 ? "" : "s");
            case "aereos" -> "Ganar " + n + " duelo" + (n == 1 ? "" : "s") + " aéreo" + (n == 1 ? "" : "s");
            case "centros" -> "Tirar " + n + " centro" + (n == 1 ? "" : "s");
            case "leidas" -> "Leer " + n + " jugada" + (n == 1 ? "" : "s") + " del rival";
            case "atajadas" -> "Que tu arquero ataje " + n + " tiro" + (n == 1 ? "" : "s");
            case "invicto" -> n == 0 ? "Valla invicta (no recibir goles)" : "Recibir como mucho " + n + " gol" + (n == 1 ? "" : "es");
            default -> tipo;
        };
        return new Objetivo(tipo, n, txt);
    }

    /** Cuanto lleva el objetivo en el partido p (Azul es el usuario). */
    static int valor(Objetivo o, Partido p) {
        int a = p.goles[0], b = p.goles[1];
        return switch (o.tipo()) {
            case "ganar", "diferencia" -> a - b;
            case "goles" -> a;
            case "pases" -> p.resumen.get("Pases completados")[0];
            case "invicto" -> b;
            case "duelos" -> p.resumen.get("Duelos ganados")[0];
            case "aereos" -> p.resumen.get("Duelos aéreos ganados")[0];
            case "tiros" -> p.resumen.get("Tiros al arco")[0];
            case "recuperadas" -> p.resumen.get("Pelotas recuperadas")[0];
            case "centros" -> p.resumen.get("Centros")[0];
            case "leidas" -> p.resumen.get("Jugadas leídas")[0];
            case "atajadas" -> p.resumen.get("Atajadas")[0];
            default -> 0;
        };
    }

    /** El objetivo se cumple (con el partido como esta ahora). */
    static boolean cumple(Objetivo o, Partido p) {
        int v = valor(o, p);
        return switch (o.tipo()) {
            case "ganar" -> v > 0;
            case "invicto" -> v <= o.n();
            default -> v >= o.n();
        };
    }

    /** Termino el partido: si no se cumplio lo que pedia la directiva, una vida menos. Despues se sigue. */
    void cerrarPartido(Partido p, Reglas r) {
        if (!estado.equals("partido") || !p.terminado) throw new IllegalStateException("El partido todavía no terminó");
        boolean ok = encuentro.objetivos().stream().allMatch(o -> cumple(o, p));
        String res = "Azul " + p.goles[0] + " - " + p.goles[1] + " " + encuentro.nombre();
        Nodo n = nodos.get(actual);
        if (!ok) vidas--;
        if (vidas <= 0) {
            estado = "perdida";
            ultimo = res + ". La directiva no quedó conforme y te quedaste sin vidas.";
            return;
        }
        if (encuentro.jefe()) {
            if (!ok) {
                // al jefe hay que ganarle: se vuelve a jugar (con una vida menos)
                estado = "previa";
                ultimo = res + ". No cumpliste con la directiva: perdés una vida y hay que volver a jugar contra el jefe.";
                return;
            }
            if (temporada >= TEMPORADAS) {
                estado = "ganada";
                ultimo = res + ". ¡Ganaste las " + TEMPORADAS + " temporadas!";
                return;
            }
            temporada++;
            nuevoRecorrido();
            ultimo = res + ". ¡Le ganaste al jefe! Empieza la temporada " + temporada + ".";
            return;
        }
        n.hecho = true;
        estado = "mapa";
        ultimo = res + (ok ? ". La directiva está conforme." : ". No cumpliste con la directiva: perdés una vida.");
    }

    // ------------------------------------------------------------------
    // Fichajes
    // ------------------------------------------------------------------

    /** Tres cartas que no tenes: la calidad sale al azar con los pesos de la temporada. */
    void prepararFichaje(Nodo n) {
        ofertas.clear();
        List<Datos.Jugador> libres = new ArrayList<>();
        for (Datos.Jugador j : Datos.jugadores()) if (!mazo.contains(j.id())) libres.add(j);
        int[] pesos = PESOS_FICHAJE[Math.min(PESOS_FICHAJE.length - 1, temporada - 1)];
        for (int k = 0; k < 3 && !libres.isEmpty(); k++) {
            int total = 0;
            for (int w : pesos) total += w;
            int t = rnd.nextInt(total), q = 0;
            while (t >= pesos[q]) t -= pesos[q++];
            // de esa calidad, o de la mas cercana que haya
            Datos.Jugador elegido = null;
            for (int dist = 0; dist < CALIDADES.length && elegido == null; dist++) {
                List<Datos.Jugador> cand = new ArrayList<>();
                for (Datos.Jugador j : libres) if (Math.abs(indiceCalidad(j.calidad()) - q) == dist) cand.add(j);
                if (!cand.isEmpty()) elegido = cand.get(rnd.nextInt(cand.size()));
            }
            libres.remove(elegido);
            ofertas.add(elegido.id());
        }
    }

    void fichar(String id) {
        if (!estado.equals("fichaje")) throw new IllegalStateException("No hay ningún fichaje");
        if (!ofertas.contains(id)) throw new IllegalArgumentException("Esa carta no estaba entre las tres");
        mazo.add(id);
        ofertas.clear();
        if (fichajesIniciales > 0) { // los de antes de la temporada: uno atras del otro
            fichajesIniciales--;
            if (fichajesIniciales > 0) {
                prepararFichaje(null);
                ultimo = "Fichaste una carta nueva. Te queda" + (fichajesIniciales == 1 ? " 1 fichaje" : "n " + fichajesIniciales + " fichajes")
                        + " antes de arrancar.";
                return;
            }
            estado = "mapa";
            ultimo = "Mazo listo: arranca la temporada 1. Acordate de revisar la plantilla.";
            return;
        }
        nodos.get(actual).hecho = true;
        estado = "mapa";
        ultimo = "Fichaste una carta nueva: ya está en tu mazo.";
    }

    // ------------------------------------------------------------------
    // JSON para la pantalla
    // ------------------------------------------------------------------

    void json(Json j, Partido p) {
        j.bool("activa", true).str("estado", estado).num("vidas", vidas).num("vidasMax", vidasMax).str("tolerancia", tolerancia.nombre)
                .num("temporada", temporada).num("temporadas", TEMPORADAS)
                .str("directiva", directiva.nombre).str("directivaDesc", directiva.descripcion).num("actual", actual);
        if (ultimo != null) j.str("ultimo", ultimo);
        j.lista("mazo");
        for (String id : mazo) j.item().str("id", id).cerrar();
        j.cerrarLista();
        j.obj("alineacion");
        if (alineacion.arquero() != null) j.str("arquero", alineacion.arquero());
        if (alineacion.capitan() != null) j.str("capitan", alineacion.capitan());
        if (alineacion.pateador() != null) j.str("pateador", alineacion.pateador());
        j.lista("titulares");
        for (int k = 0; k < alineacion.ids().length; k++) {
            j.item().str("id", alineacion.ids()[k]);
            if (alineacion.puestos() != null && k < alineacion.puestos().length && alineacion.puestos()[k] != null)
                j.num("f", alineacion.puestos()[k].fila()).num("c", alineacion.puestos()[k].col());
            j.cerrar();
        }
        j.cerrarLista().cerrar();
        j.lista("nodos");
        Nodo act = nodos.get(actual);
        int[] pesos = PESOS_FICHAJE[Math.min(PESOS_FICHAJE.length - 1, temporada - 1)];
        for (Nodo n : nodos) {
            boolean disponible = estado.equals("mapa") && act.siguientes.contains(n.id);
            j.item().num("id", n.id).num("x", n.x).num("y", n.y).str("tipo", n.tipo).bool("hecho", n.hecho)
                    .bool("disponible", disponible).bool("actual", n.id == actual);
            j.lista("siguientes");
            for (int s : n.siguientes) j.item().num("id", s).cerrar();
            j.cerrarLista();
            // lo que hay en las casillas a las que se puede ir: se mira antes de elegir
            if (disponible && n.encuentro != null) {
                j.obj("encuentro");
                encuentroJson(j, n.encuentro, null);
                j.cerrar();
            }
            if (disponible && n.tipo.equals("fichaje")) {
                j.lista("chances"); // % de cada calidad en este fichaje (bronce, plata, oro, diamante)
                for (int w : pesos) j.item().num("p", w).cerrar();
                j.cerrarLista();
            }
            j.cerrar();
        }
        j.cerrarLista();
        if (encuentro != null && (estado.equals("previa") || estado.equals("partido"))) {
            j.obj("encuentro");
            encuentroJson(j, encuentro, estado.equals("partido") ? p : null);
            j.cerrar();
        }
        if (casilla > 0) j.num("casilla", casilla);
        if (estado.equals("fichaje") && fichajesIniciales > 0)
            j.num("fichajeInicial", FICHAJES_INICIALES - fichajesIniciales + 1).num("fichajesIniciales", FICHAJES_INICIALES);
        if (estado.equals("fichaje")) {
            j.lista("ofertas");
            for (String id : ofertas) j.item().str("id", id).cerrar();
            j.cerrarLista();
        }
    }

    /** El rival, la calidad, los turnos y los objetivos de un encuentro (con como van, si se esta jugando). */
    private static void encuentroJson(Json j, Encuentro e, Partido p) {
        j.str("nombre", e.nombre()).str("calidad", e.calidad()).num("turnos", e.turnos()).bool("jefe", e.jefe());
        if (e.equipacion() != null)
            j.obj("equipacion").str("c1", e.equipacion()[0]).str("c2", e.equipacion()[1]).str("escudo", e.equipacion()[2]).cerrar();
        j.lista("rival");
        if (e.rival().arquero() != null) j.item().str("id", e.rival().arquero()).cerrar();
        for (String id : e.rival().ids()) j.item().str("id", id).cerrar();
        j.cerrarLista();
        j.lista("objetivos");
        for (Objetivo o : e.objetivos()) {
            j.item().str("texto", o.texto()).str("tipo", o.tipo()).num("n", o.n());
            if (p != null) j.bool("cumple", cumple(o, p)).num("valor", valor(o, p));
            j.cerrar();
        }
        j.cerrarLista();
    }
}
