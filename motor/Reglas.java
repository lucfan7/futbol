package futbol.motor;

import java.util.Set;

/**
 * Todos los numeros tuneables del juego en un solo lugar.
 * Cambia un valor aca y lo ves tanto en el simulador como en el juego.
 */
public class Reglas {
    public int filas = 5;
    public int columnas = 4;

    /** Condicion de fin: cantidad de turnos totales (cada accion = 1 turno). */
    public int turnosPartido = 40;

    /** Version base: todas las stats iguales. */
    public int stat = 70;

    /** {vision minima, cantidad de opciones}. Se usa la stat fija, no una tirada. */
    public int[][] opcionesPorVision = {{0, 2}, {60, 3}, {75, 4}, {90, 5}};

    /**
     * Defensores totales (el controlado + companeros) segun la distancia de la pelota
     * al arco que defienden. Indice 0 = fila del area.
     */
    public int[] defensoresPorDistancia = {3, 2, 2, 2, 1};

    /** Umbral del pase segun cuantos defensores lo cubren: 0, 1, 2, 3+. */
    public int[] umbralPase = {8, 11, 13, 15};

    /** +X a Defensa por cada defensor extra en un duelo. */
    public int bonusDefensorExtra = 1;

    /** Cuanto pesa el defensor controlado cuando adivina, en "defensores equivalentes". */
    public int pesoControlado = 2;

    /** Presionar resta esto al pase o al tiro. */
    public int malusPresion = 1;
    /** Al tiro, la presion y cada defensor encima restan malusPresion cada uno, hasta este tope. */
    public int maxMalusPresionTiro = 3;

    /** Retencion del arquero (Retencion + d10): desde umbralRetencion se queda con la pelota; hasta retencionCorner la manda al corner; en el medio, rebote. */
    public int umbralRetencion = 12;
    public int retencionCorner = 8;
    public int malusPelotaLibre = 2;
    /** Pelota libre: +1 por cada jugador en la casilla o pegado a ella, hasta este maximo por equipo. */
    public int maxBonusCercaLibre = 3;

    /** Distancia maxima (en zonas) de un pase. A 3 o mas es un pase largo por arriba. */
    public int maxDistPase = 3;

    /** Pase a 2 casillas con un defensor en la casilla del medio: se resta esto. */
    public int malusPaseInterpuesto = 2;

    /** Hay offside si el receptor esta en esta fila (relativa al arco rival) o mas adelante: campo rival. */
    public int filaMaxOffside = 1;
    /**
     * Al armar los pases, una casilla que quedaria en offside (mas adelante que el ultimo defensor) se descarta
     * con esta probabilidad y se busca otra: el offside sigue pasando, pero menos seguido.
     */
    public double probEvitarOffside = 0.5;

    // ------------------------------------------------------------------
    // Plantilla: donde se para cada jugador
    // ------------------------------------------------------------------
    /**
     * Puesto de cada camiseta de campo (2..7) si el plantel no dice otro: {fila, columna}, relativo al equipo
     * atacando (fila 0 = la del arco rival, fila 4 = la de su arco).
     */
    public int[][] formacion = {{3, 1}, {3, 2}, {2, 0}, {2, 3}, {1, 1}, {1, 2}};
    /**
     * Cuanto aparece un jugador lejos de su puesto: su peso es pesoPuestoFila^(filas de distancia)
     * * pesoPuestoColumna^(columnas de distancia). En su casilla pesa 1, al lado un poco menos, y menos por cada fila.
     */
    public double pesoPuestoFila = 0.35;
    public double pesoPuestoColumna = 0.6;

    /** Columnas que forman el area (en la fila del arco). */
    public Set<Integer> areaCols = Set.of(1, 2);

    /**
     * Se puede tirar desde esta fila (relativa al arco rival) para adelante: el area (B1, C1) y la fila de adelante
     * (A2..D2). Las esquinas del fondo (A1, D1) no.
     */
    public int filaMaxTiro = 1;
    /** Penalizacion al tiro por cada fila de distancia al area: B2/C2 = -2... */
    public int malusTiroPorFila = 2;
    /** ...y por no tirar por el centro: A2/D2 = -4 (pesimas). */
    public int malusTiroCostado = 2;

