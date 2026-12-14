package futbol.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import futbol.motor.AccionDef;
import futbol.motor.Aereo;
import futbol.motor.Corner;
import futbol.motor.Prob;
import futbol.motor.Stats;
import futbol.motor.Bots;
import futbol.motor.Defensor;
import futbol.motor.Evento;
import futbol.motor.Opcion;
import futbol.motor.Partido;
import futbol.motor.Plantel;
import futbol.motor.Pos;
import futbol.motor.Reglas;
import futbol.motor.Situacion;
import futbol.motor.Tirada;

import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Juego jugable en el navegador: vos sos Azul, el bot es Rojo.
 * Correlo con el boton ▶ de IntelliJ y abri http://localhost:8080
 */
public class Servidor {
    static final int USUARIO = 0;

    private final Reglas reglas = new Reglas();
    private final Random rnd = new Random();
    /** La plantilla con la que juega Azul (null = la de data/planteles.txt). La elige el usuario en el menu. */
    private Datos.Alineacion alineacion;
    /** La partida del modo roguelike (Jugar), o null. Vive en memoria: si se reinicia el servidor, se pierde. */
    private Run run;
    private Partido partido = nuevoPartido();

    /** Un partido con los planteles de src/futbol/data (se vuelven a leer en cada partido nuevo). */
    private Partido nuevoPartido() {
        Plantel[] pl = Datos.planteles(reglas, alineacion);
        return new Partido(reglas, rnd, pl[0], pl[1]);
    }

    /**
     * La plantilla que manda el menu: arquero=008&j=001.3.1,002.3.2,... (id.fila.columna de cada jugador de campo,
     * en coordenadas de la cancha: fila 0 arriba, donde ataca Azul). Sin parametros, null (se queda con la que habia).
     */
    private Datos.Alineacion parsearAlineacion(Map<String, String> q) {
        if (q.get("arquero") == null || q.get("j") == null) return null;
        Map<String, Boolean> esArquero = new HashMap<>();
        for (Datos.Jugador j : Datos.jugadores()) esArquero.put(j.id(), j.arquero());
        String arq = q.get("arquero");
        if (!Boolean.TRUE.equals(esArquero.get(arq))) throw new IllegalArgumentException("En el arco va un arquero");
        String[] partes = q.get("j").split(",");
        if (partes.length != reglas.jugadoresCampo)
            throw new IllegalArgumentException("Hacen falta " + reglas.jugadoresCampo + " jugadores de campo");
        String[] ids = new String[partes.length];
        Pos[] puestos = new Pos[partes.length];
        java.util.Set<String> vistos = new java.util.HashSet<>();
        java.util.Set<Pos> casillas = new java.util.HashSet<>();
        for (int k = 0; k < partes.length; k++) {
            String[] c = partes[k].split("\\.");
            if (c.length != 3) throw new IllegalArgumentException("Plantilla inválida");
            Pos p = new Pos(Integer.parseInt(c[1]), Integer.parseInt(c[2]));
            if (!Boolean.FALSE.equals(esArquero.get(c[0]))) throw new IllegalArgumentException("Un arquero solo puede ir al arco");
            if (p.fila() < 0 || p.fila() >= reglas.filas || p.col() < 0 || p.col() >= reglas.columnas)
                throw new IllegalArgumentException("Casilla fuera de la cancha");
            if (!vistos.add(c[0]) || !casillas.add(p)) throw new IllegalArgumentException("Plantilla repetida");
            ids[k] = c[0];
            puestos[k] = p;
        }
        // la cinta (cualquiera de los 7) y el que patea los corners (uno de campo); opcionales
        String cap = q.get("capitan"), pat = q.get("pateador");
        if (cap != null && !cap.equals(arq) && !vistos.contains(cap)) throw new IllegalArgumentException("El capitán tiene que estar en la plantilla");
        if (pat != null && !vistos.contains(pat)) throw new IllegalArgumentException("El que patea tiene que ser de campo y estar en la plantilla");
        return new Datos.Alineacion(arq, ids, puestos, cap, pat);
    }

