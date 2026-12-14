package futbol.web;

import futbol.motor.Pos;
import futbol.motor.Reglas;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.Random;
import java.util.TreeMap;

/**
 * Las partidas guardadas del modo roguelike: una por casilla, en partidas/casilla1.txt, casilla2.txt y casilla3.txt
 * (la carpeta partidas/ queda al lado de src/ y no se sube al repo).
 * <p>
 * Es un .txt de clave=valor (java.util.Properties): se lee y se edita a mano, como los de data/.
 * Se guarda solo entre partidos: si se corta en medio de uno, al cargar se vuelve a la previa de ese partido.
 * <p>
 * Formatos dentro de un valor: listas separadas por comas; un encuentro (rival) es
 * nombre|calidad|turnos|jefe|arquero|ids|equipacion|objetivos, con ids "001,002,..." (o "001.3.1" con casilla),
 * equipacion "color1,color2,escudo" (o -) y objetivos "tipo:n:texto;tipo:n:texto".
 */
final class Guardado {
    static final int CASILLAS = 3;
    private static final int VERSION = 1;
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private Guardado() {
    }

    static Path archivo(int casilla) {
        if (casilla < 1 || casilla > CASILLAS) throw new IllegalArgumentException("No existe la casilla " + casilla);
        return Path.of("partidas", "casilla" + casilla + ".txt");
    }

    // ------------------------------------------------------------------
    // Guardar
    // ------------------------------------------------------------------

    /** Guarda la partida en su casilla (si tiene una). */
    static void guardar(Run run) {
        if (run.casilla < 1) return;
        TreeMap<String, String> p = new TreeMap<>();
        p.put("version", String.valueOf(VERSION));
        p.put("guardado", LocalDateTime.now().format(FECHA));
        p.put("directiva", run.directiva.name());
        p.put("tolerancia", run.tolerancia.name());
        p.put("vidas", String.valueOf(run.vidas));
        p.put("vidasMax", String.valueOf(run.vidasMax));
        p.put("temporada", String.valueOf(run.temporada));
        p.put("actual", String.valueOf(run.actual));
        // en medio de un partido se guarda como si todavia no hubiera empezado
        p.put("estado", run.estado.equals("partido") ? "previa" : run.estado);
        p.put("fichajesIniciales", String.valueOf(run.fichajesIniciales));
        if (run.ultimo != null) p.put("ultimo", run.ultimo);
        p.put("mazo", String.join(",", run.mazo));
        if (!run.ofertas.isEmpty()) p.put("ofertas", String.join(",", run.ofertas));
        Datos.Alineacion a = run.alineacion;
        if (a.arquero() != null) p.put("alineacion.arquero", a.arquero());
        p.put("alineacion.titulares", ids(a));
        if (a.capitan() != null) p.put("alineacion.capitan", a.capitan());
        if (a.pateador() != null) p.put("alineacion.pateador", a.pateador());
        p.put("nodos", String.valueOf(run.nodos.size()));
        for (Run.Nodo n : run.nodos) {
            List<String> sig = new ArrayList<>();
            for (int s : n.siguientes) sig.add(String.valueOf(s));
            String k = "nodo." + (n.id < 10 ? "0" : "") + n.id;
            p.put(k, n.tipo + "|" + n.x + "|" + n.y + "|" + n.profundidad + "|" + n.hecho + "|" + String.join(",", sig));
            if (n.encuentro != null) p.put(k + ".rival", encuentro(n.encuentro));
        }
        if (run.encuentro != null) p.put("encuentro", encuentro(run.encuentro));
        StringBuilder sb = new StringBuilder("# Partida guardada del modo roguelike (casilla " + run.casilla + ").\n"
                + "# Se puede editar a mano: listas separadas por comas, rivales con | entre campos.\n");
        p.forEach((k, v) -> sb.append(k).append('=').append(escapar(v)).append('\n'));
        try {
            Files.createDirectories(archivo(run.casilla).getParent());
            Files.writeString(archivo(run.casilla), sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo guardar la partida en " + archivo(run.casilla), e);
        }
    }

    /** "001,002" o, si tienen casilla, "001.3.1,002.3.2". */
    private static String ids(Datos.Alineacion a) {
        List<String> l = new ArrayList<>();
        for (int k = 0; k < a.ids().length; k++) {
            Pos pos = a.puestos() != null && k < a.puestos().length ? a.puestos()[k] : null;
            l.add(pos == null ? a.ids()[k] : a.ids()[k] + "." + pos.fila() + "." + pos.col());
        }
        return String.join(",", l);
    }

    private static String encuentro(Run.Encuentro e) {
        List<String> obj = new ArrayList<>();
        for (Run.Objetivo o : e.objetivos()) obj.add(o.tipo() + ":" + o.n() + ":" + o.texto());
        String eq = e.equipacion() == null ? "-" : String.join(",", e.equipacion());
        return String.join("|", e.nombre(), e.calidad(), String.valueOf(e.turnos()), String.valueOf(e.jefe()),
                e.rival().arquero() == null ? "-" : e.rival().arquero(), ids(e.rival()), eq, String.join(";", obj));
    }

    /** Lo minimo para que Properties lo lea igual: barras, saltos de linea y espacios al principio. */
    private static String escapar(String v) {
        String s = v.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "");
        return s.startsWith(" ") ? "\\" + s : s;
    }