    /**
     * Arco dividido en 6 zonas: 3 columnas x 2 filas (arriba/abajo). Zona = fila * 3 + columna.
     * Un defensor en la casilla del que patea tapa el lado cruzado; uno en la casilla de adelante, el recto.
     * Patear a una columna tapada resta esto.
     */
    public int malusColumnaTapada = 1;
    /** Habilidad Central: lo que resta el lado del arco que tapa un defensor con Central (en vez de malusColumnaTapada). */
    public int malusColumnaCentral = 2;
    /** Capitan con Voz de mando: +esto a toda tirada de un jugador de plata o bronce de su equipo. */
    public int bonusVozDeMando = 1;
    /** ...y esto si su equipo va perdiendo. */
    public int bonusVozDeMandoPerdiendo = 2;
    /** Capitan con Garra: +esto a toda tirada de un jugador de bronce de su equipo, y bonusGarraPerdiendo si va perdiendo. */
    public int bonusGarra = 1, bonusGarraPerdiendo = 2;
    /**
     * Capitan con Titanes: en los duelos de Defensa, +bonusTitanes a los de su equipo que sean de estos clubes
     * y +bonusTitanes mas a los de estos paises (se suman). Club y pais como en data/jugadores.txt (el id o el nombre).
     */
    public Set<String> titanesClubes = Set.of("004", "liverpool");
    public Set<String> titanesPaises = Set.of("004", "holanda");
    public int bonusTitanes = 1;
    /**
     * Capitan con Batuta: nadie de su equipo tiene menos de minOpcionesBatuta opciones de pase (si su Vision da mas,
     * quedan las de la Vision), y los de estos paises tienen +bonusBatutaTiro al Tiro. Pais como en data/jugadores.txt.
     */
    public int minOpcionesBatuta = 4, bonusBatutaTiro = 1;
    public Set<String> batutaPaises = Set.of("006", "croacia");
    /**
     * Capitan con Hambre: cuando su equipo recupera la pelota, su proxima tirada (la de quien sea) tiene +bonusHambre,
     * o +bonusHambrePais si la hace uno de estos paises.
     */
    public int bonusHambre = 2, bonusHambrePais = 3;
    public Set<String> hambrePaises = Set.of("008", "ecuador");
    /** Capitan con Dominio aereo: +esto al Salto de todo su equipo en los duelos aereos (y contra el arquero que sale). */
    public int bonusDominioAereo = 1;
    /** Capitan con Muralla: si esta en el area, su arquero tiene +esto en las tiradas para atajar (Atajada y Reflejos). */
    public int bonusMuralla = 1;
    /** El arquero adivina la columna: +esto (solo tira Atajada, sin Reflejos). Adivina la zona exacta: ataja seguro, sin tirada. */
    public int bonusArqueroColumna = 0;
    /**
     * Se tiro a otra columna: ademas de ganar con Atajada tiene que pasar Reflejos + d10 contra esto.
     * [0] = columna vecina, [1] = el otro palo.
     */
    public int[] umbralReflejos = {12, 15};

    /** (Ya no se usan para el tiro: quedan para ubicar defensores con el mapa de peligro.) */
    public int malusTiroBloqueo = 1;
    public int maxBloqueoTiro = 2;

    /** El defensor extra de la linea del offside se para tantas filas mas cerca de su arco que la pelota. */
    public int distanciaUltimoDefensor = 2;

    /**
     * Cerca del arco cada defensor generado se ubica con el mapa de peligro, con margen de error:
     * acierta (va a la casilla mas peligrosa), se equivoca un poco (2da o 3ra), o se equivoca feo (cualquiera cerca).
     */
    public double probAciertoDefensa = 0.70;
    public double probErrorChicoDefensa = 0.20; // el resto (10%) es error feo

    /** Cerca del arco, cuantos defensores usan el mapa de peligro: ninguno / uno / (el resto) dos. Los demas, al azar. */
    public double probNingunoConMapa = 0.25;
    public double probUnoConMapa = 0.50;

    /** Maximo de defensores parados en una misma casilla (sin contar al que esta encima del de la pelota). */
    public int maxDefensoresPorCasilla = 2;

    /** En el area siempre sale uno a cerrar al de la pelota; en la fila de adelante (zona de tiro), con esta probabilidad. */
    public double probCerrarEnZonaTiro = 0.5;

