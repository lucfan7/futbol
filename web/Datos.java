package futbol.web;

import futbol.motor.Arquero;
import futbol.motor.Plantel;
import futbol.motor.Pos;
import futbol.motor.Reglas;
import futbol.motor.Stats;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lee los jugadores de src/futbol/data:
 * players.txt (stats de campo), arqueros.txt (stats de arquero), planteles.txt (quien juega con cada camiseta),
 * jugadores.txt (columna pasiva: id de la habilidad) y habilidades.txt (id -> clave de la habilidad).
 * Si falta algo, ese jugador (o el plantel entero) juega con los valores base (r.stat).
 */
final class Datos {
    private Datos() {
    }

    /**
     * La plantilla que eligio el usuario: el arquero y los 6 de campo (camisetas 2..7 en ese orden), cada uno en
     * su casilla (relativa al equipo atacando: fila 0 = la del arco rival).
     */
    record Alineacion(String arquero, String[] ids, Pos[] puestos, String capitan, String pateador) {
    }

    /** Un jugador de data/jugadores.txt, para armar la plantilla. */
    record Jugador(String id, boolean arquero, String calidad) {
        Jugador(String id, boolean arquero) {
            this(id, arquero, null);
        }
    }

    /** El texto entero de un archivo de src/futbol/data (o null si no esta). */
    static String texto(String archivo) {
        return leer(archivo);
    }

    /** Las filas de un archivo de src/futbol/data ("col1,col2,..." con cabecera), para el modo roguelike. */
    static List<Map<String, String>> filas(String archivo) {
        return tabla(archivo);
    }

    /** Todos los jugadores de data/jugadores.txt (rol "arquero" o de campo). */
    static List<Jugador> jugadores() {
        List<Jugador> l = new ArrayList<>();
        for (Map<String, String> f : tabla("jugadores.txt"))
            if (f.get("id") != null && !f.get("id").isEmpty())
                l.add(new Jugador(f.get("id"), "arquero".equalsIgnoreCase(f.getOrDefault("rol", "")),
                        f.getOrDefault("calidad", "").toLowerCase()));
        return l;
    }

    /** Los dos planteles {azul, rojo}, como dice data/planteles.txt. */
    static Plantel[] planteles(Reglas r) {
        return planteles(r, null);
    }

    /** Los dos planteles {azul, rojo}; si azul no es null, Azul juega con esa plantilla. */
    static Plantel[] planteles(Reglas r, Alineacion azul) {
        return planteles(r, azul, null);
    }