    /**
     * Las acciones del modo roguelike: casillas, nueva, cargar, borrar, guardar, estado, mover, fichar, jugar, cerrar,
     * alineacion, abandonar. Despues de cada una que cambia la partida, se guarda sola en su casilla (Guardado).
     */
    private void runApi(String accion, Map<String, String> q) {
        switch (accion) {
            case "estado", "casillas" -> {
                return;
            }
            case "nueva" -> {
                Run.Directiva d = Run.Directiva.valueOf(q.getOrDefault("directiva", "paciente").toUpperCase());
                Run.Tolerancia t = Run.Tolerancia.valueOf(q.getOrDefault("tolerancia", "moderada").toUpperCase());
                int casilla = Integer.parseInt(q.getOrDefault("casilla", "0"));
                if (casilla != 0) Guardado.archivo(casilla); // que exista la casilla
                run = new Run(d, t, rnd, reglas);
                run.casilla = casilla;
                partido = null;
                Guardado.guardar(run);
                return;
            }
            case "cargar" -> {
                int casilla = Integer.parseInt(q.getOrDefault("casilla", "0"));
                // la misma partida que esta abierta: sigue como esta (asi no se pierde un partido a medio jugar)
                if (run != null && run.casilla == casilla) return;
                run = Guardado.cargar(casilla, rnd, reglas);
                partido = null;
                return;
            }
            case "borrar" -> {
                int casilla = Integer.parseInt(q.getOrDefault("casilla", "0"));
                Guardado.borrar(casilla);
                if (run != null && run.casilla == casilla) run = null;
                return;
            }
            default -> {
            }
        }
        if (run == null) throw new IllegalStateException("No hay ninguna partida empezada");
        switch (accion) {
            case "guardar" -> {
                if (run.casilla < 1) throw new IllegalStateException("Esta partida no tiene casilla de guardado");
            }
            case "abandonar" -> {
                // abandonar es perderla: se borra de su casilla
                if (run.casilla > 0) Guardado.borrar(run.casilla);
                run = null;
                return;
            }
            case "mover" -> run.mover(Integer.parseInt(q.get("nodo")), reglas);
            case "fichar" -> run.fichar(q.get("id"));
            case "alineacion" -> {
                Datos.Alineacion a = parsearAlineacion(q);
                if (a == null) throw new IllegalArgumentException("Plantilla inválida");
                java.util.List<String> todos = new java.util.ArrayList<>(java.util.List.of(a.ids()));
                todos.add(a.arquero());
                for (String id : todos) if (!run.mazo.contains(id)) throw new IllegalArgumentException("Esa carta no es tuya");
                run.alineacion = a;
            }
            case "jugar" -> {
                if (!run.estado.equals("previa")) throw new IllegalStateException("No hay ningún partido por jugar");
                if (run.alineacion.arquero() == null || run.alineacion.ids().length < reglas.jugadoresCampo)
                    throw new IllegalStateException("La plantilla está incompleta: hace falta un arquero y 6 de campo");
                // el partido dura lo que diga el encuentro (las reglas son las mismas, salvo los turnos)
                Reglas rr = new Reglas();
                rr.turnosPartido = run.encuentro.turnos();
                Plantel[] pl = Datos.planteles(rr, run.alineacion, run.encuentro.rival());
                partido = new Partido(rr, rnd, pl[0], pl[1]);
                tiroPendiente = null;
                run.estado = "partido";
            }
            case "cerrar" -> run.cerrarPartido(partido, reglas);
            default -> throw new IllegalArgumentException("No existe: " + accion);
        }
        Guardado.guardar(run); // guardado automatico en su casilla
    }

    /** La plantilla para el menu: la que se esta usando (o la de data/planteles.txt) y todos los jugadores. */
    private String plantillaJson() {
        Plantel az = Datos.planteles(reglas, alineacion)[0];
        Json j = new Json().abrir();
        j.num("filas", reglas.filas).num("columnas", reglas.columnas)
                .num("pesoFila", reglas.pesoPuestoFila).num("pesoColumna", reglas.pesoPuestoColumna);
        if (az.arqueroId != null) j.str("arquero", az.arqueroId);
        String capId = az.capitanNum == 1 ? az.arqueroId : az.capitanNum > 1 ? az.ids[az.capitanNum] : null;
        if (capId != null) j.str("capitan", capId);
        if (az.pateador > 1 && az.ids[az.pateador] != null) j.str("pateador", az.ids[az.pateador]);
        // escalones de la sinergia de club: {desde cuantos, bono en puntos de stat}
        j.lista("sinergia");
        for (int[] esc : reglas.sinergia) j.item().num("desde", esc[0]).num("bono", esc[1]).cerrar();
        j.cerrarLista();
        // sin repetir jugadores (si planteles.txt pone al mismo en dos camisetas, el lugar repetido
        // lo ocupa el primer jugador de campo que no este)
        List<Datos.Jugador> todos = Datos.jugadores();
        java.util.Set<String> usados = new java.util.HashSet<>();
        j.lista("titulares");
        for (int n = reglas.primerNumero(); n <= reglas.ultimoNumero(); n++) {
            String id = az.ids[n];
            if (id == null || !usados.add(id)) {
                id = todos.stream().filter(x -> !x.arquero() && !usados.contains(x.id())).map(Datos.Jugador::id)
                        .findFirst().orElse(null);
                if (id == null) continue;
                usados.add(id);
            }
            j.item().str("id", id).num("f", az.puestos[n].fila()).num("c", az.puestos[n].col()).cerrar();
        }
        j.cerrarLista();
        j.lista("jugadores");
        for (Datos.Jugador x : Datos.jugadores()) j.item().str("id", x.id()).bool("arquero", x.arquero()).cerrar();
        j.cerrarLista();
        return j.cerrar().toString();
    }

    public static void main(String[] args) throws IOException {
        int puerto = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        new Servidor().iniciar(puerto);
    }