    // ------------------------------------------------------------------
    // Cargar
    // ------------------------------------------------------------------

    /** Lo que hay en la casilla, o null si esta vacia. */
    static Properties leer(int casilla) {
        Path f = archivo(casilla);
        if (!Files.isRegularFile(f)) return null;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
            p.load(r);
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo leer " + f, e);
        }
        return p;
    }

    /** Arma la partida guardada en la casilla. */
    static Run cargar(int casilla, Random rnd, Reglas reglas) {
        Properties p = leer(casilla);
        if (p == null) throw new IllegalArgumentException("La casilla " + casilla + " está vacía");
        try {
            Run run = new Run(Run.Directiva.valueOf(p.getProperty("directiva")), Run.Tolerancia.valueOf(p.getProperty("tolerancia")),
                    num(p, "vidasMax", 3), rnd, reglas);
            run.casilla = casilla;
            run.vidas = num(p, "vidas", run.vidasMax);
            run.temporada = num(p, "temporada", 1);
            run.actual = num(p, "actual", 0);
            run.estado = p.getProperty("estado", "mapa");
            run.fichajesIniciales = num(p, "fichajesIniciales", 0);
            run.ultimo = p.getProperty("ultimo");
            run.mazo.addAll(lista(p.getProperty("mazo")));
            run.ofertas.addAll(lista(p.getProperty("ofertas")));
            run.alineacion = alineacion(p.getProperty("alineacion.arquero"), p.getProperty("alineacion.titulares"),
                    p.getProperty("alineacion.capitan"), p.getProperty("alineacion.pateador"));
            int n = num(p, "nodos", 0);
            run.nodos = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                String clave = "nodo." + (k < 10 ? "0" : "") + k;
                String[] c = p.getProperty(clave).split("\\|", -1);
                int[] sig = lista(c[5]).stream().mapToInt(Integer::parseInt).toArray();
                Run.Nodo nodo = new Run.Nodo(k, Double.parseDouble(c[1]), Double.parseDouble(c[2]), Integer.parseInt(c[3]), c[0], sig);
                nodo.hecho = Boolean.parseBoolean(c[4]);
                String riv = p.getProperty(clave + ".rival");
                if (riv != null) nodo.encuentro = encuentro(riv);
                run.nodos.add(nodo);
            }
            String enc = p.getProperty("encuentro");
            if (enc != null) run.encuentro = encuentro(enc);
            // si quedo a mitad de un fichaje sin ofertas (archivo editado), se arma uno nuevo
            if (run.estado.equals("fichaje") && run.ofertas.isEmpty()) run.prepararFichaje(null);
            return run;
        } catch (RuntimeException e) {
            throw new IllegalStateException("La partida de la casilla " + casilla + " está dañada: " + e.getMessage());
        }
    }

    private static Run.Encuentro encuentro(String v) {
        String[] c = v.split("\\|", -1);
        List<Run.Objetivo> obj = new ArrayList<>();
        for (String o : c[7].split(";")) {
            if (o.isBlank()) continue;
            String[] x = o.split(":", 3);
            obj.add(new Run.Objetivo(x[0], Integer.parseInt(x[1]), x.length > 2 ? x[2] : Run.objetivo(x[0], Integer.parseInt(x[1])).texto()));
        }
        String[] eq = c[6].equals("-") ? null : c[6].split(",");
        return new Run.Encuentro(alineacion(c[4].equals("-") ? null : c[4], c[5], null, null), c[0], c[1],
                Integer.parseInt(c[2]), obj, Boolean.parseBoolean(c[3]), eq);
    }

    private static Datos.Alineacion alineacion(String arquero, String titulares, String capitan, String pateador) {
        List<String> ids = new ArrayList<>();
        List<Pos> puestos = new ArrayList<>();
        boolean conPuestos = true;
        for (String t : lista(titulares)) {
            String[] x = t.split("\\.");
            ids.add(x[0]);
            if (x.length == 3) puestos.add(new Pos(Integer.parseInt(x[1]), Integer.parseInt(x[2])));
            else conPuestos = false;
        }
        return new Datos.Alineacion(arquero, ids.toArray(new String[0]), conPuestos && !ids.isEmpty() ? puestos.toArray(new Pos[0]) : null,
                capitan, pateador);
    }

    private static List<String> lista(String v) {
        List<String> l = new ArrayList<>();
        if (v == null) return l;
        for (String s : v.split(",")) if (!s.isBlank()) l.add(s.trim());
        return l;
    }

    private static int num(Properties p, String k, int def) {
        String v = p.getProperty(k);
        return v == null || !v.trim().matches("-?\\d+") ? def : Integer.parseInt(v.trim());
    }

    static void borrar(int casilla) {
        try {
            Files.deleteIfExists(archivo(casilla));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo borrar " + archivo(casilla), e);
        }
    }

    /** Las 3 casillas para la pantalla de elegir: vacias o con un resumen de la partida. */
    static void jsonCasillas(Json j) {
        j.lista("casillas");
        for (int k = 1; k <= CASILLAS; k++) {
            j.item().num("n", k);
            Properties p;
            try {
                p = leer(k);
            } catch (UncheckedIOException e) {
                p = null;
            }
            if (p == null) j.bool("vacia", true);
            else {
                j.bool("vacia", false).str("directiva", nombreEnum(p.getProperty("directiva")))
                        .str("tolerancia", nombreEnum(p.getProperty("tolerancia")))
                        .num("temporada", num(p, "temporada", 1)).num("temporadas", Run.TEMPORADAS)
                        .num("vidas", num(p, "vidas", 0)).num("vidasMax", num(p, "vidasMax", 0))
                        .num("mazo", lista(p.getProperty("mazo")).size()).str("estado", p.getProperty("estado", "mapa"))
                        .str("guardado", p.getProperty("guardado", ""));
            }
            j.cerrar();
        }
        j.cerrarLista();
    }

    /** "AMBICIOSA" -> "Ambiciosa", "CRITICA" -> "Crítica" (el nombre que muestra el juego). */
    private static String nombreEnum(String v) {
        if (v == null) return "";
        for (Run.Directiva d : Run.Directiva.values()) if (d.name().equals(v)) return d.nombre;
        for (Run.Tolerancia t : Run.Tolerancia.values()) if (t.name().equals(v)) return t.nombre;
        return v;
    }
}