    /** Los dos planteles {azul, rojo}; el que no sea null juega con esa plantilla (si no, la de data/planteles.txt). */
    static Plantel[] planteles(Reglas r, Alineacion azul, Alineacion rojo) {
        Map<String, Stats> campo = new HashMap<>();
        for (Map<String, String> f : tabla("players.txt")) {
            int pase = n(f, r, "pase");
            // pelota parada (el centro del corner): si un jugador no la tiene, usa su pase
            int parada = n(f, pase, "pelota_parada", "pelotaparada", "parada");
            campo.put(f.get("id"), new Stats(n(f, r, "tiro"), n(f, r, "regate"), n(f, r, "vision"), n(f, r, "defensa"),
                    pase, n(f, r, "salto"), n(f, r, "cabesazo", "cabezazo"), parada));
        }
        Map<String, Arquero> arqueros = new HashMap<>();
        for (Map<String, String> f : tabla("arqueros.txt"))
            arqueros.put(f.get("id"), new Arquero(n(f, r, "pase"), n(f, r, "vis", "vision"), n(f, r, "pos", "posicionamiento"),
                    n(f, r, "ret", "retencion"), n(f, r, "ataj", "atajada"), n(f, r, "reflejos")));

        // habilidad pasiva de cada jugador: jugadores.txt dice el id ("001"), habilidades.txt su clave ("ancla")
        Map<String, String> claves = new HashMap<>();
        for (Map<String, String> f : tabla("habilidades.txt"))
            if (f.get("clave") != null) claves.put(f.get("id"), f.get("clave").toLowerCase());
        Map<String, String> pasiva = new HashMap<>();
        // calidad (oro / plata / bronze) y habilidad de capitan (data/capitanes.txt: id -> clave) de cada jugador
        Map<String, String> clavesCap = new HashMap<>();
        for (Map<String, String> f : tabla("capitanes.txt"))
            if (f.get("clave") != null) clavesCap.put(f.get("id"), f.get("clave").toLowerCase());
        Map<String, String> calidad = new HashMap<>(), capitan = new HashMap<>(), club = new HashMap<>(), pais = new HashMap<>();
        for (Map<String, String> f : tabla("jugadores.txt")) {
            String c = f.get("equipo");
            if (c != null && !c.isEmpty() && !c.equalsIgnoreCase("none")) club.put(f.get("id"), c.toLowerCase());
            String pa = f.get("pais");
            if (pa != null && !pa.isEmpty() && !pa.equalsIgnoreCase("none")) pais.put(f.get("id"), pa.toLowerCase());
            String h = claves.get(f.get("pasiva"));
            if (h != null) pasiva.put(f.get("id"), h);
            String q = f.get("calidad");
            if (q != null && !q.isEmpty()) calidad.put(f.get("id"), q.toLowerCase());
            String cap = clavesCap.get(f.get("capitan"));
            if (cap != null) capitan.put(f.get("id"), cap);
        }

        Plantel[] out = {Plantel.uniforme(r), Plantel.uniforme(r)};
        for (Map<String, String> f : tabla("planteles.txt")) {
            String eq = f.getOrDefault("equipo", "");
            int e = eq.equals("azul") ? 0 : eq.equals("rojo") ? 1 : -1;
            if (e < 0 || (e == 0 && azul != null) || (e == 1 && rojo != null)) continue;
            String[] ids = new String[r.ultimoNumero() + 1];
            for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) {
                String id = f.get(String.valueOf(c));
                ids[c] = id == null || id.isEmpty() ? null : id;
            }
            out[e] = armar(r, f.get("arquero"), ids, campo, arqueros, pasiva, calidad, capitan, club, pais);
        }
        Alineacion[] dadas = {azul, rojo};
        for (int e = 0; e < 2; e++) {
            Alineacion al = dadas[e];
            if (al == null) continue;
            String[] ids = new String[r.ultimoNumero() + 1];
            for (int k = 0; k < al.ids().length && r.primerNumero() + k <= r.ultimoNumero(); k++)
                ids[r.primerNumero() + k] = al.ids()[k];
            out[e] = armar(r, al.arquero(), ids, campo, arqueros, pasiva, calidad, capitan, club, pais);
            Plantel pl = out[e];
            for (int k = 0; al.puestos() != null && k < al.puestos().length && r.primerNumero() + k <= r.ultimoNumero(); k++)
                if (al.puestos()[k] != null) pl.puestos[r.primerNumero() + k] = al.puestos()[k];
            // el capitan lo elige el usuario: si tiene habilidad de capitan, la usa; si no, lleva la cinta sin efecto
            if (al.capitan() != null) {
                pl.capitanNum = camiseta(al.capitan(), al.arquero(), ids, r);
                pl.capitan = pl.capitanNum == 0 ? null : capitan.get(al.capitan());
            }
            if (al.pateador() != null) pl.pateador = Math.max(0, camiseta(al.pateador(), null, ids, r));
        }
        return out;
    }

    /** Camiseta que lleva el jugador id (1 si es el arquero), 0 si no esta en el plantel. */
    private static int camiseta(String id, String arquero, String[] ids, Reglas r) {
        if (id.equals(arquero)) return 1;
        for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) if (id.equals(ids[c])) return c;
        return 0;
    }

    /**
     * Un plantel: el arquero y quien lleva cada camiseta de campo (ids[c]), con sus stats, pasivas, calidad, capitan
     * y las sinergias (cuantos del plantel, arquero incluido, son del mismo club de data/equipo.txt
     * o del mismo pais de data/paises.txt: los dos suman igual, con los escalones de Reglas.sinergia).
     */
    private static Plantel armar(Reglas r, String arq, String[] ids, Map<String, Stats> campo, Map<String, Arquero> arqueros,
                                 Map<String, String> pasiva, Map<String, String> calidad, Map<String, String> capitan,
                                 Map<String, String> club, Map<String, String> pais) {
        Stats[] st = new Stats[r.ultimoNumero() + 1];
        String[] pas = new String[r.ultimoNumero() + 1];
        for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) {
            st[c] = campo.getOrDefault(ids[c], Stats.todas(r.stat));
            pas[c] = ids[c] == null ? null : pasiva.get(ids[c]);
        }
        Arquero ak = arqueros.getOrDefault(arq, Arquero.todas(r.stat));
        List<String> sinergias = new ArrayList<>();
        // cada grupo: {tipo, id, clave, nombre, stat, bonos propios}; un jugador es del grupo si su club/pais es el id,
        // la clave o el nombre
        List<String[]> grupos = new ArrayList<>();
        for (String[] e : equipos()) grupos.add(new String[]{"club", e[0], e[1], e[1], e[2], e[3]});
        for (Map<String, String> f : tabla("paises.txt"))
            if (f.get("id") != null && f.get("stat") != null && !f.get("stat").isEmpty())
                grupos.add(new String[]{"pais", f.get("id"), f.getOrDefault("pais", ""), f.getOrDefault("nombre", f.get("id")), f.get("stat"), ""});
        for (String[] g : grupos) {
            Map<String, String> de = g[0].equals("club") ? club : pais;
            int cuantos = 0;
            for (int c = 0; c <= r.ultimoNumero(); c++) {
                String id = c == 0 ? arq : c >= r.primerNumero() ? ids[c] : null;
                String v = id == null ? null : de.get(id);
                if (v != null && (v.equals(g[1]) || v.equals(g[2].toLowerCase()) || v.equals(g[3].toLowerCase()))) cuantos++;
            }
            // lo que suma cada escalon: el del grupo si lo dice su archivo, si no el de Reglas.sinergia
            String[] propios = g[5].isEmpty() ? new String[0] : g[5].split(";");
            int[] bonos = new int[r.sinergia.length];
            for (int k = 0; k < bonos.length; k++) bonos[k] = k < propios.length ? Integer.parseInt(propios[k]) : r.sinergia[k][1];
            int bono = 0;
            for (int k = 0; k < bonos.length; k++) if (cuantos >= r.sinergia[k][0]) bono = bonos[k];
            if (cuantos == 0) continue;
            String stat = g[4].toLowerCase();
            sinergias.add(g[3] + "|" + cuantos + "|" + stat + "|" + bono + "|" + g[0] + "|" + g[1] + "|"
                    + java.util.Arrays.stream(bonos).mapToObj(String::valueOf).collect(java.util.stream.Collectors.joining(";")));
            if (bono == 0) continue;
            for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) st[c] = sumar(st[c], stat, bono);
            ak = sumar(ak, stat, bono);
        }
        pas[1] = arq == null ? null : pasiva.get(arq); // el arquero tambien puede tener pasiva (Duelista, Vuelo)
        Plantel pl = new Plantel(ids, st, pas, arq, ak, r);
        pl.sinergias = sinergias;
        for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) {
            pl.clubes[c] = ids[c] == null ? null : club.get(ids[c]);
            pl.paises[c] = ids[c] == null ? null : pais.get(ids[c]);
        }
        pl.arqueroCalidad = calidad.get(arq);
        for (int c = r.primerNumero(); c <= r.ultimoNumero(); c++) pl.calidades[c] = ids[c] == null ? null : calidad.get(ids[c]);
        // capitan: el primero que tenga habilidad de capitan (el arquero, o el de menor camiseta)
        if (capitan.containsKey(arq)) {
            pl.capitan = capitan.get(arq);
            pl.capitanNum = 1;
        } else {
            for (int c = r.primerNumero(); c <= r.ultimoNumero() && pl.capitan == null; c++)
                if (ids[c] != null && capitan.containsKey(ids[c])) {
                    pl.capitan = capitan.get(ids[c]);
                    pl.capitanNum = c;
                }
        }
        return pl;
    }

    /**
     * data/equipo.txt: "id,nombre,stat" por linea (sin cabecera), y opcionalmente lo que suma en cada escalon
     * (3, 5 y 7 del club), en tirada: "005,brighton,salto,0.5,1,1.5". Sin eso, los de Reglas.sinergia.
     * Devuelve {id, nombre, stat, bonos en puntos de stat separados por ";" (o "")}.
     */
    private static List<String[]> equipos() {
        List<String[]> out = new ArrayList<>();
        String texto = leer("equipo.txt");
        if (texto == null) return out;
        for (String linea : texto.split("\\R")) {
            String[] c = linea.split(",", -1);
            if (c.length < 3 || !c[0].trim().matches("\\d+")) continue; // vacias o cabecera
            List<String> bonos = new ArrayList<>();
            for (int k = 3; k < c.length; k++)
                if (c[k].trim().matches("\\d+(\\.\\d+)?")) bonos.add(String.valueOf(Math.round(Double.parseDouble(c[k].trim()) * 10)));
            out.add(new String[]{c[0].trim(), c[1].trim(), c[2].trim(), String.join(";", bonos)});
        }
        return out;
    }

    /** Las stats de campo con +bono a la stat que dice la sinergia (si no es de campo, igual). */
    private static Stats sumar(Stats s, String stat, int b) {
        return switch (stat) {
            case "tiro" -> new Stats(s.tiro() + b, s.regate(), s.vision(), s.defensa(), s.pase(), s.salto(), s.cabezazo(), s.pelotaParada());
            case "regate" -> new Stats(s.tiro(), s.regate() + b, s.vision(), s.defensa(), s.pase(), s.salto(), s.cabezazo(), s.pelotaParada());
            case "vision" -> new Stats(s.tiro(), s.regate(), s.vision() + b, s.defensa(), s.pase(), s.salto(), s.cabezazo(), s.pelotaParada());
            case "defensa" -> new Stats(s.tiro(), s.regate(), s.vision(), s.defensa() + b, s.pase(), s.salto(), s.cabezazo(), s.pelotaParada());
            case "pase" -> new Stats(s.tiro(), s.regate(), s.vision(), s.defensa(), s.pase() + b, s.salto(), s.cabezazo(), s.pelotaParada());
            case "salto" -> new Stats(s.tiro(), s.regate(), s.vision(), s.defensa(), s.pase(), s.salto() + b, s.cabezazo(), s.pelotaParada());
            case "cabezazo", "cabesazo" -> new Stats(s.tiro(), s.regate(), s.vision(), s.defensa(), s.pase(), s.salto(), s.cabezazo() + b, s.pelotaParada());
            case "pelota_parada" -> new Stats(s.tiro(), s.regate(), s.vision(), s.defensa(), s.pase(), s.salto(), s.cabezazo(), s.pelotaParada() + b);
            default -> s;
        };
    }

    /** Lo mismo para el arquero (pase, vision, posicionamiento, retencion, atajada, reflejos). */
    private static Arquero sumar(Arquero a, String stat, int b) {
        return switch (stat) {
            case "pase" -> new Arquero(a.pase() + b, a.vision(), a.posicionamiento(), a.retencion(), a.atajada(), a.reflejos());
            case "vision" -> new Arquero(a.pase(), a.vision() + b, a.posicionamiento(), a.retencion(), a.atajada(), a.reflejos());
            case "posicionamiento" -> new Arquero(a.pase(), a.vision(), a.posicionamiento() + b, a.retencion(), a.atajada(), a.reflejos());
            case "retencion" -> new Arquero(a.pase(), a.vision(), a.posicionamiento(), a.retencion() + b, a.atajada(), a.reflejos());
            case "atajada" -> new Arquero(a.pase(), a.vision(), a.posicionamiento(), a.retencion(), a.atajada() + b, a.reflejos());
            case "reflejos" -> new Arquero(a.pase(), a.vision(), a.posicionamiento(), a.retencion(), a.atajada(), a.reflejos() + b);
            default -> a;
        };
    }

    /** Valor de la primera columna que exista (si no hay o no es un numero, r.stat). */
    private static int n(Map<String, String> f, Reglas r, String... cols) {
        return n(f, r.stat, cols);
    }

    /** Valor de la primera columna que exista (si no hay o no es un numero, porDefecto). */
    private static int n(Map<String, String> f, int porDefecto, String... cols) {
        for (String c : cols) {
            String v = f.get(c);
            if (v != null && v.matches("\\d+")) return Integer.parseInt(v);
        }
        return porDefecto;
    }

    /** Un archivo "col1,col2,..." con una fila por linea (columnas en minuscula; ignora lineas vacias y las que empiezan con #). */
    private static List<Map<String, String>> tabla(String archivo) {
        List<Map<String, String>> filas = new ArrayList<>();
        String texto = leer(archivo);
        if (texto == null) return filas;
        String[] cab = null;
        for (String linea : texto.split("\\R")) {
            if (linea.isBlank() || linea.startsWith("#")) continue;
            String[] c = linea.split(",", -1);
            if (cab == null) {
                cab = c;
                for (int i = 0; i < cab.length; i++) cab[i] = cab[i].trim().toLowerCase();
                continue;
            }
            Map<String, String> m = new HashMap<>();
            for (int i = 0; i < cab.length && i < c.length; i++) m.put(cab[i], c[i].trim());
            filas.add(m);
        }
        return filas;
    }

    /** Busca primero en src/futbol/data (asi se ven los cambios sin recompilar), si no en el classpath. */
    private static String leer(String archivo) {
        try {
            Path p = Path.of("src", "futbol", "data", archivo);
            if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            try (InputStream in = Datos.class.getResourceAsStream("/futbol/data/" + archivo)) {
                return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            System.err.println("No se pudo leer data/" + archivo + ": " + e.getMessage());
            return null;
        }
    }
}