    // ------------------------------------------------------------------
    // Plantel y energia
    // ------------------------------------------------------------------
    /** Jugadores de campo por equipo (numeros 2..jugadoresCampo+1). El 1 es el arquero. Pueden no estar todos en juego. */
    public int jugadoresCampo = 6;
    /** Energia maxima (y con la que arranca cada jugador). */
    public int energiaMax = 4;
    /**
     * Recuperan esto por cada turno en el que estan en juego (el de la pelota, los que pueden recibir, los que defienden,
     * y los del corner o el duelo aereo); los que quedaron afuera de la jugada no recuperan...
     */
    public int energiaPorTurno = 1;
    /** ...salvo (si esto es false) el defensor controlado que se movio ese turno: el que corre no recupera. */
    public boolean recuperaElQueCorre = false;
    /** Descansar (proteger la casilla donde esta) suma esto, ademas de lo del turno. */
    public int energiaDescanso = 1;
    /** El defensor controlado arranca a 1 o hasta esta distancia de la pelota. */
    public int distMaxLibre = 2;

    /** Habilidad Ancla: el controlado con Ancla se mueve como mucho esto... */
    public int alcanceAncla = 1;
    /** ...y si se queda quieto suma esto a la Defensa en el duelo de su casilla (+10 de stat = +1). */
    public int bonusAnclaQuieto = 1;
    /** Habilidad Metavision: opciones de pase extra que tiene el de la pelota (el rival no las ve). */
    public int opcionesMetavision = 1;
    /** Habilidad Recuperador: en una pelota libre la agarra el que esta en la jugada a esta distancia o menos (si esta afuera, aparece). */
    public int rangoRecuperador = 2;
    /** Habilidad Torre: +esto al Salto en todo duelo aereo (atacando, defendiendo y contra el arquero que sale). */
    public int bonusTorre = 2;
    /** Habilidad Lateral: avanzando por la banda hacia adelante, casillas extra que sigue de largo. */
    public int casillasExtraLateral = 1;
    /** Duelista: +esto en los duelos 1 contra 1 (regate/defensa sin ayuda, aereo sin segundo defensor, tiro sin marca contra el arquero). */
    public int bonusDuelista = 2;
    /** Vuelo (arqueros): +esto a la Atajada si el tiro o el cabezazo va a una esquina (columna de un palo, arriba o abajo). */
    public int bonusVuelo = 1;
    /**
     * Habilidades de carga (Sigilo, Estrella, Ballesta): juntan una carga cada recarga* turnos en juego
     * (arrancan llenas) y se activan con la barra llena, que se vacia entera.
     *
     * Sigilo: con sus cargasSigilo cargas, cuando aparece como receptor de un pase entra con humo (el rival no ve ese pase).
     */
    public int cargasSigilo = 2, recargaSigilo = 1;
    /**
     * Estrella: con sus cargasEstrella cargas, cuando tiene la pelota le da humo a companerosEstrella receptores
     * este turno y los que siguen hasta completar turnosEstrella (se corta si el equipo pierde la pelota).
     */
    public int cargasEstrella = 4, recargaEstrella = 1, turnosEstrella = 2, companerosEstrella = 2;
    /**
     * Ballesta: con las cargasBallesta cargas llenas su proximo tiro tiene +bonusBallesta y la descarga entera.
     * Junta una carga por cada turno en juego (arranca cargada).
     */
    public int cargasBallesta = 3, bonusBallesta = 2;
    /**
     * Desmarcarse: +esto a la tirada del pase que va a el (cortarlo es mas dificil, pero se puede).
     * Si lo recibe afuera del area queda solo; en el area su marcador lo alcanza y le queda encima.
     */
    public int bonusDesmarque = 2;
    /** Sin energia igual se puede mover 1 casilla, pero cansado: pesa menos al adivinar... */
    public int pesoControladoCansado = 1;
    /** ...y resta esto a su Defensa en un duelo. */
    public int malusDefensaCansado = 2;
    /** Moverse le cuesta al defensor controlado 1 por casilla mas esto (quedarse en su casilla no gasta). */
    public int costoExtraMover = 1;
    /** Energia del que tiene la pelota: tirar desde el area o de afuera, y centrar (por casilla de distancia). */
    public int costoTiroArea = 1;
    public int costoTiroAfuera = 1;
    public int costoCentroPorCasilla = 1;
    /** Tirar o centrar sin la energia que hace falta se puede, pero con esto de menos a la tirada. */
    public int malusAtkSinEnergia = 2;