    void iniciar(int puerto) throws IOException {
        HttpServer server;
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", puerto), 0);
        } catch (java.net.BindException e) {
            System.err.println("El puerto " + puerto + " ya está en uso: seguramente ya hay otro Servidor corriendo."
                    + " Cerralo (botón stop rojo en IntelliJ) y volvé a darle ▶.");
            System.exit(1);
            return;
        }
        server.createContext("/api/", this::api);
        server.createContext("/", this::estatico);
        server.start();
        String url = "http://localhost:" + puerto;
        System.out.println("Juego corriendo en " + url + "  (Ctrl+F2 / boton stop en IntelliJ para cortarlo)");
        try {
            if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception ignored) {
            // si no puede abrir el navegador solo, se abre a mano
        }
    }

    // ------------------------------------------------------------------
    // API
    // ------------------------------------------------------------------
    private synchronized void api(HttpExchange ex) throws IOException {
        String ruta = ex.getRequestURI().getPath();
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        try {
            if (ruta.startsWith("/api/run/")) {
                runApi(ruta.substring("/api/run/".length()), q);
                Json j = new Json().abrir();
                if (run == null) j.bool("activa", false);
                else run.json(j, partido);
                Run.jsonTolerancias(j);
                Guardado.jsonCasillas(j);
                responder(ex, 200, "application/json", j.cerrar().toString());
                return;
            }
            if (ruta.equals("/api/plantilla")) {
                responder(ex, 200, "application/json", plantillaJson());
                return;
            }
            switch (ruta) {
                case "/api/estado" -> {
                }
                case "/api/nuevo" -> {
                    Datos.Alineacion a = parsearAlineacion(q);
                    if (a != null) alineacion = a;
                    partido = nuevoPartido();
                    tiroPendiente = null;
                }
                case "/api/atacar" -> {
                    if (partido.terminado || partido.con != USUARIO) throw new IllegalStateException("No estás atacando");
                    int i = Integer.parseInt(q.get("opcion"));
                    if (i < 0 || i >= partido.sit.opciones.size()) throw new IllegalArgumentException("Opción inválida");
                    int zona = -1;
                    if (partido.sit.opciones.get(i).tipo() == Opcion.Tipo.TIRO) zona = partido.zonaRel(zonaArco(q));
                    partido.resolver(i, Bots.DEF_MIXTO.elegir(partido), zona, -1);
                }
                case "/api/defender" -> {
                    if (partido.terminado || partido.con == USUARIO) throw new IllegalStateException("No estás defendiendo");
                    if (tiroPendiente != null) throw new IllegalStateException("Rojo ya pateó: elegí dónde se tira tu arquero");
                    AccionDef acc = parsearAccion(q);
                    int ia = Bots.ATK_MIXTO.elegir(partido);
                    if (partido.sit.opciones.get(ia).tipo() == Opcion.Tipo.TIRO) {
                        // el bot patea: antes de resolver, el usuario elige a donde se tira su arquero
                        tiroPendiente = new TiroPendiente(ia, partido.sit.normalizar(acc), Bots.apuntar(partido));
                    } else {
                        partido.resolver(ia, acc);
                    }
                }
                case "/api/atajar" -> {
                    if (tiroPendiente == null) throw new IllegalStateException("No hay ningún tiro para atajar");
                    TiroPendiente t = tiroPendiente;
                    int zona = partido.zonaRel(zonaArco(q));
                    tiroPendiente = null;
                    partido.resolver(t.ia(), t.acc(), t.zona(), zona);
                }
                case "/api/centrar" -> {
                    // centro del usuario a la casilla f,c (de la cancha)
                    if (partido.terminado || partido.con != USUARIO || partido.fase != Partido.Fase.NORMAL)
                        throw new IllegalStateException("No podés centrar ahora");
                    Pos dest = partido.relativa(new Pos(Integer.parseInt(q.get("f")), Integer.parseInt(q.get("c"))));
                    int i = -1;
                    for (int k = 0; k < partido.sit.opciones.size(); k++) {
                        Opcion o = partido.sit.opciones.get(k);
                        if (o.tipo() == Opcion.Tipo.CENTRO && o.zona().equals(dest)) i = k;
                    }
                    if (i < 0) throw new IllegalArgumentException("No se puede centrar ahí");
                    // centro al area: el punto de la grilla fina (como se ve en la pantalla) adonde va
                    Corner.Punto punto = null;
                    if (q.containsKey("pf") && q.containsKey("pc"))
                        punto = partido.puntoDesdePantalla(Integer.parseInt(q.get("pf")), Integer.parseInt(q.get("pc")));
                    partido.resolver(i, Bots.DEF_MIXTO.elegir(partido), -1, -1, punto);
                }
                case "/api/aereo" -> {
                    // lo que elige el usuario en el duelo aereo; el bot elige lo suyo
                    if (partido.terminado || partido.fase != Partido.Fase.AEREO) throw new IllegalStateException("No hay duelo aéreo");
                    boolean ataca = partido.con == USUARIO;
                    Aereo.Accion mia = parsearAereo(q);
                    if (!partido.valida(mia, ataca)) throw new IllegalArgumentException("Acción inválida en el duelo aéreo");
                    if (ataca) {
                        partido.resolverAereo(mia, Bots.aereoDef(partido), -1);
                    } else {
                        int arq = q.containsKey("arquero") ? partido.zonaRel(Integer.parseInt(q.get("arquero"))) : -1;
                        if (arq > 5) arq = -1;
                        partido.resolverAereo(Bots.aereoAtk(partido), mia, arq);
                    }
                }
                case "/api/corner" -> {
                    if (partido.terminado || partido.fase != Partido.Fase.CORNER) throw new IllegalStateException("No hay córner");
                    if (partido.con == USUARIO) {
                        partido.resolverCorner(Integer.parseInt(q.get("receptor")), Bots.cornerDef(partido));
                    } else {
                        Corner.Punto mover = q.containsKey("f")
                                ? partido.puntoDesdePantalla(Integer.parseInt(q.get("f")), Integer.parseInt(q.get("c"))) : null;
                        partido.resolverCorner(Bots.cornerAtk(partido), mover);
                    }
                }
                default -> {
                    responder(ex, 404, "application/json", "{\"error\":\"no existe\"}");
                    return;
                }
            }
            responder(ex, 200, "application/json", estadoJson());
        } catch (IllegalStateException | IllegalArgumentException e) {
            // pedido que no corresponde (ej. la pagina quedo desactualizada): la pagina se resincroniza sola
            responder(ex, 400, "application/json", "{\"error\":" + Json.str(String.valueOf(e.getMessage())) + "}");
        } catch (Throwable e) {
            // error inesperado: lo mostramos en la consola de IntelliJ en vez de cortar la conexion
            System.err.println("Error inesperado en " + ruta + "?" + ex.getRequestURI().getRawQuery());
            e.printStackTrace();
            responder(ex, 500, "application/json",
                    "{\"error\":" + Json.str("Error interno: " + e + " (mirá la consola de IntelliJ)") + "}");
        }
    }

    /** Tiro del bot esperando a que el usuario elija a donde se tira su arquero (zona relativa al que patea). */
    private record TiroPendiente(int ia, AccionDef acc, int zona) {
    }

    private TiroPendiente tiroPendiente;

    /** zona=0..5 del arco, como se ve en la pantalla (fila * 3 + columna, columna 0 = lado de la columna A). */
    private static int zonaArco(Map<String, String> q) {
        int z = Integer.parseInt(q.getOrDefault("zona", "-1"));
        if (z < 0 || z > 5) throw new IllegalArgumentException("Zona del arco inválida");
        return z;
    }

    /** accion=pase&f=&c= | tiro&zona= | control | despeje (f/c y zona como se ven en la pantalla). */
    private Aereo.Accion parsearAereo(Map<String, String> q) {
        Aereo.Accion.Tipo t = Aereo.Accion.Tipo.valueOf(q.getOrDefault("accion", "").toUpperCase());
        return switch (t) {
            case PASE -> new Aereo.Accion(t, partido.relativa(new Pos(Integer.parseInt(q.get("f")), Integer.parseInt(q.get("c")))), -1);
            case TIRO -> new Aereo.Accion(t, null, partido.zonaRel(zonaArco(q)));
            default -> Aereo.Accion.de(t);
        };
    }

    /** accion=presionar | marcar&f=&c= (jugador rival) | proteger&f=&c= (casilla). f/c en coordenadas de la cancha. */
    private AccionDef parsearAccion(Map<String, String> q) {
        AccionDef.Tipo t = AccionDef.Tipo.valueOf(q.getOrDefault("accion", "").toUpperCase());
        if (t == AccionDef.Tipo.PRESIONAR) return AccionDef.presionar();
        if (t == AccionDef.Tipo.DESCANSAR) return AccionDef.descansar(partido.sit.libre);
        Pos abs = new Pos(Integer.parseInt(q.get("f")), Integer.parseInt(q.get("c")));
        AccionDef acc = new AccionDef(t, partido.relativa(abs));
        if (!partido.sit.valida(acc, partido.r)) throw new IllegalArgumentException("Acción inválida");
        return acc;
    }

    private String estadoJson() {
        Partido p = partido;
        Json j = new Json().abrir();
        j.num("turno", p.turno).num("turnosTotales", p.r.turnosPartido)
                .arrNum("goles", p.goles[0], p.goles[1])
                .str("ataca", p.nombres[p.con])
                .str("rol", p.con == USUARIO ? "ataque" : "defensa")
                .bool("terminado", p.terminado)
                .num("energiaMax", p.r.energiaMax)
                .bool("atajar", tiroPendiente != null && !p.terminado)
                .str("fase", p.fase.name().toLowerCase());
        // energia de los dos planteles: energias[equipo] = [{num, energia}]
        j.lista("planteles");
        for (int e = 0; e < 2; e++) {
            // id = jugador de src/futbol/data que lleva esa camiseta (para su cara y su carta)
            Plantel pl = p.planteles[e];
            j.item().str("equipo", p.nombres[e]);
            if (pl.arqueroId != null) j.str("arquero", pl.arqueroId);
            // capitan del equipo (clave de data/capitanes.txt) y su camiseta (1 = el arquero)
            if (pl.capitan != null) j.str("capitan", pl.capitan).num("capitanNum", pl.capitanNum);
            // sinergias de equipo: [{club, cuantos, stat, bono}]
            j.lista("sinergias");
            for (String sg : pl.sinergias) {
                String[] x = sg.split("\\|");
                j.item().str("club", x[0]).num("cuantos", Integer.parseInt(x[1])).str("stat", x[2])
                        .num("bono", Integer.parseInt(x[3]));
                if (x.length > 5) j.str("tipo", x[4]).str("id", x[5]);
                if (x.length > 6) j.str("bonos", x[6]); // lo que suma cada escalon (3, 5, 7), en puntos de stat
                j.cerrar();
            }
            j.cerrarLista();
            j.lista("jugadores");
            for (int n = p.r.primerNumero(); n <= p.r.ultimoNumero(); n++) {
                j.item().num("num", n).num("energia", p.energia[e][n]);
                if (pl.ids[n] != null) j.str("id", pl.ids[n]);
                if (pl.pasivas[n] != null) j.str("pasiva", pl.pasivas[n]);
                if (pl.calidades[n] != null) j.str("calidad", pl.calidades[n]);
                if (pl.capitanNum == n && pl.capitan != null) j.str("capitan", pl.capitan);
                // Sigilo / Estrella / Ballesta: cargas que le quedan y cuantas puede tener
                if (p.cargasMax(e, n) > 0) {
                    j.num("cargas", p.cargas[e][n]).num("cargasMax", p.cargasMax(e, n));
                    if (p.habilidadActiva(e, n)) j.bool("activa", true);
                }
                j.cerrar();
            }
            j.cerrarLista().cerrar();
        }
        j.cerrarLista();

        // en el modo roguelike: lo que pide la directiva y como va
        if (run != null && run.estado.equals("partido")) {
            j.obj("run");
            run.json(j, p);
            j.cerrar();
        }
        j.lista("eventos");
        for (Evento e : p.eventos) {
            j.item().str("tipo", e.tipo()).str("texto", e.texto());
            if (e.tirada() != null) tirada(j, e.tirada());
            j.cerrar();
        }
        j.cerrarLista();

        if (p.jugada != null) {
            Partido.Jugada ju = p.jugada;
            j.obj("jugada").num("atacante", ju.atacante).str("tipo", ju.tipo.name().toLowerCase())
                    .str("defensa", ju.defensa.name().toLowerCase())
                    .str("resultado", ju.resultado).num("libreGana", ju.libreGana)
                    .num("libreNum", ju.libreNum).num("portadorNum", ju.portadorNum).num("receptorNum", ju.receptorNum)
                    .num("costo", ju.costo).bool("cansado", ju.cansado)
                    .num("costoAtk", ju.costoAtk).bool("atkCansado", ju.atkCansado)
                    .num("zonaTiro", ju.zonaTiro).num("zonaArquero", ju.zonaArquero).num("colCruzada", ju.colCruzada)
                    .arrNum("tapadas", ju.tapadas.stream().mapToInt(Integer::intValue).toArray())
                    .arrNum("malusTapadas", ju.malusTapadas).bool("tarde", ju.tarde)
                    .str("fase", ju.fase).num("aereoAtkNum", ju.aereoAtkNum).num("aereoDefNum", ju.aereoDefNum)
                    .num("aereoDef2Num", ju.aereoDef2Num)
                    .bool("arqueroSale", ju.arqueroSale).bool("arqueroGana", ju.arqueroGana)
                    .num("aereoGana", ju.aereoGana).bool("desventaja", ju.desventaja)
                    .str("accionAtk", ju.accionAtk).str("accionDef", ju.accionDef);
            if (ju.lateral != null) {
                j.obj("lateral").num("f", ju.lateral.fila()).num("c", ju.lateral.col()).cerrar();
                j.str("lateralResultado", ju.lateralResultado);
            }
            if (ju.pique != null) j.obj("pique").num("f", ju.pique.fila()).num("c", ju.pique.col()).cerrar();
            if (ju.humo != null) j.str("humo", ju.humo);
            if (ju.desmarque) j.bool("desmarque", true);
            if (ju.aereoAtkDesde != null) j.obj("aereoAtkDesde").num("f", ju.aereoAtkDesde.fila()).num("c", ju.aereoAtkDesde.col()).cerrar();
            if (ju.aereoDefDesde != null) j.obj("aereoDefDesde").num("f", ju.aereoDefDesde.fila()).num("c", ju.aereoDefDesde.col()).cerrar();
            if (ju.aereoDef2Desde != null) j.obj("aereoDef2Desde").num("f", ju.aereoDef2Desde.fila()).num("c", ju.aereoDef2Desde.col()).cerrar();
            if (ju.cornerReceptor != null) j.arrNum("cornerReceptor", ju.cornerReceptor);
            if (ju.cornerMovio != null) j.arrNum("cornerMovio", ju.cornerMovio);
            j.obj("desde").num("f", ju.desde.fila()).num("c", ju.desde.col()).cerrar();
            if (ju.destino != null) j.obj("destino").num("f", ju.destino.fila()).num("c", ju.destino.col()).cerrar();
            if (ju.defensaZona != null)
                j.obj("defensaZona").num("f", ju.defensaZona.fila()).num("c", ju.defensaZona.col()).cerrar();
            if (ju.corteEn != null) j.obj("corteEn").num("f", ju.corteEn.fila()).num("c", ju.corteEn.col()).cerrar();
            if (ju.libre != null) j.obj("libre").num("f", ju.libre.fila()).num("c", ju.libre.col()).cerrar();
            if (ju.reboteEn != null) j.obj("reboteEn").num("f", ju.reboteEn.fila()).num("c", ju.reboteEn.col()).cerrar();
            j.cerrar();
        }

        j.lista("resumen");
        p.resumen.forEach((k, v) -> j.item().str("nombre", k).num("azul", v[0]).num("rojo", v[1]).cerrar());
        j.cerrarLista();

        if (!p.terminado && p.fase == Partido.Fase.AEREO) aereoJson(j, p);
        if (!p.terminado && p.fase == Partido.Fase.CORNER) cornerJson(j, p);
        if (!p.terminado && p.fase == Partido.Fase.NORMAL) {
            Situacion s = p.sit;
            pos(j, "pelota", p, s.pelota);
            pos(j, "libre", p, s.libre);
            if (s.estrellaNueva) j.bool("estrellaNueva", true);
            j.num("encima", s.encima)
                    .num("portador", s.portador).num("portadorEnergia", s.portadorEnergia)
                    .num("costoExtraMover", p.r.costoExtraMover).num("malusAtkSinEnergia", p.r.malusAtkSinEnergia)
                    .num("libreNum", s.libreNum).num("libreEnergia", s.libreEnergia).num("alcance", s.alcance())
                    .bool("libreAncla", s.libreAncla)
                    .num("costoPresion", s.costo(AccionDef.presionar()))
                    .bool("puedePresionar", s.valida(AccionDef.presionar(), p.r));
            // linea del offside: el borde de la fila del ultimo defensor, solo en campo rival.
            // lineaY = altura en la cancha (0 = arriba, 1 = abajo); se omite si nadie puede quedar en offside.
            int linea = Math.min(s.lineaOffside, p.r.filaMaxOffside + 1);
            if (linea > 0) {
                double y = p.con == 0 ? (double) linea / p.r.filas : (double) (p.r.filas - linea) / p.r.filas;
                j.num("lineaY", y);
            }
            j.lista("opciones");
            for (int i = 0; i < s.opciones.size(); i++) {
                Opcion o = s.opciones.get(i);
                // la opcion extra de Metavision: si defendes no la ves
                if (s.oculta[i] && p.con != USUARIO) continue;
                if (o.tipo() == Opcion.Tipo.CENTRO) {
                    // centro a esta casilla: chance, si es offside, y quienes irian a buscarlo
                    j.item().num("i", i).str("tipo", "centro").str("zonaNombre", p.etiqueta(o.zona()));
                    pos(j, "zona", p, o.zona());
                    j.num("prob", s.probVisible(i, p.r, p.atk(), p.def())).bool("offside", s.offside[i])
                            .bool("lejos", Situacion.distancia(s.pelota, o.zona()) >= 3).bool("area", p.r.enArea(o.zona()))
                            .num("costoAtk", s.costoAtk(i)).bool("sinEnergia", s.sinEnergia(i));
                    if (p.r.enArea(o.zona())) {
                        // centro al area: se elige el punto de la grilla fina; chance de que salga el arquero por fila
                        boolean pelotazo = Situacion.distancia(s.pelota, o.zona()) >= p.r.distPelotazo;
                        int bk = Prob.bonus(p.arqDef().posicionamiento());
                        int[] sale = new int[p.r.cornerFilas]; // en %, fila 0 = area chica
                        for (int f = 0; f < sale.length; f++) {
                            int u = p.r.umbralSalidaCentro[Math.min(f, p.r.umbralSalidaCentro.length - 1)];
                            sale[f] = pelotazo ? 100 : u > 20 ? 0 : (int) Math.round(100 * Prob.supera(bk, u));
                        }
                        j.bool("pelotazo", pelotazo).arrNum("saleArquero", sale)
                                .num("puntoColIzq", p.con == 0 ? (o.zona().col() <= 1 ? 0 : 3) : (o.zona().col() <= 1 ? 3 : 0));
                    }
                    int rc = s.receptorCentro(i);
                    if (rc >= 0) {
                        j.obj("vaAtk").num("num", s.numOpcion[rc]);
                        pos(j, "zona", p, s.opciones.get(rc).zona());
                        j.cerrar();
                    }
                    int[] dc = s.defensorCentro(i, null);
                    if (dc != null) {
                        j.obj("vaDef").num("num", dc[2]);
                        pos(j, "zona", p, new Pos(dc[0], dc[1]));
                        j.cerrar();
                    }
                    j.cerrar();
                    continue;
                }
                j.item().num("i", i).str("tipo", o.tipo().name().toLowerCase())
                        .str("texto", p.describir(o)).str("zonaNombre", p.etiqueta(o.zona()));
                pos(j, "zona", p, o.zona());
                j.num("prob", s.probVisible(i, p.r, p.atk(), p.def()))
                        .num("cubren", s.cover[i]);
                if (o.tipo() == Opcion.Tipo.PASE) j.num("num", s.numOpcion[i]);
                if (s.oculta[i]) j.bool("metavision", true);
                // el receptor esta con humo (Sigilo o Estrella): si llega aca defendiendo, es que lo ves con Metavision
                if (o.tipo() == Opcion.Tipo.PASE && s.humo.containsKey(s.numOpcion[i])) j.str("humo", s.humo.get(s.numOpcion[i]));
                // Desmarcarse: los de su casilla no cortan el pase (y si es en el area, el marcador le queda encima)
                if (s.desmarca[i]) j.bool("desmarque", true).num("seEscapaDe", s.coverAntes[i]).bool("desmarqueArea", p.r.enArea(o.zona()));
                // pase al espacio (Metavision): de donde sale corriendo el receptor
                if (s.corre[i] != null) {
                    j.bool("alEspacio", true);
                    pos(j, "desde", p, s.corre[i]);
                }
                if (o.tipo() == Opcion.Tipo.TIRO) {
                    // columnas del arco (en la pantalla): cruzada, recta y las que tapan los defensores que se ven
                    java.util.Set<Integer> tap = tiroPendiente != null ? s.columnasTapadas(tiroPendiente.acc()) : s.columnasTapadas(null);
                    j.num("cruzada", p.colAbs(s.colCruzada())).num("recta", p.colAbs(s.colRecta()))
                            .arrNum("tapadas", tap.stream().mapToInt(p::colAbs).toArray())
                            .arrNum("malusTapadas", malusPantalla(p, s.malusColumnas(tiroPendiente != null ? tiroPendiente.acc() : null)))
                            .num("distancia", p.r.malusTiro(s.pelota)).bool("enArea", p.r.enArea(s.pelota))
                            .num("presion", s.malusPresionTiro(null, p.r))
                            .num("costoAtk", s.costoAtk(i)).bool("sinEnergia", s.sinEnergia(i))
                            .bool("presionTarde", !s.presionLlega(AccionDef.presionar()));
                    if (s.frente() != null) pos(j, "frente", p, s.frente());
                }
                if (o.tipo() == Opcion.Tipo.PASE) {
                    j.num("distancia", Situacion.distancia(s.pelota, o.zona())).bool("offside", s.offside[i]);
                    Pos enCamino = s.interpuesto(i, null);
                    if (enCamino != null) j.str("enCamino", p.etiqueta(enCamino));
                }
                // lo que pasaria con cada accion del defensor controlado (para mostrar al defender)
                j.num("siPresiona", s.probSi(i, AccionDef.presionar(), p.r, p.atk(), p.def()));
                j.num("siDescansa", s.probSi(i, AccionDef.descansar(s.libre), p.r, p.atk(), p.def()));
                if (o.tipo() == Opcion.Tipo.PASE)
                    j.num("siMarca", s.probSi(i, new AccionDef(AccionDef.Tipo.MARCAR, s.zonaReceptor(i)), p.r, p.atk(), p.def()));
                if (o.tipo() != Opcion.Tipo.TIRO)
                    j.num("siProtege", s.probSi(i, s.normalizar(new AccionDef(AccionDef.Tipo.PROTEGER, o.zona())), p.r, p.atk(), p.def()));
                j.cerrar();
            }
            j.cerrarLista();
            j.lista("defensores");
            for (Defensor d : s.defensores) {
                j.item().str("rol", d.rol()).bool("persistente", d.persistente())
                        .num("num", d.num()).num("energia", p.energia[1 - p.con][d.num()]);
                pos(j, "zona", p, d.zona());
                j.cerrar();
            }
            j.cerrarLista();
        }
        return j.cerrar().toString();
    }

    /** Duelo aereo pendiente: quienes van, ventajas, chances, y a quien se le puede pasar de cabeza. */
    private static void aereoJson(Json j, Partido p) {
        Aereo a = p.aereo;
        Stats sa = p.atk(), sd = p.def();
        pos(j, "pelota", p, a.celda());
        j.obj("aereo");
        pos(j, "celda", p, a.celda());
        j.num("atkNum", a.atkNum()).num("defNum", a.defNum()).num("def2Num", a.def2Num())
                .num("ventajaAtk", a.ventajaAtk()).num("ventajaDef", a.ventajaDef())
                .bool("puedeRematar", a.puedeRematar(p.r))
                .num("probAtk", Prob.ganaDuelo(Prob.bonus(sa.salto()) + a.ventajaAtk() + p.torreAtk(a) + p.duelistaAereo(a)[0] + p.dominioAereo(p.con),
                        Prob.bonus(sd.salto()) + a.ventajaDef() + p.torreDef(a) + p.duelistaAereo(a)[1] + p.dominioAereo(1 - p.con)))
                .num("probAtkControl", Prob.ganaDuelo(Prob.bonus(sa.salto()) + a.ventajaAtk() + p.torreAtk(a) + p.duelistaAereo(a)[0] + p.dominioAereo(p.con)
                        - p.r.malusControlAereo, Prob.bonus(sd.salto()) + a.ventajaDef() + p.torreDef(a) + p.duelistaAereo(a)[1] + p.dominioAereo(1 - p.con)))
                .num("cruzada", p.colAbs(a.celda().col() <= 1 ? 2 : 0)).num("recta", p.colAbs(a.celda().col() <= 1 ? 0 : 2))
                .str("celdaNombre", p.etiqueta(a.celda()));
        pos(j, "atkDesde", p, a.atkDesde());
        pos(j, "defDesde", p, a.defDesde());
        j.lista("companeros");
        for (int k = 0; k < a.companeros().size(); k++) {
            Pos c = a.companeros().get(k);
            int cubren = 0;
            for (Defensor d : a.defensores()) if (d.zona().equals(c)) cubren++;
            j.item().num("num", a.companerosNum().get(k)).num("cubren", cubren)
                    .num("prob", Prob.supera(Prob.bonus(sa.cabezazo()), p.r.umbralPase[Math.min(cubren, 3)]));
            pos(j, "zona", p, c);
            j.cerrar();
        }
        j.cerrarLista();
        j.lista("defensores");
        for (Defensor d : a.defensores()) {
            int cubren = 0;
            for (Pos c : a.companeros()) if (c.equals(d.zona())) cubren++;
            j.item().num("num", d.num()).num("cubren", cubren).str("rol", d.rol())
                    .num("prob", Prob.supera(Prob.bonus(sd.cabezazo()), p.r.umbralPase[Math.min(cubren, 3)]));
            pos(j, "zona", p, d.zona());
            j.cerrar();
        }
        j.cerrarLista();
        j.cerrar();
    }

    /** Corner: la grilla fina del area con atacantes y defensores (como se ven en la pantalla). */
    private static void cornerJson(Json j, Partido p) {
        Corner c = p.corner;
        Stats sa = p.atk();
        pos(j, "pelota", p, new Pos(0, c.lado()));
        j.obj("corner").num("filas", p.r.cornerFilas).num("cols", p.r.cornerCols).num("pateador", c.pateador())
                .bool("arcoArriba", p.con == 0);
        pos(j, "bandera", p, new Pos(0, c.lado()));
        pos(j, "casillaIzq", p, new Pos(0, p.con == 0 ? 1 : 2));
        pos(j, "casillaDer", p, new Pos(0, p.con == 0 ? 2 : 1));
        j.lista("atacantes");
        for (int k = 0; k < c.atacantes().size(); k++) {
            Corner.Punto a = c.atacantes().get(k);
            int[] pp = p.puntoPantalla(a);
            int peg = Corner.pegados(a, c.defensores());
            int u = p.r.umbralCorner[Math.min(peg, p.r.umbralCorner.length - 1)];
            j.item().num("k", k).num("num", c.atkNums().get(k)).num("f", pp[0]).num("c", pp[1])
                    .num("pegados", peg).num("umbral", u).num("prob", Prob.supera(Prob.bonus(sa.pelotaParada()), u))
                    .bool("areaChica", a.fila() == 0).cerrar();
        }
        j.cerrarLista();
        j.lista("defensores");
        for (int k = 0; k < c.defensores().size(); k++) {
            int[] pp = p.puntoPantalla(c.defensores().get(k));
            j.item().num("num", c.defNums().get(k)).num("f", pp[0]).num("c", pp[1]).bool("controlado", k == c.controlado()).cerrar();
        }
        j.cerrarLista();
        j.cerrar();
    }

    /** El malus de cada columna del arco pasado a columnas de la pantalla. */
    private static int[] malusPantalla(Partido p, int[] m) {
        int[] out = new int[3];
        for (int c = 0; c < 3; c++) out[p.colAbs(c)] = m[c];
        return out;
    }

    private static void tirada(Json j, Tirada t) {
        j.obj("tirada").str("titulo", t.titulo()).bool("ganaA", t.ganaA()).str("resultado", t.resultado());
        lado(j, "a", t.a());
        lado(j, "b", t.b());
        j.cerrar();
    }

    private static void lado(Json j, String k, Tirada.Lado l) {
        j.obj(k).str("nombre", l.nombre()).num("equipo", l.equipo()).str("stat", l.stat())
                .num("dado", l.dado()).num("bono", l.bono()).num("extra", l.extra())
                .str("extraTxt", l.extraTxt()).num("total", l.total()).cerrar();
    }

    private static void pos(Json j, String k, Partido p, Pos rel) {
        Pos a = p.absoluta(rel);
        j.obj(k).num("f", a.fila()).num("c", a.col()).cerrar();
    }

    // ------------------------------------------------------------------
    // Archivos estaticos (HTML / CSS / JS)
    // ------------------------------------------------------------------
    private static final Map<String, String> TIPOS = Map.of(
            "html", "text/html; charset=utf-8",
            "css", "text/css; charset=utf-8",
            "js", "application/javascript; charset=utf-8",
            "svg", "image/svg+xml",
            "txt", "text/plain; charset=utf-8",
            "png", "image/png");

    private void estatico(HttpExchange ex) throws IOException {
        String ruta = ex.getRequestURI().getPath();
        if (ruta.equals("/")) ruta = "/index.html";
        if (ruta.contains("..")) {
            responder(ex, 400, "text/plain", "ruta invalida");
            return;
        }
        byte[] datos = leerRecurso(ruta.substring(1));
        // los simbolos (src/futbol/visual/habilidades) en el color de la calidad del jugador: ?calidad=bronze|plata|oro|diamond
        if (datos != null && ruta.startsWith("/visual/habilidades/") && ruta.endsWith(".svg"))
            datos = colorCalidad(datos, query(ex.getRequestURI().getRawQuery()).get("calidad"));
        if (datos == null) {
            responder(ex, 404, "text/plain", "no encontrado: " + ruta);
            return;
        }
        String ext = ruta.substring(ruta.lastIndexOf('.') + 1);
        ex.getResponseHeaders().set("Content-Type", TIPOS.getOrDefault(ext, "application/octet-stream"));
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(200, datos.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(datos);
        }
    }

    /**
     * Los simbolos se dibujan en dorado (el de oro): estos son sus tonos, del mas claro al contorno de la cinta.
     * Para otra calidad se cambian por los de esa paleta.
     */
    private static final String[] DORADO = {"#ffe27a", "#f2c230", "#d4a017", "#c8920f", "#7a5506"};
    private static final Map<String, String[]> PALETAS = Map.of(
            "bronze", new String[]{"#f6c08f", "#d98d4e", "#a95d2a", "#94501f", "#4f2a0c"},
            "bronce", new String[]{"#f6c08f", "#d98d4e", "#a95d2a", "#94501f", "#4f2a0c"},
            "plata", new String[]{"#ffffff", "#d9dee3", "#9aa5b0", "#8a949e", "#3f464d"},
            "diamond", new String[]{"#e8fdff", "#8ee8ff", "#3db8ec", "#2a98d4", "#0d4a6e"},
            "diamante", new String[]{"#e8fdff", "#8ee8ff", "#3db8ec", "#2a98d4", "#0d4a6e"});

    private static byte[] colorCalidad(byte[] svg, String calidad) {
        String[] pal = calidad == null ? null : PALETAS.get(calidad.toLowerCase());
        if (pal == null) return svg;
        String t = new String(svg, StandardCharsets.UTF_8);
        for (int i = 0; i < DORADO.length; i++) t = t.replace(DORADO[i], pal[i]).replace(DORADO[i].toUpperCase(), pal[i]);
        return t.getBytes(StandardCharsets.UTF_8);
    }

    /** Busca primero en src (asi ves los cambios de HTML/CSS sin recompilar), si no en el classpath. */
    private byte[] leerRecurso(String nombre) throws IOException {
        // imagenes de los jugadores: src/futbol/visual/...
        // y los datos de los jugadores (src/futbol/data/...): de ahi salen los stats de las cartas
        if (nombre.startsWith("visual/") || nombre.startsWith("data/")) {
            Path img = Path.of("src", "futbol", nombre);
            if (Files.isRegularFile(img)) return Files.readAllBytes(img);
            try (InputStream in = Servidor.class.getResourceAsStream("/futbol/" + nombre)) {
                return in == null ? null : in.readAllBytes();
            }
        }
        Path enSrc = Path.of("src", "futbol", "web", "static", nombre);
        if (Files.isRegularFile(enSrc)) return Files.readAllBytes(enSrc);
        try (InputStream in = Servidor.class.getResourceAsStream("static/" + nombre)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private static void responder(HttpExchange ex, int codigo, String tipo, String cuerpo) throws IOException {
        byte[] b = cuerpo.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", tipo.contains("charset") ? tipo : tipo + "; charset=utf-8");
        ex.sendResponseHeaders(codigo, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        for (String par : raw.split("&")) {
            String[] kv = par.split("=", 2);
            if (kv.length == 2) m.put(kv[0], java.net.URLDecoder.decode(kv[1], StandardCharsets.UTF_8));
        }
        return m;
    }
}