    // ------------------------------------------------------------------
    // Centros, juego aereo y pelota parada
    // ------------------------------------------------------------------
    /** Centro: Pase + d10 contra esto; a 3 casillas o mas, un poquito mas dificil. */
    public int umbralCentro = 8;
    public int malusCentroLejos = 1;
    /** El que ya estaba en la casilla donde cae recibe con ventaja; ganar el duelo por poco es desventaja. */
    public int ventajaAereo = 2;
    public int desventajaAereo = 2;
    /** Ganar por esta diferencia o menos = hace su accion con desventaja. */
    public int margenDesventaja = 2;
    /** Control aereo: duelo con -2, pero si gana se queda con la pelota y tiene +2 para moverse el turno siguiente. */
    public int malusControlAereo = 2;
    public int bonusTrasControl = 2;
    /** Centro al area: el arquero sale a cortarlo si Posicionamiento + d10 llega a esto (al area chica en un corner, mas facil). */
    public int umbralPosicionamiento = 15;
    public int umbralPosicionamientoAreaChica = 13;
    /**
     * Centro al area (no el corner): el que centra elige un punto de la grilla fina del area. Lo que necesita el arquero
     * (Posicionamiento + d10) para salir segun la fila del punto: [0] area chica, [1] punto penal, [2] borde del area.
     * Mas de 20 = no sale nunca.
     */
    public int[] umbralSalidaCentro = {13, 16, 99};
    /** Centro desde esta distancia (en casillas) o mas: pelotazo, el arquero sale seguro a cortarlo (a cualquier fila). */
    public int distPelotazo = 3;
    /** Empate en una casilla de la banda (lateral) o de la linea de fondo rival (corner): chance de que la pelota se vaya afuera. */
    public double probAfuera = 0.5;
    /** Despeje (Cabezazo + d10): hasta esto, pelota libre cerca... */
    public int despejeCorto = 9;
    /** ...desde esto, despeje largo. En el medio: corner (desde el area) o lateral. */
    public int despejeLargo = 14;
    /** Corner: el area (B1+C1) como una grilla fina de 6 x 3 (fila 0 = area chica). */
    public int cornerCols = 6, cornerFilas = 3;
    /** Umbral del centro del corner segun cuantos defensores estan pegados al receptor: 0, 1, 2+. */
    public int[] umbralCorner = {8, 11, 13};

    /**
     * Sinergia de equipo (data/equipo.txt): {desde cuantos jugadores del mismo club en el plantel, cuanto suma a la stat}.
     * La tirada usa stat / 10: +5 = +0,5 (solo se nota si la stat termina en 5 o mas), +10 = +1, +20 = +2.
     */
    public int[][] sinergia = {{3, 5}, {5, 10}, {7, 20}};

    public int primerNumero() {
        return 2;
    }

    public int ultimoNumero() {
        return primerNumero() + jugadoresCampo - 1;
    }

    /** Zona de tiro: las casillas del centro del area y la fila de adelante (B1, C1, B2, C2 para el que ataca arriba). */
    public boolean enZonaTiro(Pos p) {
        return p.fila() <= 1 && areaCols.contains(p.col());
    }

    /** Desde aca se puede tirar: de media cancha para adelante, salvo las esquinas del fondo. */
    public boolean puedeTirar(Pos p) {
        if (p.fila() > filaMaxTiro) return false;
        return p.fila() > 0 || areaCols.contains(p.col());
    }

    /** Lo que se resta al tiro por la distancia y el angulo. 0 desde el area. */
    public int malusTiro(Pos p) {
        return p.fila() * malusTiroPorFila + (areaCols.contains(p.col()) ? 0 : malusTiroCostado);
    }

    public int nOpciones(int vision) {
        int n = 2;
        for (int[] par : opcionesPorVision) {
            if (vision >= par[0]) n = par[1];
        }
        return n;
    }

    /** pos en coordenadas relativas al atacante (fila 0 = fila del arco rival). */
    public boolean enArea(Pos p) {
        return p.fila() == 0 && areaCols.contains(p.col());
    }

    public Pos espejo(Pos p) {
        return new Pos(filas - 1 - p.fila(), columnas - 1 - p.col());
    }
}
