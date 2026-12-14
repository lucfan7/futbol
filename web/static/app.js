"use strict";

const $ = (s) => document.querySelector(s);
const SVGNS = "http://www.w3.org/2000/svg";
const ICONO = '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="6.5" r="4.5"/><path d="M3.5 23c0-5.2 3.8-8.5 8.5-8.5s8.5 3.3 8.5 8.5z"/></svg>';
const FILAS = 5, COLS = 4, CELDA = 100;

let estado = null;
let ocupado = false;
let historial = [];
/** Defensa: null = eligiendo accion, "marcar" = eligiendo jugador, "proteger" = eligiendo casilla. */
let modoDef = null;
/** Ataque: null = eligiendo jugada, "avanzar" = eligiendo direccion, "disparar", "centrar" = eligiendo casilla. */
let modoAtk = null;
/** Duelo aereo: null = eligiendo accion, "pase" = eligiendo a quien, {accion} = falta poner los guantes. */
let modoAereo = null;
/** Corner: punto elegido en la grilla fina (receptor si atacas, a donde moverte si defendes). */
let cornerElegido = null;

// ---------------------------------------------------------------- API
async function api(ruta) {
  let r;
  try {
    r = await fetch(ruta, { method: ruta === "/api/estado" ? "GET" : "POST" });
  } catch {
    throw new Error("No hay conexión con el servidor. ¿Sigue corriendo Servidor.java en IntelliJ?");
  }
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(j.error || `Error del servidor (${r.status})`);
  return j;
}

async function accion(ruta) {
  if (ocupado) return;
  ocupado = true;
  bloquear(true);
  try {
    const previo = estado;
    const nuevo = await api(ruta);
    modoDef = null;
    modoAtk = null;
    modoAereo = null;
    cornerElegido = null;
    const jugo = ["/api/atacar", "/api/defender", "/api/atajar", "/api/centrar", "/api/aereo", "/api/corner"].some((r) => ruta.startsWith(r));
    // (si el rival pateo y falta elegir donde se tira el arquero, el turno todavia no se resolvio: no hay animacion)
    if (jugo && previo && !previo.terminado && nuevo.jugada && nuevo.turno !== previo.turno) {
      // primero se ve la jugada en la cancha, despues el resultado
      renderCancha();
      cerrarArcoEnMesa();
      try {
        await animar(nuevo.jugada);
      } catch (err) {
        console.error("Error en la animación", err);
      }
    }
    estado = nuevo;
    const nuevoPartido = ruta.startsWith("/api/nuevo");
    if (nuevoPartido) { historial = []; equipacionRival = null; }
    render(ruta !== "/api/estado" && !nuevoPartido);
  } catch (e) {
    toast(e.message, "cambio");
    // si la pagina quedo desfasada del servidor, la volvemos a sincronizar para que no se trabe
    try {
      estado = await api("/api/estado");
      modoDef = null;
      modoAtk = null;
      render(false);
    } catch {
      /* sin servidor: queda el aviso */
    }
  } finally {
    ocupado = false;
    bloquear(false);
  }
}

const atacar = (i) => accion(`/api/atacar?opcion=${i}`);
/** Donde toco el usuario en el arco (para dibujar la diana / los guantes en la animacion). */
let ultimoTiro = null, ultimaAtajada = null;
const patear = (i, t) => { ultimoTiro = t; accion(`/api/atacar?opcion=${i}&zona=${t.zona}`); };
const atajar = (t) => { ultimaAtajada = t; accion(`/api/atajar?zona=${t.zona}`); };
const presionar = () => accion("/api/defender?accion=presionar");
const marcar = (z) => accion(`/api/defender?accion=marcar&f=${z.f}&c=${z.c}`);
const proteger = (z) => accion(`/api/defender?accion=proteger&f=${z.f}&c=${z.c}`);
const descansar = () => accion("/api/defender?accion=descansar");
const centrar = (z, p) => accion(`/api/centrar?f=${z.f}&c=${z.c}` + (p ? `&pf=${p.f}&pc=${p.c}` : ""));
const jugarAereo = (q) => accion(`/api/aereo?${q}`);

function bloquear(b) {
  document.querySelectorAll("#acciones button").forEach((x) => (x.disabled = b));
}

// ---------------------------------------------------------------- utilidades
const pct = (p) => Math.round(p * 100);
const claseProb = (p) => (p >= 0.65 ? "p-alta" : p >= 0.4 ? "p-media" : "p-baja");
const nombreZona = (z) => String.fromCharCode(65 + z.c) + (z.f + 1);
const mismaZona = (a, b) => a && b && a.f === b.f && a.c === b.c;
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
const capitalizar = (s) => s.charAt(0).toUpperCase() + s.slice(1);

/** Distancia en casillas (la diagonal cuenta 1), igual que en el motor. */
const distancia = (a, b) => Math.max(Math.abs(a.f - b.f), Math.abs(a.c - b.c));

/** Energia que gasta el controlado al moverse `casillas`: 1 por casilla mas el extra por moverse (quieto no gasta). */
const costoMover = (casillas) => (casillas === 0 ? 0 : casillas + ((estado && estado.costoExtraMover) || 0));

/** Lo que gasta el de la pelota con un tiro o un centro, y el malus si no le alcanza. */
function textoGastoAtk(o) {
  const e = estado;
  if (!o.costoAtk) return "";
  return o.sinEnergia
    ? `gasta ${o.costoAtk}⚡ y el #${e.portador} tiene ${e.portadorEnergia}: lo hacés igual con −${e.malusAtkSinEnergia}`
    : `gasta ${o.costoAtk}⚡ (al #${e.portador} le quedan ${e.portadorEnergia - o.costoAtk})`;
}

const RAYO = '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M14 1 4 14h7l-2 9 11-14h-7z"/></svg>';

/** Energia: un rayito amarillo por punto; los que faltan quedan medio transparentes. */
function htmlPips(e, clase = "") {
  const max = (estado && estado.energiaMax) || 4;
  let s = "";
  for (let i = 0; i < max; i++) s += `<i class="${i < e ? "lleno" : ""}">${RAYO}</i>`;
  return `<span class="pips ${clase} ${e === 0 ? "seco" : ""}" title="Energía ${e}/${max}">${s}</span>`;
}

/**
 * Quien lleva cada camiseta: lo manda el servidor en estado.planteles (sale de src/futbol/data/planteles.txt).
 * Cada jugador NNN tiene su cara en src/futbol/visual/playerlogo/NNN.png (la que se ve en la cancha)
 * y su carta en src/futbol/visual/playercard/NNN.png (la que se ve en la mesa). La camiseta 1 es el arquero.
 * `equipo` es "azul"/"rojo" (da igual mayusculas).
 */
function jugadorDe(num, equipo) {
  if (!num || !equipo || !estado || !estado.planteles) return null;
  const pl = estado.planteles.find((p) => p.equipo.toLowerCase() === String(equipo).toLowerCase());
  if (!pl) return null;
  if (num === 1) return pl.arquero || null;
  const j = pl.jugadores.find((x) => x.num === num);
  return (j && j.id) || null;
}
/**
 * Donde esta la cabeza en cada cara (en px de la imagen): tamano, arriba del pelo, menton y centro.
 * Con esto cada cara se encuadra igual aunque las imagenes vengan distintas.
 * Una cara que no este aca se mide sola al cargar (ver medirCaras): anda bien si el fondo es transparente;
 * si queda mal encuadrada, agregala aca a mano.
 */
const ENCUADRE = {
  "001": { w: 420, h: 594, arriba: 80, menton: 420, cx: 210 },
  "002": { w: 420, h: 594, arriba: 72, menton: 370, cx: 221 },
  "003": { w: 448, h: 557, arriba: 13, menton: 345, cx: 253 },
  "004": { w: 508, h: 491, arriba: 10, menton: 344, cx: 254 },
  "005": { w: 1024, h: 1024, arriba: 0, menton: 880, cx: 490 },
  "006": { w: 500, h: 500, arriba: 10, menton: 390, cx: 250 },
  "007": { w: 440, h: 342, arriba: 12, menton: 262, cx: 211 },
  "008": { w: 492, h: 507, arriba: 50, menton: 456, cx: 270 },
  "009": { w: 1254, h: 1254, arriba: 0, menton: 940, cx: 530 },
  "010": { w: 848, h: 1264, arriba: 35, menton: 885, cx: 420 },
  "011": { w: 1254, h: 1254, arriba: 65, menton: 1200, cx: 627 },
  "012": { w: 1254, h: 1254, arriba: 13, menton: 975, cx: 613 },
  "013": { w: 896, h: 1200, arriba: 36, menton: 711, cx: 448 },
  "014": { w: 119, h: 194, arriba: 3, menton: 104, cx: 59 },
  "015": { w: 896, h: 1200, arriba: 65, menton: 844, cx: 435 },
  "016": { w: 896, h: 1200, arriba: 0, menton: 840, cx: 448 },
  "017": { w: 244, h: 164, arriba: 25, menton: 137, cx: 122 },
  "018": { w: 864, h: 1216, arriba: 30, menton: 878, cx: 414 },
  "019": { w: 1024, h: 1024, arriba: 8, menton: 676, cx: 512 },
  "020": { w: 896, h: 1200, arriba: 58, menton: 900, cx: 493 },
  "021": { w: 864, h: 1152, arriba: 140, menton: 680, cx: 470 },
  "022": { w: 864, h: 1152, arriba: 20, menton: 700, cx: 380 },
  "023": { w: 1024, h: 1024, arriba: 50, menton: 890, cx: 490 },
  "024": { w: 864, h: 1152, arriba: 90, menton: 820, cx: 455 },
  "025": { w: 1024, h: 1024, arriba: 60, menton: 790, cx: 515 },
  "026": { w: 1024, h: 1024, arriba: 30, menton: 690, cx: 480 },
  "027": { w: 1024, h: 1024, arriba: 80, menton: 730, cx: 480 },
  "028": { w: 1024, h: 1024, arriba: 60, menton: 770, cx: 510 },
  "029": { w: 1024, h: 1024, arriba: 80, menton: 720, cx: 500 },
  "030": { w: 1024, h: 1024, arriba: 50, menton: 780, cx: 490 },
};

/**
 * Cada cara achicada de antemano (id -> data URL). Las imagenes vienen de 1000 px o mas y en la ficha la cabeza
 * mide unos 60: si el navegador la achica de golpe queda serruchada (pixelada). Aca se achica a la mitad
 * varias veces con suavizado, hasta que la cabeza mida PX_CABEZA px de pantalla (con margen para fichas grandes).
 */
const CARA_MINI = {};
const PX_CABEZA = 140;

function achicarCara(img, enc) {
  const objetivo = PX_CABEZA * Math.max(1, window.devicePixelRatio || 1);
  const k = objetivo / (enc.menton - enc.arriba);
  if (k >= 0.7) return null; // ya es chica: se usa tal cual
  let cv = document.createElement("canvas");
  cv.width = img.naturalWidth; cv.height = img.naturalHeight;
  cv.getContext("2d").drawImage(img, 0, 0);
  const anchoFinal = Math.round(img.naturalWidth * k), altoFinal = Math.round(img.naturalHeight * k);
  while (cv.width / 2 > anchoFinal) { // de a mitades: cada paso promedia bien los pixeles
    const n = document.createElement("canvas");
    n.width = Math.round(cv.width / 2); n.height = Math.round(cv.height / 2);
    const x = n.getContext("2d");
    x.imageSmoothingEnabled = true; x.imageSmoothingQuality = "high";
    x.drawImage(cv, 0, 0, n.width, n.height);
    cv = n;
  }
  const fin = document.createElement("canvas");
  fin.width = anchoFinal; fin.height = altoFinal;
  const x = fin.getContext("2d");
  x.imageSmoothingEnabled = true; x.imageSmoothingQuality = "high";
  x.drawImage(cv, 0, 0, anchoFinal, altoFinal);
  return fin.toDataURL("image/png");
}

/**
 * Prepara la cara `id`: si no tiene encuadre en ENCUADRE lo mide solo (arriba = primera fila no transparente;
 * cx = centro de lo que hay en el cuarto de arriba, pelo y cabeza; el menton, a 1.25 anchos de cabeza de arriba)
 * y la deja achicada en CARA_MINI.
 */
function medirCara(id) {
  return new Promise((ok) => {
    const img = new Image();
    img.onload = () => {
      if (ENCUADRE[id]) {
        try { CARA_MINI[id] = achicarCara(img, ENCUADRE[id]); } catch (err) { /* queda la original */ }
        ok(!!CARA_MINI[id]);
        return;
      }
      const w = img.naturalWidth, h = img.naturalHeight;
      let enc = { w, h, arriba: Math.round(h * 0.05), menton: Math.round(h * 0.75), cx: Math.round(w / 2) };
      try {
        const cv = document.createElement("canvas");
        cv.width = w; cv.height = h;
        const ctx = cv.getContext("2d");
        ctx.drawImage(img, 0, 0);
        const a = ctx.getImageData(0, 0, w, h).data;
        const fila = (y) => { // primer y ultimo x opaco de la fila
          let i0 = -1, i1 = -1;
          for (let x = 0; x < w; x += 2) if (a[(y * w + x) * 4 + 3] > 128) { if (i0 < 0) i0 = x; i1 = x; }
          return i0 < 0 || i1 - i0 < 4 ? null : [i0, i1];
        };
        let arriba = 0;
        while (arriba < h && !fila(arriba)) arriba++;
        if (arriba > 0 || !fila(0) || fila(0)[1] - fila(0)[0] < w * 0.9) { // si la fila 0 esta llena, no hay transparencia
          let izq = w, der = 0;
          for (let y = arriba; y < Math.min(h, arriba + h * 0.25); y++) {
            const f = fila(y);
            if (f) { izq = Math.min(izq, f[0]); der = Math.max(der, f[1]); }
          }
          if (der > izq) enc = { w, h, arriba, menton: Math.min(h, Math.round(arriba + 1.25 * (der - izq))), cx: Math.round((izq + der) / 2) };
        }
      } catch (err) { /* sin canvas: queda el encuadre por defecto */ }
      ENCUADRE[id] = enc;
      try { CARA_MINI[id] = achicarCara(img, enc); } catch (err) { /* queda la original */ }
      ok(true);
    };
    img.onerror = () => ok(false);
    img.src = `/visual/playerlogo/${id}.png`;
  });
}
/** Prepara las caras de los ids que falten (encuadre y version achicada); devuelve true si cambio alguna. */
async function medirCaras(ids) {
  const faltan = ids.filter((id) => !ENCUADRE[id] || !(id in CARA_MINI));
  const r = await Promise.all(faltan.map(medirCara));
  return r.some(Boolean);
}
const caraDe = (num, equipo) => {
  const id = jugadorDe(num, equipo);
  return id && ENCUADRE[id] ? id : null;
};
/**
 * Estilo de fondo para mostrar la cara `id` en una caja de ancho 1 y alto `altoCaja`:
 * la cabeza mide `alto` y arranca a `arriba` del borde de arriba de la caja (todo en anchos de caja).
 */
function estiloCara(id, altoCaja, arriba, alto) {
  const e = ENCUADRE[id];
  const k = alto / (e.menton - e.arriba);
  const anchoImg = e.w * k, altoImg = e.h * k;
  const dx = 0.5 - e.cx * k, dy = arriba - e.arriba * k;
  const px = (dx / (1 - anchoImg)) * 100, py = (dy / (altoCaja - altoImg)) * 100;
  return `background-image:url('${CARA_MINI[id] || `/visual/playerlogo/${id}.png`}');background-size:${(anchoImg * 100).toFixed(1)}% auto;`
    + `background-position:${px.toFixed(1)}% ${py.toFixed(1)}%`;
}

/** El jugador (de estado.planteles) que lleva la camiseta num en el equipo color ("azul"/"rojo"), o null. */
function jugadorEnPlantel(num, color) {
  if (!num || !estado || !estado.planteles) return null;
  const pl = estado.planteles.find((p) => p.equipo.toLowerCase() === String(color).toLowerCase());
  return (pl && pl.jugadores.find((j) => j.num === num)) || null;
}

function ficha(color, o = {}) {
  const d = document.createElement("div");
  const cara = caraDe(o.camiseta, color);
  // Estrella en juego: la ficha brilla con un contorno dorado y lleva una estrellita
  const jj = jugadorEnPlantel(o.camiseta, color);
  const estrella = !!(jj && jj.pasiva === "estrella" && jj.activa);
  d.className = `ficha ${color}` + (o.chica ? " chica" : "") + (o.persist ? " persist" : "") + (o.controlado ? " controlado" : "") + (cara ? " con-cara" : "")
    + (o.humo ? " humo" : "") + (estrella ? " estrella-activa" : "");
  d.innerHTML = cara
    // la caja de la cara es 40% mas alta que el circulo: la cabeza sobresale por arriba
    ? `<span class="cara" style="${estiloCara(cara, 1.4, 0.04, 0.95)}"></span><span class="camiseta">${o.camiseta}</span>`
    : o.camiseta ? `<span class="camiseta">${o.camiseta}</span>` : ICONO;
  if (o.pelota) d.insertAdjacentHTML("beforeend", '<span class="pelota">⚽</span>');
  if (o.badge) d.insertAdjacentHTML("beforeend", `<span class="badge">${o.badge}</span>`);
  if (o.num) d.insertAdjacentHTML("beforeend", `<span class="num">${o.num}</span>`);
  if (o.energia != null) d.insertAdjacentHTML("beforeend", htmlPips(o.energia, "en-ficha"));
  if (estrella) d.insertAdjacentHTML("beforeend", '<span class="estrellita" aria-hidden="true">★</span>');
  if (o.title || estrella) d.title = (o.title || "") + (estrella ? " · ⭐ Estrella activa" : "");
  return d;
}

/** Quien entro con humo (Sigilo o Estrella) y si el rival lo ve; "" si no tiene humo. */
function textoHumo(o) {
  if (!o.humo) return "";
  const por = o.humo === "sigilo" ? "Sigilo" : "Estrella";
  return estado && estado.rol === "defensa"
    ? ` · 💨 con humo (${por}): lo ves porque tu controlado tiene Metavisión`
    : ` · 💨 con humo (${por}): el rival no ve este pase`;
}

/** Desmarcarse: +2 al pase, y que pasa si recibe (solo afuera del area; en el area, con el marcador encima). */
function textoDesmarque(o) {
  return "🏃 Desmarque: +2 al pase"
    + (!o.seEscapaDe ? "" : o.desmarqueArea ? " · en el área su marcador lo alcanza: queda encima" : " · si recibe, queda solo");
}

/** Colores de cada calidad (los mismos con los que el servidor pinta los simbolos): claro, medio, oscuro. */
const COLOR_CALIDAD = {
  bronze: ["#f6c08f", "#d98d4e", "#a95d2a"],
  plata: ["#ffffff", "#d9dee3", "#9aa5b0"],
  oro: ["#ffe27a", "#f2c230", "#d4a017"],
  diamond: ["#e8fdff", "#8ee8ff", "#3db8ec"],
  diamante: ["#e8fdff", "#8ee8ff", "#3db8ec"],
};

/**
 * Barra de carga de Sigilo / Estrella / Ballesta, abajo de la carta: un paralelogramo por carga (del color de la
 * calidad del jugador) y al final el logo de la habilidad. Con la barra llena (lista) el logo crece y brilla;
 * mientras la habilidad esta en juego (activa) explota todavia mas.
 */
function htmlCargas(j) {
  if (!j.cargasMax) return "";
  const h = HABILIDADES[j.pasiva] || {};
  const nombre = h.nombre || j.pasiva;
  const lista = j.cargas >= j.cargasMax, activa = !!j.activa;
  const [c1, c2, c3] = COLOR_CALIDAD[(j.calidad || "").toLowerCase()] || COLOR_CALIDAD.oro;
  let segs = "";
  for (let i = 0; i < j.cargasMax; i++) segs += `<i class="seg${i < j.cargas ? " llena" : ""}"></i>`;
  const src = h.id ? (j.id ? srcSimbolo(h.id, j.id) : `/visual/habilidades/${encodeURIComponent(h.id)}.svg`) : "";
  const cartel = activa ? " · ¡ACTIVA!" : lista ? " · lista: se activa" : ` · faltan ${j.cargasMax - j.cargas}`;
  return `<div class="pc-carga${lista ? " lista" : ""}${activa ? " activa" : ""}" style="--c1:${c1};--c2:${c2};--c3:${c3}"
      title="${esc(nombre)}: ${j.cargas}/${j.cargasMax} cargas${cartel}">
      <span class="segs">${segs}</span>
      <span class="carga-logo">${src ? `<img src="${src}" alt="" draggable="false" onerror="this.replaceWith('◆')">` : "◆"}</span>
    </div>`;
}

/** Energia en la carta: siempre energiaMax rayos en columna (los que faltan, grises y medio transparentes). */
function htmlEnergiaCarta(e) {
  const max = (estado && estado.energiaMax) || 4;
  let s = "";
  for (let i = max - 1; i >= 0; i--) s += `<i class="${i < e ? "lleno" : ""}">${RAYO}</i>`; // se llena de abajo para arriba
  return `<span class="pc-energia${e === 0 ? " seco" : ""}" title="Energía ${e}/${max}">${s}</span>`;
}

function detalleCobertura(o) {
  if (o.tipo === "tiro") {
    const partes = [o.enArea ? "Desde el área" : `De afuera del área (−${o.distancia}, sin presión)`];
    if (o.costoAtk) partes.push(textoGastoAtk(o));
    if (o.presion) partes.push(`marca encima (−${o.presion})`);
    if (o.tapadas.length) partes.push(o.tapadas.map((c) => `${malusCol(o, c) > 1 ? "le tapan" : "un defensor tapa"} el ${c === o.cruzada ? "cruzado" : "recto"} (−${malusCol(o, c)} si pateás ahí)`).join(", "));
    partes.push("el % supone que el arquero se tira a cualquier lado");
    return partes.join(" · ");
  }
  if (o.offside) return "🚩 Fuera de juego: si pasás, tiro libre para el rival";
  let txt;
  if (o.cubren === 0) txt = o.tipo === "avance" ? "Zona libre, sin duelo" : "Sin defensores cubriendo";
  else {
    const n = o.cubren === 1 ? "1 defensor" : `${o.cubren} defensores`;
    txt = o.tipo === "avance" ? `Duelo contra ${n}` : `${n} cubriendo`;
  }
  if (o.tipo === "pase") {
    if (o.distancia >= 3) txt += " · pase largo por arriba";
    if (o.enCamino) txt += ` · defensor en el camino (${o.enCamino}, −2)`;
  }
  // Metavision: pase al espacio de un compañero que ya esta en la cancha (el rival no lo ve)
  if (o.alEspacio) txt = `👁 Metavisión: el #${o.num} pica de ${nombreZona(o.desde)} a ${nombreZona(o.zona)}`
    + (o.metavision ? " · el rival no lo ve" : "") + ` · ${txt}`;
  else if (o.metavision && !o.humo) txt = `👁 Metavisión: el rival no lo ve · ${txt}`;
  if (o.humo && !o.alEspacio) txt = textoHumo(o).replace(/^ · /, "") + ` · ${txt}`;
  if (o.desmarque) txt = textoDesmarque(o) + ` · ${txt}`;
  return txt;
}

/** El % de una opcion, o la banderita si es offside. */
function htmlProb(o) {
  return o.offside ? `<span class="prob p-baja" title="Fuera de juego">🚩</span>`
    : `<span class="prob ${claseProb(o.prob)}">${pct(o.prob)}%</span>`;
}

const DIRS = [
  { df: -1, dc: 0, flecha: "↑", nombre: "Arriba" },
  { df: 0, dc: -1, flecha: "←", nombre: "Izquierda" },
  { df: 0, dc: 1, flecha: "→", nombre: "Derecha" },
  { df: 1, dc: 0, flecha: "↓", nombre: "Abajo" },
];

/** Avances posibles con su direccion en la pantalla. */
function avances() {
  const p = estado.pelota;
  return estado.opciones
    .filter((o) => o.tipo === "avance")
    .map((o) => ({ o, dir: DIRS.find((d) => d.df === o.zona.f - p.f && d.dc === o.zona.c - p.c) }));
}

/** Que jugadas del rival afectaria proteger la casilla z (pases/avances a esa casilla, o el tiro si es la de adelante). */
function efectoProteger(z) {
  return estado.opciones.filter((o) => o.tipo !== "centro" && (o.tipo === "tiro" ? mismaZona(o.frente, z) : mismaZona(o.zona, z)));
}

// ---------------------------------------------------------------- el arco visto de frente
const ARCO_W = 300, ARCO_H = 120;
const NOMBRE_COL = ["a la izquierda", "al medio", "a la derecha"];
/** Lo que resta patear a la columna c (en la pantalla): −1 por defensor que la tapa, −2 si es un Central. */
const malusCol = (info, c) => (info.malusTapadas && info.malusTapadas[c]) || 1;

/**
 * Dibujo del arco dividido en 6 zonas (3 columnas x 2 filas). Columna 0 = lado de la columna A de la cancha.
 * info: { cruzada, recta, tapadas } en columnas de la pantalla. Devuelve el elemento.
 */
function svgArco(info = {}) {
  const w = ARCO_W / 3, h = ARCO_H / 2;
  let s = `<svg class="arco-svg" viewBox="-12 -12 ${ARCO_W + 24} ${ARCO_H + 30}">
    <defs><pattern id="red" width="10" height="10" patternUnits="userSpaceOnUse">
      <path d="M0 0 L10 10 M10 0 L0 10" stroke="rgba(255,255,255,.25)" stroke-width="1"/></pattern></defs>
    <rect x="0" y="0" width="${ARCO_W}" height="${ARCO_H}" fill="#1c3a24"/>
    <rect x="0" y="0" width="${ARCO_W}" height="${ARCO_H}" fill="url(#red)"/>`;
  (info.tapadas || []).forEach((c) => {
    s += `<rect class="tapada" x="${c * w}" y="0" width="${w}" height="${ARCO_H}"/>
      <text class="txt-tapada" x="${c * w + w / 2}" y="${ARCO_H / 2 + 5}" text-anchor="middle">🛡 −${malusCol(info, c)}</text>`;
  });
  s += `<path d="M${w} 0V${ARCO_H}M${2 * w} 0V${ARCO_H}M0 ${h}H${ARCO_W}" stroke="rgba(255,255,255,.4)" stroke-dasharray="4 4" fill="none"/>
    <path d="M0 ${ARCO_H} V0 H${ARCO_W} V${ARCO_H}" stroke="#fff" stroke-width="6" fill="none" stroke-linejoin="round"/>
    <line x1="-12" y1="${ARCO_H}" x2="${ARCO_W + 12}" y2="${ARCO_H}" stroke="rgba(255,255,255,.6)" stroke-width="2"/>`;
  [0, 1, 2].forEach((c) => {
    const etq = c === info.cruzada ? "cruzado" : c === info.recta ? "recto" : "";
    if (etq) s += `<text class="txt-col" x="${c * w + w / 2}" y="${ARCO_H + 15}" text-anchor="middle">${etq}</text>`;
  });
  return s + `<g class="marcas"></g></svg>`;
}

/** Punto (0..1, 0..1) dentro del arco -> zona 0..5. */
const zonaDePunto = (x, y) => Math.min(1, Math.floor(y * 2)) * 3 + Math.min(2, Math.floor(x * 3));
/** Un punto al azar dentro de una zona (para los tiros y atajadas del bot). */
const puntoEnZona = (z) => ({ x: ((z % 3) + 0.2 + Math.random() * 0.6) / 3, y: (Math.floor(z / 3) + 0.25 + Math.random() * 0.5) / 2, zona: z });

const DIANA = (x, y) => `<g class="diana" transform="translate(${x} ${y})"><circle r="13" fill="none" stroke="#ef4444" stroke-width="3"/>
  <circle r="7" fill="none" stroke="#fff" stroke-width="2.5"/><circle r="2.5" fill="#ef4444"/>
  <path d="M-18 0H-14M14 0H18M0 -18V-14M0 14V18" stroke="#fff" stroke-width="2"/></g>`;
const GUANTES = (x, y) => `<text class="guantes" x="${x}" y="${y + 9}" text-anchor="middle">🧤</text>`;

/** Una carta chica para el costado del arco: la playercard del que patea, o la del arquero. */
function cartaDuelo(equipo, num, etq) {
  const color = equipo.toLowerCase();
  const id = num != null ? cartaDe(num, equipo) : null;
  const img = id ? htmlCartaImg(id, num)
    : num === 1 ? `<div class="pc-img sin-img sin-carta">🧤<small>Arquero #1<br>sin carta todavía</small></div>`
    : `<div class="pc-img sin-img">${num ?? "?"}</div>`;
  return `<div class="va-lado"><span class="va-etq">${etq}</span>
    <div class="pcard ${color} en-cancha">${img}<span class="pc-camiseta">${num ?? "?"}</span>
      <div class="pc-pie"><div class="pc-estado">${equipo}</div></div></div></div>`;
}

/**
 * El arco grande ocupa el lugar de la mesa; a la derecha, quien patea y quien ataja.
 * Devuelve el contenedor donde va el dibujo del arco.
 */
function abrirArcoEnMesa() {
  const e = estado;
  const atk = e.ataca, def = atk === "Azul" ? "Rojo" : "Azul";
  const num = e.fase === "aereo" && e.aereo ? e.aereo.atkNum : e.portador;
  $(".centro-col").classList.add("modo-arco");
  const v = $("#vista-arco");
  v.innerHTML = `<div class="va-arco"></div>
    <aside class="va-lados">${cartaDuelo(atk, num, "Patea")}<span class="va-vs">vs</span>${cartaDuelo(def, 1, "Ataja")}</aside>`;
  return v.querySelector(".va-arco");
}

function cerrarArcoEnMesa() {
  $(".centro-col").classList.remove("modo-arco");
  $("#vista-arco").innerHTML = "";
}

/**
 * Pone el arco (en grande, en el lugar de la mesa) para elegir un punto: modo "tiro" (diana) o "atajada" (guantes).
 * onListo({zona, x, y}) se llama al confirmar.
 */
function elegirEnArco(info, modo, onListo) {
  const cont = abrirArcoEnMesa();
  const caja = nodo("div", "arco-vista");
  caja.innerHTML = svgArco(info);
  const svg = caja.querySelector("svg");
  const marcas = svg.querySelector(".marcas");
  const btn = nodo("button", "btn-prim btn-arco", modo === "tiro" ? "⚽ Patear" : "🧤 Atajar");
  btn.disabled = true;
  const pie = nodo("p", "ayuda-arco", modo === "tiro"
    ? "Tocá exactamente dónde querés patear. Para el ángulo, tocá la punta."
    : "Tocá dónde se tira tu arquero: si adivina la zona exacta ataja seguro, si adivina la columna solo tira Atajada. Si se tira a otra columna, además necesita Reflejos para llegar (más difícil al otro palo).");
  let elegido = null;
  svg.addEventListener("click", (ev) => {
    const pt = svg.createSVGPoint();
    pt.x = ev.clientX; pt.y = ev.clientY;
    const p = pt.matrixTransform(svg.getScreenCTM().inverse());
    if (p.x < 0 || p.x > ARCO_W || p.y < 0 || p.y > ARCO_H) return; // afuera del arco
    elegido = { x: p.x / ARCO_W, y: p.y / ARCO_H };
    elegido.zona = zonaDePunto(elegido.x, elegido.y);
    marcas.innerHTML = modo === "tiro" ? DIANA(p.x, p.y) : GUANTES(p.x, p.y);
    const col = elegido.zona % 3;
    const lado = col === info.cruzada ? " (cruzado)" : col === info.recta ? " (recto)" : "";
    pie.textContent = `${modo === "tiro" ? "Pateás" : "Te tirás"} ${elegido.zona < 3 ? "arriba" : "abajo"} ${NOMBRE_COL[col]}${lado}`
      + ((info.tapadas || []).includes(col) && modo === "tiro" ? `: ojo, ese lado está tapado (−${malusCol(info, col)}).` : ".");
    btn.disabled = false;
  });
  btn.onclick = () => elegido && onListo(elegido);
  caja.append(pie, btn);
  cont.appendChild(caja);
}

// ---------------------------------------------------------------- render
function render(huboJugada) {
  const e = estado;
  $("#goles").textContent = `${e.goles[0]} - ${e.goles[1]}`;
  $("#turno").textContent = `Turno ${Math.min(e.turno + (e.terminado ? 0 : 1), e.turnosTotales)} / ${e.turnosTotales}`;
  $("#reloj-barra").style.width = `${(100 * e.turno) / e.turnosTotales}%`;

  const rol = $("#rol");
  if (e.terminado) {
    rol.className = "rol";
    rol.textContent = "Partido terminado";
  } else {
    rol.className = `rol ${e.rol}`;
    rol.textContent = e.fase === "aereo" ? (e.rol === "ataque" ? "Duelo aéreo: atacás vos" : "Duelo aéreo: defendés vos")
      : e.fase === "corner" ? (e.rol === "ataque" ? "Córner a favor" : "Córner en contra")
      : e.rol === "ataque" ? "Atacás: tenés la pelota" : "Defendés: Rojo tiene la pelota";
  }

  renderCancha();
  renderArqueros();
  renderAcciones();
  renderResumen();
  renderMesa();

  if (huboJugada && e.eventos.length) {
    renderEventos(e.eventos);
    historial.unshift({ turno: e.turno, eventos: e.eventos });
    renderHistorial();
    avisos(e.eventos);
  } else if (!huboJugada) {
    $("#eventos").innerHTML = '<li class="vacio">Todavía no hubo jugadas.</li>';
    renderHistorial();
  }

  aplicarEquipaciones(e);
  renderObjetivosPartido(e);
  if (e.terminado) {
    const [a, r] = e.goles;
    $("#modal-titulo").textContent = a > r ? "¡Ganaste!" : a < r ? "Perdiste" : "Empate";
    $("#modal-texto").textContent = `Azul ${a} - ${r} ${e.run ? e.run.encuentro.nombre : "Rojo"}`;
    // en el modo roguelike: lo que pedia la directiva, si se cumplio, y se vuelve al recorrido
    const obj = e.run && e.run.encuentro ? e.run.encuentro.objetivos : null;
    $("#modal-objetivos").hidden = !obj;
    if (obj) {
      const ok = obj.every((o) => o.cumple);
      $("#modal-objetivos").innerHTML = obj.map((o) => `<li class="${o.cumple ? "ok" : "mal"}">${o.cumple ? "✔" : "✘"} ${esc(o.texto)}</li>`).join("")
        + `<li class="veredicto ${ok ? "ok" : "mal"}">${ok ? "La directiva está conforme" : "La directiva no está conforme: perdés una vida"}</li>`;
    }
    $("#btn-revancha").hidden = !!obj;
    $("#btn-modal-menu").hidden = !!obj;
    $("#btn-volver-run").hidden = !obj;
    $("#modal").hidden = false;
  } else {
    $("#modal").hidden = true;
  }
}

/** Arriba, durante un partido del modo roguelike: lo que pide la directiva y como va. */
function renderObjetivosPartido(e) {
  const b = $("#barra-objetivos");
  const obj = e.run && e.run.encuentro ? e.run.encuentro.objetivos : null;
  b.hidden = !obj;
  $("#btn-nuevo").hidden = !!obj;
  if (!obj) return;
  const como = (o) => o.tipo === "ganar" || o.tipo === "diferencia" ? `${o.valor > 0 ? "+" : ""}${o.valor}`
    : o.tipo === "invicto" ? `${o.valor} recibidos` : `${o.valor}/${o.n}`;
  b.innerHTML = `<b>Directiva</b>` + obj.map((o) => `<span class="obj ${o.cumple ? "ok" : ""}" title="${esc(o.texto)}">${o.cumple ? "✔" : "○"} ${esc(o.texto)} <small>(${como(o)})</small></span>`).join("");
}

function renderCancha() {
  const cancha = $("#cancha");
  cancha.innerHTML = "";
  cancha.className = "cancha" + (modoDef ? ` modo-${modoDef}` : "") + (modoAtk ? ` modo-${modoAtk}` : "");
  const celdas = [];
  for (let f = 0; f < FILAS; f++) {
    for (let c = 0; c < COLS; c++) {
      const z = document.createElement("div");
      z.className = "zona" + ((f === 0 || f === FILAS - 1) && (c === 1 || c === 2) ? " area" : "");
      z.innerHTML = `<span class="etq">${nombreZona({ f, c })}</span>`;
      celdas.push(z);
      cancha.appendChild(z);
    }
  }
  const linea = document.createElement("div");
  linea.className = "linea-media";
  cancha.appendChild(linea);

  const e = estado;
  if (e.terminado) return;
  const celda = (z) => celdas[z.f * COLS + z.c];
  if (e.fase === "aereo") return renderCanchaAereo(celda, celdas);
  if (e.fase === "corner") return renderCanchaCorner(celda);

  if (e.lineaY != null) {
    const lo = document.createElement("div");
    lo.className = "linea-offside";
    lo.style.top = `${e.lineaY * 100}%`;
    lo.innerHTML = `<span>🚩 línea del offside</span>`;
    lo.title = "Último defensor: un receptor más adelantado que esta línea (en campo rival) está en fuera de juego";
    cancha.appendChild(lo);
  }
  const atk = e.ataca === "Azul" ? "azul" : "rojo";
  const df = atk === "azul" ? "rojo" : "azul";
  const usuarioDefiende = e.rol === "defensa";
  // Estrella: se activo este turno (gasto una carga) -> cartel sobre el de la pelota, una sola vez
  if (e.estrellaNueva && estrellaMostrada !== e.turno) {
    estrellaMostrada = e.turno;
    const c = document.createElement("div");
    c.className = "cartel cartel-estrella";
    c.textContent = usuarioDefiende ? `⭐ Estrella de ${e.ataca}: hay compañeros en el humo` : "⭐ ¡Estrella! Tus compañeros entran en el humo";
    c.style.left = `${((e.pelota.c + 0.5) / COLS) * 100}%`;
    c.style.top = `${((e.pelota.f + 0.5) / FILAS) * 100}%`;
    cancha.appendChild(c);
  }
  const deQuien = usuarioDefiende ? "Tu defensor" : "El defensor libre de Rojo";

  // hasta donde llega el defensor controlado con su energia
  celdas.forEach((z, k) => {
    const pos = { f: Math.floor(k / COLS), c: k % COLS };
    if (distancia(pos, e.libre) <= e.alcance && !mismaZona(pos, e.pelota)) z.classList.add("alcance");
  });

  celda(e.pelota).append(ficha(atk, {
    pelota: true, camiseta: e.portador, energia: e.portadorEnergia,
    title: `#${e.portador} de ${e.ataca}, con la pelota · energía ${e.portadorEnergia}/${e.energiaMax} (tirar y centrar gastan)`,
  }));
  celda(e.libre || e.pelota).append(
    ficha(df, {
      chica: true,
      controlado: true,
      camiseta: e.libreNum,
      energia: e.libreEnergia,
      badge: usuarioDefiende ? "Vos" : "?",
      title: `${deQuien} (#${e.libreNum}): energía ${e.libreEnergia}/${e.energiaMax}, llega hasta ${e.alcance} casilla${e.alcance === 1 ? "" : "s"}`
        + (usuarioDefiende ? "" : ". No sabés qué va a hacer"),
    })
  );
  e.opciones.forEach((o) => {
    if (o.tipo !== "pase" || o.alEspacio) return; // el del pase al espacio ya esta en la cancha (en su casilla)
    const f = ficha(atk, { chica: true, num: o.i + 1, camiseta: o.num, humo: o.humo, title: `#${o.num}: receptor del pase ${o.i + 1}` + textoHumo(o) });
    if (modoDef === "marcar") {
      const lejos = distancia(e.libre, o.zona), costo = costoMover(lejos);
      if (lejos > e.alcance) {
        f.classList.add("fuera-alcance");
        f.title = `#${o.num}: está a ${lejos} casillas, no te alcanza la energía`;
      } else {
        f.classList.add("elegible");
        f.title = `Marcar al #${o.num} (${nombreZona(o.zona)}) · gasta ${costo} de energía`;
        f.addEventListener("click", (ev) => { ev.stopPropagation(); marcar(o.zona); });
        f.addEventListener("mouseenter", () => { resaltar(o.i); ayudaDef(`Marcar al #${o.num} (${nombreZona(o.zona)}): pase ${o.i + 1} queda en ${pct(o.siMarca)}% (ahora ${pct(o.prob)}%).`
          + (o.desmarque ? " 🏃 Tiene Desmarcarse: +2 al pase, cuesta más cortarlo." : "") + ` ${textoCosto(costo)} Lo seguís marcando el próximo turno.`); });
        f.addEventListener("mouseleave", () => { resaltar(null); ayudaDef(null); });
      }
    }
    celda(o.zona).append(f);
  });
  e.defensores.forEach((d) => {
    const quien = d.rol === "marca" ? "Marca al receptor"
      : d.rol === "encima" ? "Lo venía marcando: está encima del de la pelota (−1 a pases y tiros, avanzar es duelo)"
      : d.rol === "ultimo" ? "Último defensor: marca la línea del offside y protege la zona" : "Protege la zona";
    celda(d.zona).append(
      ficha(df, {
        chica: true,
        camiseta: d.num,
        energia: d.energia,
        badge: d.rol === "marca" || d.rol === "encima" ? "M" : d.rol === "ultimo" ? "L" : "P",
        persist: d.persistente,
        title: `#${d.num} · ${quien}` + (d.persistente ? " (sigue del turno anterior)" : "") + ` · energía ${d.energia}/${e.energiaMax}`,
      })
    );
  });

  if (modoAtk === "centrar") {
    e.opciones.filter((o) => o.tipo === "centro").forEach((o) => {
      const z = celda(o.zona);
      z.classList.add("elegible", "destino-centro");
      z.insertAdjacentHTML("beforeend", `<span class="costo ${o.offside ? "offside-tag" : ""}">${o.offside ? "🚩" : pct(o.prob) + "%"}</span>`
        + (o.costoAtk ? `<span class="costo-atk ${o.sinEnergia ? "sin" : ""}">−${o.costoAtk}⚡</span>` : ""));
      if (centroSel && centroSel.i === o.i) z.classList.add("centro-sel");
      // igual que el disparo: tocar elige (se ve en la pantalla grande) y se confirma con el boton
      z.addEventListener("click", () => elegirCentroOpcion && elegirCentroOpcion(o));
    });
  }

  if (modoAtk === "avanzar") {
    avances().forEach(({ o, dir }) => {
      const z = celda(o.zona);
      z.classList.add("elegible", "destino-avance");
      z.insertAdjacentHTML("beforeend", `<span class="dir-marca">${dir.flecha}</span>`);
      z.addEventListener("click", () => atacar(o.i));
    });
  }

  if (modoDef === "proteger") {
    celdas.forEach((z, k) => {
      const pos = { f: Math.floor(k / COLS), c: k % COLS };
      if (mismaZona(pos, e.pelota)) return;
      const lejos = distancia(e.libre, pos), costo = costoMover(lejos);
      if (lejos > e.alcance) return; // no le alcanza la energia
      const esDescanso = lejos === 0;
      z.classList.add("elegible");
      z.insertAdjacentHTML("beforeend", `<span class="costo ${esDescanso ? "descanso" : ""}">${esDescanso ? "+1⚡" : `−${costo}⚡`}</span>`);
      z.addEventListener("click", () => (esDescanso ? descansar() : proteger(pos)));
      z.addEventListener("mouseenter", () => {
        const afecta = efectoProteger(pos);
        const pre = esDescanso ? `Descansar en ${nombreZona(pos)}` : `Proteger ${nombreZona(pos)}`;
        const pie = esDescanso ? ` No te movés: recuperás +${1} de energía (además del +1 de todos).` : ` ${textoCosto(costo)} Te quedás ahí también el próximo turno.`;
        if (afecta.length) {
          resaltar(afecta[0].i);
          ayudaDef(`${pre}: ` + afecta.map((o) => o.tipo === "tiro"
            ? `te parás adelante del que patea: tapás el recto (−1 si patea ahí)`
            : `${o.tipo} ${o.i + 1} queda en ${pct(o.siProtege)}% (ahora ${pct(o.prob)}%)`).join(", ") + "." + pie);
        } else {
          ayudaDef(`${pre}: este turno no tapa ninguna flecha.` + pie);
        }
      });
      z.addEventListener("mouseleave", () => { resaltar(null); ayudaDef(null); });
    });
  }

  cancha.appendChild(dibujarFlechas());
}

/** Texto del gasto de energia `costo` (casillas + el extra por moverse) con la energia actual del controlado. */
function textoCosto(costo) {
  const e = estado;
  if (costo > e.libreEnergia) return `Gasta ${costo} de energía pero tenés ${e.libreEnergia}: vas cansado (pesás menos y −2 en los duelos).`;
  return `Gasta ${costo} de energía (te quedan ${e.libreEnergia - costo}; como corrés, este turno no recuperás).`;
}

/** Los arqueros (camiseta 1), parados en su arco. Azul ataca hacia arriba: arriba ataja Rojo. */
function renderArqueros() {
  const poner = (sel, color, eq) => {
    const arco = $(sel);
    arco.innerHTML = "";
    const f = ficha(color, { chica: true, camiseta: 1, title: `Arquero de ${eq} (#1)` });
    f.classList.add("arquero");
    arco.appendChild(f);
  };
  poner(".arco.arriba", "rojo", "Rojo");
  poner(".arco.abajo", "azul", "Azul");
}

/** Quienes estaban en la mesa en el render anterior (por equipo), para animar solo a los que salen del mazo. */
const mesaAnterior = {};

/** La playercard de cada camiseta: la del mismo jugador que su cara (ver jugadorDe). */
const cartaDe = jugadorDe;

/**
 * Las playercards traen los stats dibujados abajo. Encima de esa franja dibujamos los stats de
 * src/futbol/data/players.txt (y data/arqueros.txt para los arqueros), asi se pueden cambiar o
 * agregar stats sin tocar las imagenes.
 * Para cada carta: ancho y alto de la imagen (px) y la fila donde empieza la franja de stats.
 * Una carta que no este aca se toma como 348x600 con la franja en el 84%.
 */
const CARTAS = {
  "001": { w: 348, h: 523, franja: 441 },
  "002": { w: 228, h: 350, franja: 306 },
  "003": { w: 193, h: 328, franja: 294 },
  "004": { w: 281, h: 390, franja: 343 },
  "005": { w: 212, h: 320, franja: 270 },
  "006": { w: 428, h: 642, franja: 556 },
  "007": { w: 273, h: 499, franja: 445 },
  "008": { w: 230, h: 345, franja: 295 },
  "009": { w: 311, h: 421, franja: 358 },
};
/** Abreviatura de cada columna (si falta, se usan las 3 primeras letras). */
const ABREV = {
  tiro: "TIR", regate: "REG", vision: "VIS", vis: "VIS", defensa: "DEF", pase: "PAS", salto: "SAL",
  cabesazo: "CAB", cabezazo: "CAB", pelota_parada: "PP", pos: "POS", ret: "RET", ataj: "ATA", reflejos: "REF",
};
/** Columnas que no van en la franja (no son stats o ya estan en la imagen). */
const NO_STATS = new Set(["id", "000", "player", "nombre", "media", "pasiva", "capitan"]);
/** Archivos de src/futbol/data con los stats: una fila por jugador, la primera columna es el id. */
const ARCHIVOS_STATS = ["players.txt", "arqueros.txt"];
/** id de jugador ("001") -> [{ abrev, nombre, valor }]. */
let STATS = {};

/** Lee un archivo de stats: "id,stat1,stat2,..." y una fila por jugador. */
async function leerStats(archivo) {
  const r = await fetch(`/data/${archivo}`, { cache: "no-store" });
  if (!r.ok) throw new Error(`${archivo}: ${r.status}`);
  const filas = (await r.text()).split(/\r?\n/).map((l) => l.trim()).filter(Boolean).map((l) => l.split(",").map((c) => c.trim()));
  const cab = filas.shift().map((c) => c.toLowerCase());
  const s = {};
  for (const f of filas) {
    s[f[0]] = cab.map((col, i) => ({ col, valor: f[i] }))
      // solo columnas numericas; "tiro/atajada" es tiro para los de campo
      .filter((c, i) => i > 0 && !NO_STATS.has(c.col) && c.valor != null && /^\d+$/.test(c.valor))
      .map((c) => {
        const nombre = c.col.split("/")[0];
        return { abrev: ABREV[nombre] || nombre.slice(0, 3).toUpperCase(), nombre: nombre.replace(/_/g, " "), valor: +c.valor };
      });
  }
  return s;
}

/** id de jugador ("001") -> nombre para mostrar ("Elias Vinter"), de data/jugadores.txt. */
let NOMBRES = {};
/**
 * id de jugador -> logos de sus habilidades, de data/jugadores.txt: el id de su pasiva ("002" ->
 * src/futbol/visual/habilidades/002.svg) y "capitan" si tiene habilidad de capitan (la cinta).
 */
let LOGOS_HAB = {};
/** id de jugador -> id de su habilidad de capitan (columna capitan de data/jugadores.txt, ver data/capitanes.txt). */
const CAPITAN_ID = {};
/** id de jugador -> su calidad ("bronze", "plata", "oro", "diamond"), de data/jugadores.txt: el color de sus simbolos. */
const CALIDAD_DE = {};
/** El simbolo `logo` (src/futbol/visual/habilidades) en el color de la calidad del jugador id (el servidor lo recolorea). */
const srcSimbolo = (logo, id) => `/visual/habilidades/${encodeURIComponent(logo)}.svg` + (CALIDAD_DE[id] ? `?calidad=${encodeURIComponent(CALIDAD_DE[id])}` : "");
/** ids de los arqueros (rol "arquero" en data/jugadores.txt): llevan un guante en la carta. */
const ARQUEROS = new Set();
const guanteCarta = (id) => `<img class="pc-guante" src="${srcSimbolo("arquero", id)}" alt="" title="Arquero" draggable="false">`;

/** Lee data/jugadores.txt ("id,nombre,...") y pone el nombre con mayuscula en cada palabra. */
async function leerNombres() {
  const r = await fetch("/data/jugadores.txt", { cache: "no-store" });
  if (!r.ok) throw new Error(`jugadores.txt: ${r.status}`);
  const filas = (await r.text()).split(/\r?\n/).map((l) => l.trim()).filter(Boolean).map((l) => l.split(",").map((c) => c.trim()));
  const cab = filas.shift().map((c) => c.toLowerCase());
  const iNombre = cab.indexOf("nombre"), iPasiva = cab.indexOf("pasiva"), iCapitan = cab.indexOf("capitan"), iRol = cab.indexOf("rol"),
    iCalidad = cab.indexOf("calidad");
  const s = {};
  // de paso, el logo de las habilidades de cada uno (para la esquina de su carta)
  const valido = (v) => v && v.toLowerCase() !== "none";
  for (const f of filas) {
    if (iNombre >= 0 && f[iNombre]) s[f[0]] = f[iNombre].replace(/(^|\s)\p{L}/gu, (m) => m.toUpperCase());
    const logos = [];
    if (iPasiva >= 0 && valido(f[iPasiva])) logos.push(...f[iPasiva].split(/[;|]/).map((x) => x.trim()).filter(valido));
    if (iCapitan >= 0 && valido(f[iCapitan])) logos.push("capitan");
    LOGOS_HAB[f[0]] = logos;
    if (iCalidad >= 0 && valido(f[iCalidad])) CALIDAD_DE[f[0]] = f[iCalidad].toLowerCase();
    if (iCapitan >= 0 && valido(f[iCapitan])) CAPITAN_ID[f[0]] = f[iCapitan];
    if (iRol >= 0 && (f[iRol] || "").toLowerCase() === "arquero") ARQUEROS.add(f[0]);
  }
  return s;
}

async function cargarStats() {
  const [nombres, ...leidos] = await Promise.allSettled([leerNombres(), ...ARCHIVOS_STATS.map(leerStats)]);
  if (nombres.status === "fulfilled") NOMBRES = nombres.value;
  else console.warn("No se pudieron cargar los nombres:", nombres.reason);
  leidos.forEach((l) => {
    if (l.status === "fulfilled") Object.assign(STATS, l.value);
    else console.warn("No se pudieron cargar stats:", l.reason);
  });
  if (estado) renderMesa();
  if (!$("#pantalla-plantilla").hidden) renderPlantilla();
  // las caras nuevas (sin encuadre a mano) se miden y se vuelve a dibujar
  if (await medirCaras(Object.keys(NOMBRES))) {
    if (estado) { renderCancha(); renderMesa(); }
    if (!$("#pantalla-plantilla").hidden) renderPlantilla();
  }
}
cargarStats();

/** clave de la habilidad ("ancla") -> { nombre, descripcion }, de data/habilidades.txt. */
let HABILIDADES = {};
/** Turno en el que ya se mostro el cartel de la Estrella (para no repetirlo al redibujar). */
let estrellaMostrada = -1;
/** Lo mismo para las habilidades de capitan ("voz_de_mando"), de data/capitanes.txt. */
let CAPITANES = {};

/** Lee data/habilidades.txt o capitanes.txt ("id,clave,nombre,efectos,descripcion"); la descripcion es lo que queda de la fila. */
async function leerHabilidades(archivo = "habilidades.txt") {
  const r = await fetch(`/data/${archivo}`, { cache: "no-store" });
  if (!r.ok) throw new Error(`${archivo}: ${r.status}`);
  const filas = (await r.text()).split(/\r?\n/).map((l) => l.trim()).filter(Boolean).map((l) => l.split(",").map((c) => c.trim()));
  const cab = filas.shift().map((c) => c.toLowerCase());
  const iId = cab.indexOf("id"), iClave = cab.indexOf("clave"), iNombre = cab.indexOf("nombre"), iDesc = cab.indexOf("descripcion");
  const h = {};
  if (iClave < 0) return h;
  for (const f of filas) {
    if (!f[iClave]) continue;
    h[f[iClave].toLowerCase()] = {
      id: iId >= 0 ? f[iId] : "",
      nombre: (iNombre >= 0 && f[iNombre]) || f[iClave],
      // la descripcion es la ultima columna: si trae comas, se juntan de nuevo
      descripcion: iDesc >= 0 ? f.slice(iDesc).join(", ") : "",
    };
  }
  return h;
}
leerHabilidades().then((h) => { HABILIDADES = h; if (!$("#pantalla-plantilla").hidden) renderPlantilla(); }).catch((err) => console.warn("No se pudieron cargar las habilidades:", err));
leerHabilidades("capitanes.txt").then((h) => { CAPITANES = h; if (!$("#pantalla-plantilla").hidden) renderPlantilla(); }).catch((err) => console.warn("No se pudieron cargar las habilidades de capitán:", err));

/**
 * Click derecho en una carta de la mesa: si el jugador tiene habilidades, sale de atras de la carta
 * un panel a su derecha con el nombre y la descripcion de cada una. Si no tiene, no pasa nada.
 * El panel vive en <body> (las columnas recortan lo que se sale): una "ranura" fija pegada al borde derecho
 * de la carta, con overflow oculto, y adentro el panel que se desliza desde la izquierda, asi parece salir de atras.
 */
let detalleAbierto = null;

function cerrarDetalle() {
  if (!detalleAbierto) return;
  const { ranura, carta } = detalleAbierto;
  detalleAbierto = null;
  carta.classList.remove("con-detalle");
  ranura.classList.remove("abierto");
  setTimeout(() => ranura.remove(), 220);
}

function abrirDetalle(carta) {
  const otra = detalleAbierto && detalleAbierto.carta;
  cerrarDetalle();
  if (otra === carta) return; // click derecho de nuevo en la misma carta: la cierra
  const claves = (carta.dataset.pasiva || "").split(/[;|]/).map((c) => c.trim().toLowerCase()).filter(Boolean);
  const cap = (carta.dataset.capitan || "").trim().toLowerCase();
  if (!claves.length && !cap) return;
  const item = (tabla, c, extra = "") => {
    const h = tabla[c] || { nombre: c.charAt(0).toUpperCase() + c.slice(1).replace(/_/g, " "), descripcion: "" };
    // logo: src/futbol/visual/habilidades/NNN.svg (el id de habilidades.txt); las de capitan, la cinta (capitan.svg)
    const logo = extra ? "capitan" : h.id;
    const q = carta.dataset.calidad ? `?calidad=${encodeURIComponent(carta.dataset.calidad)}` : "";
    const img = logo ? `<img class="hab-logo" src="/visual/habilidades/${esc(logo)}.svg${q}" alt="" onerror="this.remove()">` : "";
    return `<li${extra ? ` class="${extra}"` : ""}><b>${img}<span>${extra ? "Capitán: " : ""}${esc(h.nombre)}</span></b>${h.descripcion ? `<p>${esc(h.descripcion)}</p>` : ""}</li>`;
  };
  const items = claves.map((c) => item(HABILIDADES, c)).join("") + (cap ? item(CAPITANES, cap, "hab-capitan") : "");
  const color = carta.classList.contains("rojo") ? "rojo" : "azul";
  const ranura = document.createElement("div");
  ranura.className = "detalle-ranura";
  ranura.innerHTML = `<div class="detalle-hab ${color}"><h3>Habilidad${claves.length + (cap ? 1 : 0) > 1 ? "es" : ""}</h3><ul>${items}</ul></div>`;
  document.body.appendChild(ranura);

  // a la derecha de la carta; si no entra en la pantalla, a la izquierda (saliendo hacia ese lado)
  const r = carta.getBoundingClientRect();
  const ancho = Math.min(260, window.innerWidth - 16);
  const izq = r.right + ancho + 8 > window.innerWidth && r.left - ancho - 8 >= 0;
  ranura.classList.toggle("izq", izq);
  ranura.style.width = `${ancho}px`;
  ranura.style.left = `${izq ? r.left - ancho : r.right}px`;
  const panel = ranura.firstElementChild;
  const alto = panel.offsetHeight;
  ranura.style.top = `${Math.max(8, Math.min(r.top + 12, window.innerHeight - alto - 8))}px`;
  ranura.style.height = `${alto}px`;

  carta.classList.add("con-detalle");
  detalleAbierto = { ranura, carta };
  requestAnimationFrame(() => requestAnimationFrame(() => ranura.classList.add("abierto")));
}

/** La habilidad (clave de habilidades.txt / capitanes.txt) que tiene el jugador id, de data/jugadores.txt. */
const claveHab = (tabla, idHab) => Object.keys(tabla).find((k) => tabla[k].id === idHab) || "";

/** data-pasiva / data-capitan de un jugador de la plantilla (para el panel del click derecho). */
function datosHab(el, id) {
  el.dataset.pasiva = (LOGOS_HAB[id] || []).filter((l) => l !== "capitan").map((l) => claveHab(HABILIDADES, l)).filter(Boolean).join(";");
  el.dataset.capitan = CAPITAN_ID[id] ? claveHab(CAPITANES, CAPITAN_ID[id]) : "";
  el.dataset.calidad = CALIDAD_DE[id] || "";
}

document.addEventListener("contextmenu", (ev) => {
  // las cartas de la mesa, en la plantilla los suplentes y los que estan en la cancha o el arco,
  // y en un fichaje las tres que te ofrecen (ya dadas vuelta)
  const carta = ev.target.closest(".mesa-cartas .pcard, #pantalla-plantilla .pcard, #pantalla-plantilla .pl-ficha, #fichaje-cartas .fichaje-carta.vuelta");
  if (!carta) return;
  ev.preventDefault();
  abrirDetalle(carta);
});
document.addEventListener("pointerdown", (ev) => {
  if (ev.button === 2 || !detalleAbierto || ev.target.closest(".detalle-ranura")) return;
  cerrarDetalle();
});
document.addEventListener("keydown", (ev) => { if (ev.key === "Escape") cerrarDetalle(); });
window.addEventListener("resize", cerrarDetalle);
document.addEventListener("scroll", cerrarDetalle, true);

/**
 * La playercard `id` entera (la imagen ya trae el nombre) y abajo, como una extension de la carta, los stats
 * de players.txt / arqueros.txt. Arriba a la derecha los logos de sus habilidades; a los arqueros, un guante abajo.
 * `num` es lo que se muestra si la imagen no carga.
 */
function htmlCartaImg(id, num, extra = "", enImagen = "") {
  const c = CARTAS[id] || { w: 1587, h: 2245 };
  const stats = STATS[id] || [];
  const celdas = stats.map((s) => `<span class="pc-stat" title="${esc(s.nombre)}: ${s.valor}"><small>${s.abrev}</small><b>${s.valor}</b></span>`).join("");
  // hasta 6 stats en una fila; con mas, dos filas
  const cols = stats.length > 6 ? Math.ceil(stats.length / 2) : Math.max(stats.length, 1);
  const franja = stats.length ? `<div class="pc-stats" style="--cols:${cols}">${celdas}</div>` : "";
  // la proporcion real la pone la imagen al cargar (CARTAS es solo la primera estimacion)
  // .pc-carta es la carta entera (imagen + stats) con su marco: lo mas grande que entra, sin relleno alrededor.
  // `extra` va encima de la carta (camiseta, capitan, la pelota del que la tiene); `enImagen`, sobre la imagen (la energia)
  return `<div class="pc-arte"><div class="pc-foto"><div class="pc-carta" style="--ar:${c.w} / ${c.h}">
      <div class="pc-imgcaja">
        <img src="/visual/playercard/${id}.png" alt="" draggable="false"
          onload="this.closest('.pc-carta').style.setProperty('--ar', this.naturalWidth + ' / ' + this.naturalHeight)"
          onerror="this.closest('.pc-arte').outerHTML='<div class=&quot;pc-img sin-img&quot;>${num}</div>'">${htmlLogosHab(id)}${ARQUEROS.has(id) ? guanteCarta(id) : ""}${enImagen}
      </div>${franja}${extra}</div></div></div>`;
}

/** Los logos de las habilidades del jugador, arriba a la derecha de su carta (el de capitan, abajo de los otros). */
function htmlLogosHab(id) {
  const logos = LOGOS_HAB[id] || [];
  if (!logos.length) return "";
  const titulo = (l) => {
    if (l === "capitan") return "Capitán";
    const h = Object.values(HABILIDADES).find((x) => x.id === l);
    return h ? h.nombre : "";
  };
  return `<div class="pc-habs">${logos.map((l) => `<img class="pc-hab${l === "capitan" ? " cap" : ""}" src="${srcSimbolo(l, id)}" alt="" title="${esc(titulo(l))}" draggable="false" onerror="this.remove()">`).join("")}</div>`;
}

/**
 * La mesa: una playercard por jugador de cada plantel. Arriba las del rival (Rojo), abajo las tuyas (Azul),
 * cada fila ordenada por camiseta. Cada carta dice que esta haciendo ese jugador en la jugada actual.
 */
/**
 * Sinergias de equipo (data/equipo.txt): con 3, 5 o 7 del mismo club en el plantel, +0,5 / +1 / +2 a una stat.
 * bono viene en puntos de stat (+5 = +0,5 a la tirada).
 */
function htmlSinergias(lista) {
  // en la mesa solo las que ya juntan 2 o más (las de uno solo llenan la cabecera sin decir nada)
  return lista.filter((s) => s.cuantos >= 2).map((s) => {
    const activa = s.bono > 0;
    const dec = (b) => String(b / 10).replace(".", ",");
    // lo que suma cada escalon (3, 5, 7): lo manda el servidor (un club puede tener los suyos)
    const bonos = (s.bonos || "5;10;20").split(";").map(Number);
    const desde = [3, 5, 7];
    const k = desde.findIndex((n) => n > s.cuantos);
    const bono = activa ? `+${dec(s.bono)} ${s.stat}` : `${s.stat}: sin bono`;
    const titulo = `${s.club}: ${s.cuantos} ${s.tipo === "pais" ? "del país" : "del club"} en el plantel → ${activa ? `+${dec(s.bono)} a ${s.stat}` : "todavía no suma"}`
      + (k >= 0 ? ` (faltan ${desde[k] - s.cuantos} para +${dec(bonos[k])})` : "")
      + `. Escalones: ${desde.map((n, i) => `${n} = +${dec(bonos[i])}`).join(", ")}.`;
    // icono: la bandera del pais o el escudo del club (si no hay imagen, la cadenita)
    const img = s.tipo === "pais" ? `/visual/banderas/${s.id}.png` : s.id && /^\d+$/.test(s.id) ? `/visual/equipos/${s.id}.png` : "";
    const icono = img ? `<img class="sinergia-logo" src="${img}" alt="" onerror="this.replaceWith('🔗')">` : "🔗";
    return `<span class="sinergia${activa ? " activa" : ""}" title="${esc(titulo)}">${icono} ${esc(s.club)} ${s.cuantos}/7 · ${esc(bono)}</span>`;
  }).join("");
}

function renderMesa() {
  cerrarDetalle();
  const e = estado;
  if (!e.planteles) return;
  const idxAtk = e.ataca === "Azul" ? 0 : 1, idxDef = 1 - idxAtk;
  // estado[equipo] = Map(num -> {txt, clase, opcion})
  const info = [new Map(), new Map()];
  const poner = (k, num, txt, clase = "", opcion = null) => { if (num != null && !info[k].has(num)) info[k].set(num, { txt, clase, opcion }); };
  const rolDef = { marca: "Marca", encima: "Encima", ultimo: "Último (L)", protege: "Protege" };
  if (!e.terminado && e.fase === "aereo") {
    poner(idxAtk, e.aereo.atkNum, "🟡 Salta", "pelota");
    e.aereo.companeros.forEach((c) => poner(idxAtk, c.num, "Cerca"));
    poner(idxDef, e.aereo.defNum, "🟡 Salta", "pelota");
    e.aereo.defensores.forEach((d) => poner(idxDef, d.num, "Cerca"));
  } else if (!e.terminado && e.fase === "corner") {
    poner(idxAtk, e.corner.pateador, "🚩 Patea", "pelota");
    e.corner.atacantes.forEach((a) => poner(idxAtk, a.num, "En el área"));
    e.corner.defensores.forEach((d) => poner(idxDef, d.num, "En el área"));
  } else if (!e.terminado) {
    poner(idxAtk, e.portador, "⚽ Con la pelota", "pelota");
    e.opciones.forEach((o) => {
      if (o.tipo === "pase" && o.num && !o.alEspacio) poner(idxAtk, o.num, `Pase ${o.i + 1} · <span class="prob ${claseProb(o.prob)}">${pct(o.prob)}%</span>`
        + (o.humo ? `<br><span class="txt-humo">💨 ${o.humo === "sigilo" ? "Sigilo" : "Estrella"}</span>` : ""), o.humo ? "humo" : "", o);
    });
    // pase al espacio (Metavision): se suma a la carta del que pica
    e.opciones.forEach((o) => {
      const s = o.tipo === "pase" && o.alEspacio && info[idxAtk].get(o.num);
      if (s) s.txt += `<br><span class="txt-meta">👁 Pique ${o.i + 1} · <span class="prob ${claseProb(o.prob)}">${pct(o.prob)}%</span></span>`;
    });
    const usuarioDefiende = e.rol === "defensa";
    poner(idxDef, e.libreNum, usuarioDefiende ? "Vos (libre)" : "Libre · ?", "ctrl");
    e.defensores.forEach((d) => poner(idxDef, d.num, rolDef[d.rol] || "Protege"));
  }

  const puedeTocar = !e.terminado && e.fase !== "aereo" && e.fase !== "corner" && e.rol === "ataque";
  const carta = (pl, k) => (j) => {
    const color = pl.equipo.toLowerCase();
    const s = info[k].get(j.num);
    // atacando en una jugada normal: tocar a un compañero es pasarle, tocar al de la pelota es avanzar
    const jugable = puedeTocar && k === idxAtk && s && (s.opcion || j.num === e.portador);
    const brilla = j.pasiva === "estrella" && j.activa; // Estrella en juego: la carta entera se ilumina
    const clase = `pcard ${color}` + (s ? " en-cancha" : "") + (s && s.clase ? ` ${s.clase}` : "") + (brilla ? " brilla" : "")
      + (j.activa ? " hab-activa" : "")
      + (jugable ? " clicable" : "") + (jugable && s.opcion && s.opcion.offside ? " offside" : "")
      + (jugable && !s.opcion && modoAtk === "avanzar" ? " elegida" : "");
    const titulo = `#${j.num} de ${pl.equipo} · energía ${j.energia}/${e.energiaMax}` + (s ? "" : " · fuera de la jugada");
    const id = j.id || null;
    // encima de la carta: la camiseta, la C del capitan y, si tiene la pelota, una ficha con la pelota afuera de la esquina
    const encima = `<span class="pc-camiseta">${j.num}</span>`
      + (j.capitan ? `<span class="pc-capitan" title="Capitán">C</span>` : "")
      + (s && s.clase === "pelota" ? `<span class="pc-balon" title="Tiene la pelota">⚽</span>` : "");
    const img = id ? htmlCartaImg(id, j.num, encima, htmlEnergiaCarta(j.energia)) : `<div class="pc-img sin-img">${j.num}</div>`;
    const ayuda = !jugable ? "" : s.opcion ? ` · tocá para pasarle (${pct(s.opcion.prob)}%)` : " · tocá para avanzar";
    return `<div class="${clase}" title="${esc(titulo + ayuda)}" data-opcion="${s && s.opcion ? s.opcion.i : ""}"${jugable && !s.opcion ? " data-avanzar" : ""}${j.pasiva ? ` data-pasiva="${esc(j.pasiva)}"` : ""}${j.capitan ? ` data-capitan="${esc(j.capitan)}"` : ""}${j.calidad ? ` data-calidad="${esc(j.calidad)}"` : ""}>
        ${img}
        ${id ? "" : encima}
        <div class="pc-pie">
          <div class="pc-estado">${s ? s.txt : "Fuera de la jugada"}</div>
          ${id ? "" : htmlPips(j.energia)}
          ${htmlCargas(j)}
        </div>
      </div>`;
  };
  const llenar = (sel, selMazo, nombre) => {
    const k = e.planteles.findIndex((pl) => pl.equipo === nombre);
    const cont = $(sel), mazo = $(selMazo);
    if (k < 0) { cont.innerHTML = ""; mazo.innerHTML = ""; return; }
    const pl = e.planteles[k];
    const sg = $(sel.replace("mesa-", "sinergia-"));
    if (sg) sg.innerHTML = htmlSinergias(pl.sinergias || []);
    // salen del mazo solo los que estan en juego este turno; los demas quedan en el mazo
    const enJuego = [...pl.jugadores].filter((j) => info[k].has(j.num)).sort((a, b) => a.num - b.num);
    const quedan = pl.jugadores.length - enJuego.length;
    mazo.classList.toggle("vacio", quedan === 0);
    mazo.title = `Mazo de ${pl.equipo}: ${quedan} jugador${quedan === 1 ? "" : "es"} fuera de la jugada`;
    // la pila: una carta boca abajo por cada uno que queda (corridas un poquito para que se vea el grosor)
    let pila = "";
    for (let i = 0; i < Math.max(quedan, 1); i++) {
      const d = Math.min(i, 5) * 2;
      pila += `<div class="dorso${i === Math.max(quedan, 1) - 1 ? " tapa" : ""}" style="transform:translate(${-d}px, ${-d}px)">${i === Math.max(quedan, 1) - 1 && quedan ? "⚽" : ""}</div>`;
    }
    mazo.innerHTML = pila + `<span class="cuenta">Mazo · ${quedan}</span>`;

    // las que no estaban en la mesa el turno anterior salen del mazo con animacion
    const antes = mesaAnterior[nombre] || new Set();
    cont.style.setProperty("--n", Math.max(enJuego.length, 1));
    cont.innerHTML = enJuego.length
      ? enJuego.map(carta(pl, k)).join("")
      : '<span class="vacio-mesa">Nadie en juego</span>';
    cont.querySelectorAll(".pcard").forEach((c, i) => {
      if (!antes.has(enJuego[i].num)) { c.classList.add("sale"); c.style.animationDelay = `${i * 70}ms`; }
    });
    mesaAnterior[nombre] = new Set(enJuego.map((j) => j.num));
    // pasar el mouse por un receptor resalta su flecha en la cancha
    cont.querySelectorAll(".pcard[data-opcion]:not([data-opcion=''])").forEach((c) => {
      const i = Number(c.dataset.opcion);
      c.addEventListener("mouseenter", () => resaltar(i));
      c.addEventListener("mouseleave", () => resaltar(null));
      if (c.classList.contains("clicable")) c.addEventListener("click", () => { if (!ocupado) atacar(i); });
    });
    cont.querySelectorAll(".pcard[data-avanzar]").forEach((c) => {
      c.addEventListener("click", () => {
        if (ocupado) return;
        cambiarModoAtk(modoAtk === "avanzar" ? null : "avanzar");
      });
    });
  };
  llenar("#mesa-rival", "#mazo-rival", "Rojo");
  llenar("#mesa-propia", "#mazo-propia", "Azul");
}

function centro(z) {
  return { x: z.c * CELDA + CELDA / 2, y: z.f * CELDA + CELDA / 2 };
}

function dibujarFlechas() {
  const e = estado;
  const svg = document.createElementNS(SVGNS, "svg");
  svg.setAttribute("viewBox", `0 0 ${COLS * CELDA} ${FILAS * CELDA}`);
  svg.setAttribute("preserveAspectRatio", "none");
  svg.classList.add("flechas");
  svg.innerHTML = `<defs>
    <marker id="punta" viewBox="0 0 10 10" refX="7" refY="5" markerWidth="4" markerHeight="4" orient="auto-start-reverse">
      <path d="M0,0 L10,5 L0,10 z" fill="#fff"/></marker>
    <marker id="punta-meta" viewBox="0 0 12 12" refX="7" refY="6" markerWidth="3.2" markerHeight="3.2" orient="auto-start-reverse">
      <path d="M0,0 L12,6 L0,12 L3,6 z" fill="#7dd3fc"/></marker>
    <marker id="punta-pique" viewBox="0 0 10 10" refX="6" refY="5" markerWidth="5" markerHeight="5" orient="auto-start-reverse">
      <path d="M0,1 L9,5 L0,9" fill="none" stroke="#93c5fd" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></marker>
    <marker id="punta-humo" viewBox="0 0 10 10" refX="7" refY="5" markerWidth="4" markerHeight="4" orient="auto-start-reverse">
      <path d="M0,0 L10,5 L0,10 z" fill="#cbd5e1"/></marker>
    <filter id="humo-f" x="-40%" y="-40%" width="180%" height="180%">
      <feTurbulence type="fractalNoise" baseFrequency="0.045" numOctaves="2" seed="7" result="t">
        <animate attributeName="baseFrequency" values="0.045;0.06;0.045" dur="5s" repeatCount="indefinite"/></feTurbulence>
      <feDisplacementMap in="SourceGraphic" in2="t" scale="14" xChannelSelector="R" yChannelSelector="G" result="d"/>
      <feGaussianBlur in="d" stdDeviation="3"/></filter>
    <filter id="brillo-meta" x="-30%" y="-30%" width="160%" height="160%">
      <feGaussianBlur stdDeviation="5" result="b"/><feMerge><feMergeNode in="b"/><feMergeNode in="SourceGraphic"/></feMerge></filter></defs>`;

  const desde = centro(e.pelota);
  e.opciones.forEach((o) => {
    if (o.tipo !== "pase") return; // avanzar, disparar y centrar se eligen aparte, sin flecha
    const hasta = o.tipo === "tiro"
      ? { x: COLS * CELDA / 2, y: e.ataca === "Azul" ? -26 : FILAS * CELDA + 26 }
      : centro(o.zona);
    const dx = hasta.x - desde.x, dy = hasta.y - desde.y;
    const largo = Math.hypot(dx, dy) || 1;
    const ux = dx / largo, uy = dy / largo;
    const ini = { x: desde.x + ux * 24, y: desde.y + uy * 24 };
    const fin = { x: hasta.x - ux * (o.tipo === "tiro" ? 0 : 24), y: hasta.y - uy * (o.tipo === "tiro" ? 0 : 24) };

    const g = document.createElementNS(SVGNS, "g");
    g.classList.add("flecha", o.tipo);
    if (o.offside) g.classList.add("offside");
    if (o.metavision) g.classList.add("metavision");
    if (o.alEspacio) g.classList.add("al-espacio");
    if (o.humo) g.classList.add("humo");
    g.dataset.i = o.i;
    // pase al espacio (Metavision): el pique del receptor (de su casilla al destino) y el punto donde se encuentran
    if (o.alEspacio) {
      const a = centro(o.desde), b = centro(o.zona);
      const pdx = b.x - a.x, pdy = b.y - a.y, pl = Math.hypot(pdx, pdy) || 1;
      const pique = document.createElementNS(SVGNS, "path");
      pique.classList.add("pique");
      pique.setAttribute("d", `M${a.x + pdx / pl * 22},${a.y + pdy / pl * 22} L${b.x - pdx / pl * 20},${b.y - pdy / pl * 20}`);
      pique.setAttribute("marker-end", "url(#punta-pique)");
      g.appendChild(pique);
      const blanco = document.createElementNS(SVGNS, "g");
      blanco.classList.add("blanco-meta");
      blanco.innerHTML = `<circle cx="${b.x}" cy="${b.y}" r="17" class="aro"/><circle cx="${b.x}" cy="${b.y}" r="17" class="onda"/>
        <circle cx="${b.x}" cy="${b.y}" r="4" class="punto"/>`;
      g.appendChild(blanco);
    }
    // pase largo (3+ casillas): va por arriba, se dibuja como una curva
    const largo3 = o.tipo === "pase" && o.distancia >= 3;
    const curva = largo3 ? 0.28 * Math.hypot(fin.x - ini.x, fin.y - ini.y) : 0;
    const ctrl = { x: (ini.x + fin.x) / 2 - uy * curva, y: (ini.y + fin.y) / 2 + ux * curva };
    const l = document.createElementNS(SVGNS, "path");
    l.setAttribute("d", `M${ini.x},${ini.y} Q${ctrl.x},${ctrl.y} ${fin.x},${fin.y}`);
    l.setAttribute("fill", "none");
    l.setAttribute("marker-end", o.alEspacio ? "url(#punta-meta)" : "url(#punta)");
    if (o.alEspacio) {
      // debajo, una estela ancha que brilla; arriba la linea con degrade (celeste en la pelota, azul en el destino)
      const gid = `grad-meta-${o.i}`;
      const grad = document.createElementNS(SVGNS, "linearGradient");
      grad.id = gid;
      grad.setAttribute("gradientUnits", "userSpaceOnUse");
      [["x1", ini.x], ["y1", ini.y], ["x2", fin.x], ["y2", fin.y]].forEach(([k, v]) => grad.setAttribute(k, v));
      grad.innerHTML = `<stop offset="0" stop-color="#bae6fd"/><stop offset=".55" stop-color="#38bdf8"/><stop offset="1" stop-color="#2563eb"/>`;
      svg.querySelector("defs").appendChild(grad);
      const estela = l.cloneNode();
      estela.removeAttribute("marker-end");
      estela.classList.add("estela");
      g.appendChild(estela);
      l.style.stroke = `url(#${gid})`;
    }
    if (o.humo && !o.alEspacio) {
      // humo: debajo una estela gris que se deshilacha (turbulencia), arriba la linea gris
      const estela = l.cloneNode();
      estela.removeAttribute("marker-end");
      estela.classList.add("estela-humo");
      g.appendChild(estela);
      l.setAttribute("marker-end", "url(#punta-humo)");
    }
    g.appendChild(l);
    // la flecha entera se puede tocar para pasar: una copia invisible y gruesa de la linea agranda la zona del click
    if (e.rol === "ataque" && o.tipo === "pase" && !modoDef && !modoAtk) {
      const toque = document.createElementNS(SVGNS, "path");
      toque.setAttribute("d", l.getAttribute("d"));
      toque.classList.add("toque");
      toque.addEventListener("mouseenter", () => resaltar(o.i));
      toque.addEventListener("mouseleave", () => resaltar(null));
      toque.addEventListener("click", () => atacar(o.i));
      g.appendChild(toque);
    }

    // la etiqueta va cerca del destino para que no se pisen entre flechas que salen del mismo lugar
    const t = o.tipo === "tiro" ? 0.5 : 0.72;
    // punto de la curva cuadratica en t
    const ex = (1 - t) ** 2 * ini.x + 2 * (1 - t) * t * ctrl.x + t * t * fin.x;
    const ey = (1 - t) ** 2 * ini.y + 2 * (1 - t) * t * ctrl.y + t * t * fin.y;
    const et = document.createElementNS(SVGNS, "g");
    et.classList.add("etiqueta");
    const texto = (o.alEspacio ? "👁 " : o.humo ? "💨 " : o.desmarque ? "🏃 " : "") + (o.offside ? `${o.i + 1}·🚩` : `${o.i + 1}·${pct(o.prob)}%`);
    const w = 12 + texto.length * 7.6 + (o.alEspacio || o.humo || o.desmarque ? 6 : 0);
    et.innerHTML = `<rect x="${ex - w / 2}" y="${ey - 12}" width="${w}" height="24" rx="12"/>
      <text x="${ex}" y="${ey + 5}" text-anchor="middle">${texto}</text>`;
    if (!modoDef && !modoAtk) {
      et.addEventListener("mouseenter", () => resaltar(o.i));
      et.addEventListener("mouseleave", () => resaltar(null));
      if (e.rol === "ataque") et.addEventListener("click", () => atacar(o.i));
    } else {
      et.style.pointerEvents = "none";
    }
    g.appendChild(et);
    svg.appendChild(g);
  });
  return svg;
}

function resaltar(i) {
  document.querySelectorAll(".flecha").forEach((g) => {
    g.classList.toggle("activa", i != null && +g.dataset.i === i);
    g.classList.toggle("inactiva", i != null && +g.dataset.i !== i);
  });
  document.querySelectorAll(".zona.destino-hover").forEach((z) => z.classList.remove("destino-hover"));
  if (i != null && estado && !estado.terminado) {
    const o = estado.opciones[i];
    if (o.tipo !== "tiro") document.querySelectorAll(".zona")[o.zona.f * COLS + o.zona.c].classList.add("destino-hover");
  }
}

function hover(el, i) {
  el.addEventListener("mouseenter", () => resaltar(i));
  el.addEventListener("mouseleave", () => resaltar(null));
}

function ayudaDef(txt) {
  const el = $("#ayuda-def");
  if (!el) return;
  el.textContent = txt || el.dataset.base;
  el.classList.toggle("activa", !!txt);
}

function renderAcciones() {
  const cont = $("#acciones");
  const e = estado;
  cerrarArcoEnMesa();
  if (e.terminado) {
    cont.innerHTML = `<h2>Partido terminado</h2><button class="btn-prim" id="btn-otro">${e.run ? "Volver al recorrido" : "Jugar de nuevo"}</button>`;
    $("#btn-otro").onclick = () => (e.run ? cerrarPartidoRun() : jugar());
    return;
  }
  if (e.fase === "aereo") renderAereo(cont);
  else if (e.fase === "corner") renderCorner(cont);
  else if (e.rol === "ataque") renderAtaque(cont);
  else renderDefensa(cont);
}

function renderAtaque(cont) {
  const e = estado;
  const tiro = e.opciones.find((o) => o.tipo === "tiro");
  if (modoAtk === "disparar" && tiro) {
    cont.innerHTML = `<h2>⚽ Disparar desde ${nombreZona(e.pelota)}</h2>
      <p class="sub">${detalleCobertura(tiro)}. Chance: <b class="${claseProb(tiro.prob)}">${pct(tiro.prob)}%</b>
      (si el arquero adivina la zona exacta, ataja seguro; si adivina la columna, solo Atajada; si se tira a otra columna, además necesita Reflejos para llegar).</p>
      <p class="ayuda-def activa">👉 Tocá en el arco grande dónde patear.</p>`;
    elegirEnArco(tiro, "tiro", (t) => patear(tiro.i, t));
    cont.insertAdjacentHTML("beforeend", `<button class="btn-sec" id="btn-volver">← Volver</button>`);
    $("#btn-volver").onclick = () => cambiarModoAtk(null);
    return;
  }
  if (modoAtk === "centrar") {
    cont.innerHTML = `<h2>🎯 Centrar desde ${nombreZona(e.pelota)}</h2>
      <p class="sub">El % es la chance de quedarte con la pelota (que salga bien y ganar el salto). Cada casilla de distancia gasta 1⚡
      (el #${e.portador} tiene ${e.portadorEnergia}; si no le alcanza, centra igual con −${e.malusAtkSinEnergia}). Los compañeros en offside no pueden ir a buscarlo.</p>
      <p class="ayuda-def activa">👉 Tocá en la cancha grande adónde mandar el centro.</p>`;
    elegirCentro((o, p) => { centroSel = null; centrar(o.zona, p); });
    cont.insertAdjacentHTML("beforeend", `<button class="btn-sec" id="btn-volver">← Volver</button>`);
    $("#btn-volver").onclick = () => cambiarModoAtk(null);
    return;
  }
  if (modoAtk === "avanzar") {
    const disp = avances();
    const boton = (d) => {
      const a = disp.find((x) => x.dir === d);
      return a
        ? `<button class="btn-dir" data-i="${a.o.i}"><span class="flecha-dir">${d.flecha}</span><span>${d.nombre}<br><small>${a.o.zonaNombre}</small></span></button>`
        : `<button class="btn-dir" disabled><span class="flecha-dir">${d.flecha}</span><span>${d.nombre}<br><small>fuera</small></span></button>`;
    };
    cont.innerHTML = `<h2>Avanzar: elegí hacia dónde</h2>
      <p class="sub">Si en esa casilla hay un defensor protegiendo (o si te presionan), hay duelo de Regate contra Defensa. También podés tocar la casilla en la cancha.</p>
      <div class="pad">
        <div></div>${boton(DIRS[0])}<div></div>
        ${boton(DIRS[1])}<div class="pad-centro">⚽</div>${boton(DIRS[2])}
        <div></div>${boton(DIRS[3])}<div></div>
      </div>
      <button class="btn-sec" id="btn-volver">← Volver</button>`;
    cont.querySelectorAll(".btn-dir[data-i]").forEach((b) => (b.onclick = () => atacar(+b.dataset.i)));
    $("#btn-volver").onclick = () => cambiarModoAtk(null);
    return;
  }

  const avisoEncima = e.encima
    ? `<p class="aviso-encima">⚠ Te marcan encima: −1 a los pases, −1 al tiro por cada uno (hasta −3), y avanzar a cualquier lado es duelo.</p>` : "";
  // los pases no van aca: se eligen tocando su flecha en la cancha (o la carta del compañero en la mesa)
  cont.innerHTML = `<h2>Elegí tu jugada</h2>
    <p class="sub">Para pasar, tocá una flecha en la cancha. El % ya cuenta a los defensores que ves. Si el defensor libre de Rojo (<b>?</b>, el <b>#${e.libreNum}</b>) adivina tu jugada, baja.
      Tiene ${htmlPips(e.libreEnergia)} de energía: llega hasta ${e.alcance} casilla${e.alcance === 1 ? "" : "s"} (zona sombreada)${e.puedePresionar ? "" : " y no llega a presionarte"}.</p>
    ${avisoEncima}
    <button class="btn-avanzar" id="btn-avanzar"><b>🏃 Avanzar con la pelota</b><span>${e.encima
      ? "Te marcan encima: cualquier dirección es duelo" : "Elegís arriba, abajo, izquierda o derecha"}</span></button>`;
  $("#btn-avanzar").onclick = () => cambiarModoAtk("avanzar");
  const bc = nodo("button", "btn-avanzar btn-centrar");
  bc.innerHTML = `<b>🎯 Centrar</b><span>Pelota por arriba a la casilla que quieras: va el compañero más cercano y se pelea en el aire</span>`;
  bc.onclick = () => cambiarModoAtk("centrar");
  $("#btn-avanzar").after(bc);
  if (tiro) {
    const b = nodo("button", "btn-disparar");
    b.innerHTML = `<span><b>⚽ Disparar</b><span>${esc(detalleCobertura(tiro))}</span></span>${htmlProb(tiro)}`;
    b.onclick = () => cambiarModoAtk("disparar");
    $("#btn-avanzar").before(b);
  }
}

function cambiarModoAtk(m) {
  modoAtk = m;
  centroSel = null;
  // la carta del de la pelota queda marcada mientras se elige hacia donde avanzar
  document.querySelectorAll(".pcard[data-avanzar]").forEach((x) => x.classList.toggle("elegida", m === "avanzar"));
  renderCancha();
  renderAcciones();
}

function renderDefensa(cont) {
  const e = estado;
  if (e.atajar) {
    // Rojo pateo: el usuario elige a donde se tira su arquero
    const tiro = e.opciones.find((o) => o.tipo === "tiro");
    cont.innerHTML = `<h2>🧤 ¡Rojo patea desde ${nombreZona(e.pelota)}!</h2>
      <p class="sub">¿Adónde se tira tu arquero? El arco se ve como en la cancha (izquierda = lado de la columna A).
      ${tiro && tiro.tapadas.length ? "El lado sombreado lo tapa un defensor: es menos probable que patee ahí." : ""}</p>`;
    elegirEnArco(tiro || {}, "atajada", atajar);
    return;
  }
  const hayReceptores = e.opciones.some((o) => o.tipo === "pase");
  // presionar solo sirve si avanza: si pasa o patea, juega antes de que llegues
  const efectosPresion = "Solo sirve si avanza: lo hacés pelear un duelo.<br>Si pasa o patea, juega antes de que llegues.";

  const marcables = e.opciones.filter((o) => o.tipo === "pase" && distancia(e.libre, o.zona) <= e.alcance);
  const efectosDescanso = e.opciones.filter((o) => (o.tipo === "pase" || o.tipo === "tiro") && Math.round(o.siDescansa * 100) !== Math.round(o.prob * 100))
    .map((o) => `${o.i + 1}: ${pct(o.prob)}→${pct(o.siDescansa)}%`).join(" · ");
  const cansadoPresion = e.costoPresion > e.libreEnergia;
  const energiaHtml = `<div class="energia-ctrl ${e.libreEnergia === 0 ? "seco" : ""}">
      <span>Controlás al <b>#${e.libreNum}</b></span>${htmlPips(e.libreEnergia)}
      <span class="sub-e">${e.libreEnergia}/${e.energiaMax} · llegás hasta <b>${e.alcance}</b> casilla${e.alcance === 1 ? "" : "s"} (zona sombreada)</span>
    </div>${e.libreAncla ? `<p class="aviso-ancla">⚓ <b>Ancla</b>: el #${e.libreNum} se mueve una casilla como mucho, pero si se queda quieto tiene +10 a Defensa en su casilla.</p>` : ""}${e.libreEnergia < costoMover(1) ? `<p class="aviso-encima">😮‍💨 ${e.libreEnergia === 0 ? "Sin energía" : `Con ${e.libreEnergia} de energía`}: moverte 1 casilla gasta ${costoMover(1)}, así que vas cansado (pesás menos y −2 en los duelos). Si descansás, el #${e.libreNum} queda con ${Math.min(e.energiaMax, e.libreEnergia + 2)}.</p>` : ""}`;

  let paso;
  if (!modoDef) {
    paso = `<h2>¿Qué hace tu defensor?</h2>
      ${energiaHtml}
      <div class="acciones-def">
        <button class="btn-accion" id="btn-presionar" ${e.puedePresionar ? "" : "disabled"}><b>✋ Presionar <em class="gasto">−${e.costoPresion}⚡</em></b><span>${e.puedePresionar
          ? `Al de la pelota.${cansadoPresion ? " <b>Vas cansado.</b>" : ""}<br>${efectosPresion}`
          : `Está a ${e.costoPresion} casillas: no te alcanza la energía.`}</span></button>
        <button class="btn-accion" id="btn-marcar" ${marcables.length ? "" : "disabled"}><b>👤 Marcar <em class="gasto">−1⚡ x casilla +${e.costoExtraMover}</em></b><span>${hayReceptores && !marcables.length
          ? "Ningún rival a tu alcance." : "Elegís a qué jugador rival.<br>Lo seguís el próximo turno."}</span></button>
        <button class="btn-accion" id="btn-proteger"><b>🛡 Proteger <em class="gasto">−1⚡ x casilla +${e.costoExtraMover}</em></b><span>Elegís una casilla a tu alcance.<br>Te quedás ahí el próximo turno.</span></button>
        <button class="btn-accion descanso" id="btn-descansar"><b>😴 Descansar <em class="gasto bueno">+1⚡</em></b><span>Protegés tu casilla (${nombreZona(e.libre)}) sin moverte.<br>${efectosDescanso || "Ahí no tapás ninguna flecha."}</span></button>
      </div>`;
  } else {
    const base = modoDef === "marcar"
      ? "Tocá en la cancha al jugador rival que querés marcar (los que tienen número). Los que están fuera de tu alcance aparecen apagados."
      : "Tocá una casilla a tu alcance para protegerla (cada una muestra cuánta energía gasta). Tocar la tuya es descansar.";
    paso = `<h2>${modoDef === "marcar" ? "👤 Marcar: elegí un jugador" : "🛡 Proteger: elegí una casilla"}</h2>
      <p class="ayuda-def" id="ayuda-def" data-base="${esc(base)}">${esc(base)}</p>
      <button class="btn-sec" id="btn-volver">← Volver</button>`;
  }

  cont.innerHTML = `${paso}
    <h3 class="sub-titulo">Jugadas posibles de Rojo</h3>
    <div class="opciones"></div>`;

  if (!modoDef) {
    $("#btn-presionar").onclick = presionar;
    $("#btn-marcar").onclick = () => cambiarModo("marcar");
    $("#btn-proteger").onclick = () => cambiarModo("proteger");
    $("#btn-descansar").onclick = descansar;
  } else {
    $("#btn-volver").onclick = () => cambiarModo(null);
  }

  const lista = cont.querySelector(".opciones");
  e.opciones.forEach((o) => {
    if (o.tipo === "avance" || o.tipo === "centro") return;
    const d = document.createElement("div");
    d.className = "opcion";
    // presionar no cambia pases ni tiros (juega antes de que llegues): no se muestra
    const partesEf = [];
    if (o.tipo === "tiro" && o.frente) partesEf.push(`si te ponés en ${nombreZona(o.frente)} (entre el arco y el que patea) tapás el recto (−1 si patea ahí)`);
    if (o.siMarca != null) partesEf.push(`si lo marcás ${pct(o.siMarca)}%`);
    if (o.siProtege != null) partesEf.push(`si protegés ${o.zonaNombre} ${pct(o.siProtege)}%`);
    const efectos = partesEf.join(" · ");
    d.innerHTML = `<span class="n">${o.i + 1}</span>
      <span><div class="titulo">Rojo puede ${esc(o.texto)}</div><div class="det">${detalleCobertura(o)}${o.offside || !efectos ? "" : " — " + efectos}</div></span>
      ${htmlProb(o)}`;
    if (o.offside) d.classList.add("offside");
    hover(d, o.i);
    lista.appendChild(d);
  });
  const av = avances().map(({ o, dir }) => `${dir.flecha} ${o.zonaNombre}`).join("   ");
  lista.insertAdjacentHTML("beforeend", `<div class="opcion avance-info"><span class="n">🏃</span>
    <span><div class="titulo">Rojo también puede avanzar</div><div class="det">${av} — si protegés esa casilla o presionás, hay duelo.</div></span><span></span></div>`);
}

function cambiarModo(m) {
  modoDef = m;
  renderCancha();
  renderAcciones();
}

// ---------------------------------------------------------------- animacion de la jugada
const esperar = (ms) => new Promise((r) => setTimeout(r, ms));
const nombreEq = (i) => (i === 0 ? "Azul" : "Rojo");
const colorEq = (i) => (i === 0 ? "azul" : "rojo");

function nodo(tag, clase, texto) {
  const n = document.createElement(tag);
  n.className = clase;
  if (texto != null) n.textContent = texto;
  return n;
}

/**
 * Muestra en la cancha (todavia con la situacion anterior) lo que hicieron los dos:
 * a donde fue el defensor libre, a donde fue el de la pelota o la pelota, duelos y quien se la quedo.
 */
async function animar(j) {
  if (j.fase === "aereo" || j.fase === "corner" || j.tipo === "centro") return animarAereo(j);
  const cancha = $("#cancha");
  const R = cancha.getBoundingClientRect();
  const W = R.width / COLS, H = R.height / FILAS;
  const px = (z, dx = 0, dy = 0) => ({ x: (z.c + 0.5) * W + dx, y: (z.f + 0.5) * H + dy });
  const yArco = j.atacante === 0 ? -10 : R.height + 10;
  const yCartelArco = j.atacante === 0 ? 34 : R.height - 34;

  const atk = colorEq(j.atacante), df = colorEq(1 - j.atacante);
  const usuarioDefiende = j.atacante !== 0;
  const celdas = cancha.querySelectorAll(".zona");
  const celda = (z) => celdas[z.f * COLS + z.c];
  const igual = (a, b) => a && b && a.f === b.f && a.c === b.c;

  cancha.classList.add("animando");
  const capa = nodo("div", "capa-anim");
  cancha.appendChild(capa);
  const poner = (n, p) => { n.style.left = `${p.x}px`; n.style.top = `${p.y}px`; };
  const posDe = (n) => ({ x: parseFloat(n.style.left), y: parseFloat(n.style.top) });
  const actor = (n, p) => { n.classList.add("actor"); capa.appendChild(n); poner(n, p); return n; };
  const cartel = (txt, p, clase = "") => { const c = nodo("div", `cartel ${clase}`, txt); capa.appendChild(c); poner(c, p); return c; };

  // el de la pelota y el defensor libre pasan a ser "actores" que se mueven
  const fichaPelota = [...celda(j.desde).querySelectorAll(".ficha")].find((f) => f.querySelector(".pelota"));
  if (fichaPelota) fichaPelota.style.visibility = "hidden";
  cancha.querySelectorAll(".ficha.controlado").forEach((f) => (f.style.visibility = "hidden"));
  const atacante = actor(ficha(atk, { camiseta: j.portadorNum }), px(j.desde, -12));
  const inicioLibre = j.libre || j.desde;
  const defensor = actor(ficha(df, { chica: true, controlado: true, camiseta: j.libreNum, badge: usuarioDefiende ? "Vos" : "?" }), px(inicioLibre, 10, 6));
  // los que estan encima del de la pelota tambien se mueven con el
  const encimas = [...celda(j.desde).querySelectorAll(`.ficha.${df}:not(.controlado)`)].map((f, k) => {
    f.style.visibility = "hidden";
    const n = f.cloneNode(true);
    n.style.visibility = "";
    return actor(n, px(j.desde, 14, -14 + k * 6));
  });
  const pelota = actor(nodo("div", "pelota-anim", "⚽"), px(j.desde, -4, -16));
  await esperar(200);

  // 1) primero el defensor: va a marcar / proteger, descansa en su lugar, o sale a presionar al de la pelota.
  //    Presionar solo llega si el de la pelota avanza: si pasa o patea, juega mientras el defensor va en camino.
  const gasto = j.cansado ? "😮‍💨 cansado" : j.costo > 0 ? `−${j.costo}⚡` : "";
  const presionTarde = j.defensa === "presionar" && j.tipo !== "avance";
  const llegaTarde = () => {
    if (!presionTarde) return;
    defensor.classList.remove("lento");
    poner(defensor, px(j.desde, 4, 4));
    cartel("⏱ Llega tarde", px(j.desde, 0, -34), "mini-cartel libre");
  };
  if (j.defensa === "descansar") {
    defensor.classList.add("descansa");
    cartel("😴 Descansa +1⚡", px(j.defensaZona, 10, -22), `mini-cartel ${df}`);
  } else if (j.defensaZona) {
    poner(defensor, px(j.defensaZona, 14, 12));
    cartel((j.defensa === "marcar" ? "Marca" : "Protege") + (gasto ? ` ${gasto}` : ""), px(j.defensaZona, 14, -18), `mini-cartel ${df}`);
  } else if (presionTarde) {
    // sale a presionar: arranca, pero el de la pelota juega antes de que llegue
    const a = px(inicioLibre), b = px(j.desde);
    const medio = { x: a.x + (b.x - a.x) * 0.45, y: a.y + (b.y - a.y) * 0.45 };
    defensor.classList.add("lento");
    poner(defensor, medio);
    cartel("Sale a presionar…" + (gasto ? ` ${gasto}` : ""), { x: medio.x, y: medio.y - 28 }, `mini-cartel ${df}`);
  } else {
    defensor.classList.add("presiona");
    poner(defensor, px(j.desde, 4, 4));
    cartel("¡Presiona!" + (gasto ? ` ${gasto}` : ""), px(j.desde, 0, -34), `mini-cartel ${df}`);
  }
  // el defensor ya se ubico (y se ve donde quedo) antes de que juegue el de la pelota
  await esperar(presionTarde ? 300 : 700);

  const d = j.destino;
  const defsEnDestino = d ? [...celda(d).querySelectorAll(`.ficha.${df}`)] : [];
  const libreEnDestino = d && igual(j.defensaZona, d);
  // quien se queda con la pelota si la pierde el atacante
  const puntoRecupera = () => {
    if (libreEnDestino || (j.defensa === "presionar" && j.tipo === "avance")) return posDe(defensor);
    if (j.tipo === "avance" && encimas.length) return posDe(encimas[0]);
    if (defsEnDestino.length) {
      const fr = defsEnDestino[0].getBoundingClientRect();
      return { x: fr.left - R.left + fr.width / 2, y: fr.top - R.top + fr.height / 2 };
    }
    return px(d);
  };
  const marcarDuelo = () => {
    defsEnDestino.forEach((f) => f.classList.add("en-duelo"));
    if (j.tipo === "avance") encimas.forEach((n) => n.classList.add("en-duelo"));
    if (libreEnDestino || j.defensa === "presionar") defensor.classList.add("en-duelo");
  };

  if (j.tipo === "avance") {
    const hayDuelo = j.resultado === "duelo_atk" || j.resultado === "duelo_def";
    if (hayDuelo) {
      await regate(j, d, { atacante, pelota, defensor, encimas, defsEnDestino, libreEnDestino, px, poner, actor, cartel, R, atk, df });
    } else {
      poner(atacante, px(d, -12));
      poner(pelota, px(d, -4, -16));
      if (j.defensa === "presionar") poner(defensor, px(d, 14, 6)); // lo sigue
      encimas.forEach((n, k) => poner(n, px(d, 14, -14 + k * 6))); // el que lo marcaba encima tambien
      await esperar(550);
      cartel("Avanza", px(d, 0, -36), `mini-cartel ${atk}`);
      await esperar(400);
    }
    // Lateral: sigue una casilla mas por la banda (y si hay alguien ahi, otro duelo)
    if (j.lateral) {
      const l = j.lateral, lr = j.lateralResultado;
      cartel("🏃 Lateral: ¡sigue!", px(d, 0, -56), `mini-cartel ${atk}`);
      await esperar(350);
      if (lr === "libre") {
        poner(atacante, px(l, -12));
        poner(pelota, px(l, -4, -16));
        await esperar(550);
        cartel("Sigue por la banda", px(l, 0, -36), `mini-cartel ${atk}`);
        await esperar(400);
      } else {
        const libreEnL = igual(j.defensaZona, l);
        await regate({ ...j, resultado: lr === "gana" ? "duelo_atk" : "duelo_def", defensa: libreEnL ? j.defensa : "" }, l,
          { atacante, pelota, defensor, encimas: [], defsEnDestino: [...celda(l).querySelectorAll(`.ficha.${df}`)], libreEnDestino: libreEnL,
            px, poner, actor, cartel, R, atk, df });
      }
    }
  } else if (j.tipo === "pase" && j.corteEn) {
    // lo corta el defensor que estaba en el camino: la pelota no llega
    const fichasCorte = [...celda(j.corteEn).querySelectorAll(`.ficha.${df}`)];
    pelota.classList.add("vuela");
    let p = px(j.corteEn, 0, -10);
    if (igual(j.defensaZona, j.corteEn)) p = posDe(defensor);
    else if (fichasCorte.length) {
      const fr = fichasCorte[0].getBoundingClientRect();
      p = { x: fr.left - R.left + fr.width / 2, y: fr.top - R.top + fr.height / 2 };
    }
    poner(pelota, { x: p.x + 4, y: p.y - 16 });
    llegaTarde();
    await esperar(600);
    fichasCorte.forEach((f) => f.classList.add("en-duelo"));
    if (igual(j.defensaZona, j.corteEn)) defensor.classList.add("en-duelo");
    cartel(`¡Intercepta ${nombreEq(1 - j.atacante)} en el camino!`, px(j.corteEn, 0, -36), `resultado ${df}`);
    await esperar(1000);
  } else if (j.tipo === "pase" && j.resultado === "offside") {
    pelota.classList.add("vuela");
    poner(pelota, px(d, 0, -10));
    llegaTarde();
    await esperar(600);
    cartel("🚩 ¡Fuera de juego!", px(d, 0, -36), "libre");
    await esperar(800);
    cartel(`Tiro libre ${nombreEq(1 - j.atacante)}`, px(d, 0, 30), `resultado ${df}`);
    await esperar(700);
  } else if (j.tipo === "pase") {
    // pase al espacio (Metavision): el receptor sale corriendo de su casilla hacia donde va la pelota
    if (j.pique) {
      const suya = [...celda(j.pique).querySelectorAll(`.ficha.${atk}`)].find((f) => f.querySelector(".camiseta")?.textContent == j.receptorNum);
      const corre = suya ? suya.cloneNode(true) : ficha(atk, { chica: true, camiseta: j.receptorNum });
      if (suya) suya.style.visibility = "hidden";
      corre.style.visibility = "";
      actor(corre, px(j.pique, -10, 4)).classList.add("pica");
      cartel("👁 ¡Pica al espacio!", px(j.pique, 0, -34), "mini-cartel meta");
      await esperar(120);
      poner(corre, px(d, -10, 4));
    }
    // humo (Sigilo / Estrella): el receptor aparece de entre el humo (si defendias, no estaba dibujado)
    if (j.humo && !j.pique) {
      const suya = [...celda(d).querySelectorAll(`.ficha.${atk}`)].find((f) => f.querySelector(".camiseta")?.textContent == j.receptorNum);
      if (suya) suya.classList.add("sale-humo");
      else actor(ficha(atk, { chica: true, camiseta: j.receptorNum, humo: true }), px(d, -10, 4)).classList.add("sale-humo");
      cartel("💨 ¡Sale del humo!", px(d, 0, -34), "mini-cartel humo");
      await esperar(250);
    }
    pelota.classList.add("vuela");
    poner(pelota, px(d, 0, -10));
    llegaTarde();
    await esperar(650);
    if (j.resultado === "pase_ok") {
      cartel("✔ Recibe", px(d, 0, -36), `resultado ${atk}`);
      await esperar(600);
    } else if (j.resultado === "pase_cortado") {
      marcarDuelo();
      const p = puntoRecupera();
      poner(pelota, { x: p.x + 4, y: p.y - 16 });
      cartel(`¡Corta ${nombreEq(1 - j.atacante)}!`, px(d, 0, -36), `resultado ${df}`);
      await esperar(1000);
    } else {
      pelota.classList.add("suelta");
      cartel("Pelota libre", px(d, 0, -36), "libre");
      await esperar(700);
      if (j.libreGana >= 0) {
        cartel(`La agarra ${nombreEq(j.libreGana)}`, px(d, 0, 30), `resultado ${colorEq(j.libreGana)}`);
        await esperar(800);
      }
    }
  } else if (j.tipo === "tiro") {
    // a la vez: el arco grande (de frente) y la cancha, donde la pelota va a su lado del arco y el arquero se tira
    const arcoEl = document.querySelector(`.arco.${j.atacante === 0 ? "arriba" : "abajo"}`);
    const arquero = arcoEl && arcoEl.querySelector(".arquero");
    const frente = tiroDeFrente(j, capa, R);
    await esperar(120);
    pelota.classList.add("vuela");
    if (arcoEl && j.zonaTiro >= 0) {
      const ar = arcoEl.getBoundingClientRect();
      const colX = (col) => ar.left - R.left + ((col + 0.5) / 3) * ar.width;
      poner(pelota, { x: colX(j.zonaTiro % 3), y: ar.top - R.top + ar.height / 2 });
      if (arquero) {
        // se tira hacia la columna que eligio (al medio salta), y si ataja se estira un poco mas
        const dx = ((j.zonaArquero % 3) - 1) * (ar.width / 3);
        const giro = dx < 0 ? -50 : dx > 0 ? 50 : 0;
        arquero.classList.remove("ataja", "vencido");
        arquero.style.transition = "transform .5s cubic-bezier(.2,.8,.3,1)";
        arquero.style.transform = `translate(calc(-50% + ${dx}px), -50%) rotate(${giro}deg) scale(${giro ? 1.1 : 1.3})`;
      }
    } else {
      poner(pelota, { x: R.width / 2, y: yArco });
    }
    llegaTarde();
    await frente;
    if (arquero) {
      arquero.classList.add(j.resultado === "gol" ? "en-el-piso" : "atajo");
      setTimeout(() => {
        arquero.classList.remove("en-el-piso", "atajo");
        arquero.style.transform = "";
        setTimeout(() => (arquero.style.transition = ""), 500);
      }, 900);
    }
    await esperar(200);
    if (j.resultado === "gol") {
      cartel("¡GOOOL!", { x: R.width / 2, y: yCartelArco }, "gol");
      await esperar(1100);
    } else {
      cartel("¡Ataja!", { x: R.width / 2, y: yCartelArco }, "libre");
      await esperar(650);
      if (j.resultado === "rebote") {
        const cae = j.reboteEn ? px(j.reboteEn, 0, -10) : { x: R.width / 2 + 40, y: j.atacante === 0 ? 50 : R.height - 50 };
        pelota.classList.add("suelta");
        poner(pelota, cae);
        await esperar(450);
        cartel(j.libreGana >= 0 ? `Rebote: la agarra ${nombreEq(j.libreGana)}` : "Rebote",
          { x: cae.x, y: cae.y + 34 }, `resultado ${j.libreGana >= 0 ? colorEq(j.libreGana) : ""}`);
        await esperar(900);
      } else {
        cartel("Se queda con la pelota", { x: R.width / 2, y: j.atacante === 0 ? 70 : R.height - 70 }, `resultado ${df}`);
        await esperar(700);
      }
    }
  }
  await esperar(150);
  capa.remove();
  cancha.classList.remove("animando");
}

/**
 * El tiro visto de frente: el arco con la diana donde pateo, la pelota que va hacia ahi y los guantes
 * donde se tiro el arquero; si ataja, despues los guantes van a la pelota. Las columnas que tapaba un defensor quedan sombreadas.
 * Se ve en grande en el lugar de la mesa, con quien patea y quien ataja al costado.
 */
async function tiroDeFrente(j, capa, R) {
  if (j.zonaTiro < 0) return;
  const info = { cruzada: j.colCruzada, recta: 2 - j.colCruzada, tapadas: j.tapadas || [], malusTapadas: j.malusTapadas };
  const caja = nodo("div", "arco-anim");
  caja.innerHTML = svgArco(info);
  abrirArcoEnMesa().appendChild(caja);
  const marcas = caja.querySelector(".marcas");
  const pt = (t) => ({ x: t.x * ARCO_W, y: t.y * ARCO_H });
  const tiro = j.atacante === 0 && ultimoTiro && ultimoTiro.zona === j.zonaTiro ? ultimoTiro : puntoEnZona(j.zonaTiro);
  const ataja = j.atacante === 1 && ultimaAtajada && ultimaAtajada.zona === j.zonaArquero ? ultimaAtajada : puntoEnZona(j.zonaArquero);
  ultimoTiro = ultimaAtajada = null;
  const d = pt(tiro), g = pt(ataja);
  marcas.innerHTML = DIANA(d.x, d.y)
    + `<g class="guantes-anim" style="transform: translate(${ARCO_W / 2}px, ${ARCO_H * 0.55}px)">${GUANTES(0, 0)}</g>`
    + `<g class="pelota-arco" style="transform: translate(${ARCO_W / 2}px, ${ARCO_H + 40}px) scale(1.6)"><text text-anchor="middle" y="7">⚽</text></g>`;
  await esperar(120);
  const bola = marcas.querySelector(".pelota-arco"), guantes = marcas.querySelector(".guantes-anim");
  bola.style.transform = `translate(${d.x}px, ${d.y}px) scale(1)`;
  guantes.style.transform = `translate(${g.x}px, ${g.y}px)`;
  await esperar(650);
  const gol = j.resultado === "gol";
  const lejos = Math.abs((j.zonaArquero % 3) - (j.zonaTiro % 3)) === 2;
  const adivino = j.zonaArquero === j.zonaTiro ? "¡Adivinó la zona exacta: atajada segura!"
    : j.zonaArquero % 3 === j.zonaTiro % 3 ? "Adivinó el lado" : lejos ? "Se tiró al otro palo" : "Se tiró a la columna de al lado";
  caja.insertAdjacentHTML("beforeend", `<div class="arco-res ${gol ? "gol" : "ataja"}">${gol ? "¡Adentro!" : "¡La ataja!"}<small>${adivino}</small></div>`);
  // atajada: la pelota se queda donde pateo y el guante va a buscarla (aunque no haya adivinado la zona)
  if (!gol) guantes.style.transform = `translate(${d.x}px, ${d.y - 6}px)`;
  await esperar(1200);
  caja.classList.add("sale");
  await esperar(250);
  cerrarArcoEnMesa();
}

/**
 * Duelo de regate: el atacante encara en la casilla y amaga de un lado al otro; el defensor lo sigue como un espejo.
 * Si gana el atacante, el defensor se come el último amague, se va para el lado equivocado y lo pasan.
 * Si gana el defensor, le lee el amague, se cruza y le saca la pelota.
 */
async function regate(j, d, a) {
  const { atacante, pelota, defensor, encimas, defsEnDestino, libreEnDestino, px, poner, actor, cartel, R, atk, df } = a;
  const ganaAtk = j.resultado === "duelo_atk";
  const dir = j.atacante === 0 ? -1 : 1; // hacia donde ataca en la pantalla (arriba = -1)
  const c = px(d);
  const yAtk = c.y - dir * 20, yDef = c.y + dir * 13;

  // quien sale al cruce: el controlado si presiona o protege ahi; si no, el que lo venia marcando encima, o el de la casilla
  let rival = null;
  const ayudantes = [];
  if (j.defensa === "presionar" || libreEnDestino) rival = defensor;
  if (!rival && encimas.length) rival = encimas[0];
  if (!rival && defsEnDestino.length) {
    const f = defsEnDestino[0];
    const fr = f.getBoundingClientRect();
    f.style.visibility = "hidden";
    const n = f.cloneNode(true);
    n.style.visibility = "";
    rival = actor(n, { x: fr.left - R.left + fr.width / 2, y: fr.top - R.top + fr.height / 2 });
  }
  if (!rival) rival = defensor;
  encimas.forEach((n) => n !== rival && ayudantes.push(n));
  if (j.defensa === "presionar" && rival !== defensor) ayudantes.push(defensor);
  defsEnDestino.forEach((f) => f.style.visibility !== "hidden" && f.classList.add("en-duelo"));
  if (libreEnDestino && rival !== defensor) defensor.classList.add("en-duelo");

  // 1) encara: el atacante llega a la casilla y el defensor se le planta adelante
  poner(atacante, { x: c.x, y: yAtk });
  poner(pelota, { x: c.x + 9, y: yAtk + 10 });
  poner(rival, { x: c.x, y: yDef });
  ayudantes.forEach((n, k) => { poner(n, { x: c.x + 24, y: yDef - dir * (k * 8) }); n.classList.add("en-duelo"); });
  // el cartel va por detras del atacante, para no tapar la jugada
  const cartelDuelo = cartel("⚔️ Duelo", { x: c.x, y: yAtk - dir * 34 }, "choque");
  await esperar(500);

  // 2) amagues: el atacante va de un lado al otro y el defensor lo copia
  [atacante, pelota, rival].forEach((n) => n.classList.add("rapido"));
  const paso = async (xa, xd, ms, yd = yDef) => {
    poner(atacante, { x: c.x + xa, y: yAtk });
    poner(pelota, { x: c.x + xa + 9, y: yAtk + 10 });
    poner(rival, { x: c.x + xd, y: yd });
    await esperar(ms);
  };
  await paso(-16, -13, 230);
  await paso(16, 13, 230);
  await paso(-14, -12, 210);

  if (ganaAtk) {
    // último amague: el defensor se lo come y se va para la izquierda; el atacante sale por la derecha y lo deja atrás
    await paso(-18, -22, 150);
    rival.classList.add("enganado");
    const yPasa = yDef + dir * 26;
    poner(rival, { x: c.x - 30, y: yDef - dir * 2 });
    poner(atacante, { x: c.x + 14, y: yPasa });
    poner(pelota, { x: c.x + 23, y: yPasa + 10 * -dir });
    await esperar(380);
    cartel("¡Lo pasó!", { x: c.x + 14, y: yPasa + dir * 26 }, `mini-cartel ${atk}`);
  } else {
    // el defensor le lee el amague: se queda firme, se cruza y se la saca
    await paso(16, 14, 200);
    rival.classList.add("roba");
    poner(rival, { x: c.x + 8, y: (yAtk + yDef) / 2 });
    poner(pelota, { x: c.x + 18, y: (yAtk + yDef) / 2 - 12 });
    await esperar(220);
    atacante.classList.add("pierde");
    poner(atacante, { x: c.x - 12, y: yAtk - dir * 10 });
    cartel("¡Se la quita!", { x: c.x + 40, y: yDef }, `mini-cartel ${df}`);
    await esperar(300);
  }
  cartelDuelo.textContent = `¡Gana ${nombreEq(ganaAtk ? j.atacante : 1 - j.atacante)}!`;
  cartelDuelo.className = `cartel resultado ${ganaAtk ? atk : df}`;
  await esperar(900);
}

// ---------------------------------------------------------------- centros, duelo aereo y corner
/** El centro elegido en la pantalla grande (opcion), y la funcion para elegir otro desde la cancha. */
let centroSel = null, elegirCentroOpcion = null;

/** Filas de la grilla fina del area (0 = la mas cerca del arco). */
const FILAS_CENTRO = ["área chica", "punto penal", "borde del área"];

/** Lo que pasaria con un centro a esa casilla. */
function textoCentro(o) {
  let t = `Centro a ${o.zonaNombre}${o.lejos ? " (lejos: −1)" : ""}${o.costoAtk ? ` · ${textoGastoAtk(o)}` : ""}: `;
  if (o.offside) t += `🚩 el #${o.vaAtk.num} que iría a buscarlo está en offside: tiro libre para el rival.`;
  else if (!o.vaAtk) t += "no llega ningún compañero: la pelota sería del rival.";
  else {
    t += `va el #${o.vaAtk.num} (desde ${nombreZona(o.vaAtk.zona)}${mismaZona(o.vaAtk.zona, o.zona) ? ", ya está ahí: +2" : ""})`;
    t += o.vaDef ? ` contra el #${o.vaDef.num} (desde ${nombreZona(o.vaDef.zona)}${mismaZona(o.vaDef.zona, o.zona) ? ", ya está ahí: +2" : ""}): duelo aéreo el turno que viene.`
      : ": no llega ningún defensor, la recibe solo.";
    if (o.area) t += o.pelotazo ? " Pelotazo desde lejos: el arquero sale seguro a cortarlo."
      : ` Al área elegís el punto: el arquero sale ${o.saleArquero.map((x, f) => `${x}% al ${FILAS_CENTRO[f]}`).join(", ")}.`;
    t += ` Chance de quedártela: ${pct(o.prob)}%.`;
  }
  return t;
}

/**
 * Igual que la pantalla del disparo: la cancha en grande ocupa el lugar de la mesa, tocás la casilla
 * (queda la marca de donde cae, con su sombra), abajo se explica qué pasaría y se confirma con el boton.
 * A la derecha: el que centra y, cuando elegís, quién va a buscarlo contra quién.
 */
function elegirCentro(onListo) {
  const e = estado;
  const atk = e.ataca, def = atk === "Azul" ? "Rojo" : "Azul";
  const cA = atk.toLowerCase(), cD = def.toLowerCase();
  const ops = e.opciones.filter((o) => o.tipo === "centro");
  $(".centro-col").classList.add("modo-arco");
  const v = $("#vista-arco");
  v.innerHTML = `<div class="va-arco"><div class="arco-vista centro-vista">
      <div class="centro-grid" style="grid-template-columns:repeat(${COLS},1fr);grid-template-rows:repeat(${FILAS},1fr)"></div>
      <p class="ayuda-arco">Tocá la casilla adonde mandar el centro.</p>
      <button class="btn-prim btn-arco" disabled>🎯 Centrar</button></div></div>
    <aside class="va-lados"></aside>`;
  const grid = v.querySelector(".centro-grid"), pie = v.querySelector(".ayuda-arco"), btn = v.querySelector(".btn-arco");
  const lados = v.querySelector(".va-lados");
  const ponerLados = (o) => {
    lados.innerHTML = cartaDuelo(atk, e.portador, "Centra")
      + (o && o.vaAtk && !o.offside ? `<span class="va-vs">↓</span>${cartaDuelo(atk, o.vaAtk.num, "Va")}`
        + (o.vaDef ? `<span class="va-vs">vs</span>${cartaDuelo(def, o.vaDef.num, "Salta")}` : "") : "");
  };
  ponerLados(null);

  // quien esta en cada casilla (los mismos que en la cancha chica)
  const gente = new Map();
  const poner = (z, html) => { const k = z.f * COLS + z.c; gente.set(k, (gente.get(k) || "") + html); };
  const punto = (color, num, extra = "") => `<span class="cg-jug ${color}${extra}">${num ?? ""}</span>`;
  poner(e.pelota, punto(cA, e.portador, " con-pelota"));
  e.opciones.forEach((o) => { if (o.tipo === "pase" && !o.alEspacio) poner(o.zona, punto(cA, o.num)); });
  e.defensores.forEach((d) => poner(d.zona, punto(cD, d.num)));
  if (e.libre) poner(e.libre, punto(cD, e.libreNum, " controlado"));

  const celdas = [];
  for (let f = 0; f < FILAS; f++)
    for (let c = 0; c < COLS; c++) {
      const k = f * COLS + c;
      const o = ops.find((x) => x.zona.f === f && x.zona.c === c);
      const z = nodo("div", "cg-celda" + ((f === 0 || f === FILAS - 1) && (c === 1 || c === 2) ? " area" : "") + (o ? " elegible" : ""));
      z.innerHTML = `<span class="etq">${nombreZona({ f, c })}</span><div class="cg-gente">${gente.get(k) || ""}</div>`
        + (o ? `<span class="cg-prob ${o.offside ? "offside-tag" : claseProb(o.prob)}">${o.offside ? "🚩" : pct(o.prob) + "%"}</span>`
          + (o.costoAtk ? `<span class="costo-atk ${o.sinEnergia ? "sin" : ""}">−${o.costoAtk}⚡</span>` : "") : "");
      if (o) z.addEventListener("click", () => elegir(o));
      celdas[k] = z;
      grid.appendChild(z);
    }

  // centro al area: ademas de la casilla se elige el punto de la grilla fina (como en un corner)
  let puntoSel = null;
  const conPunto = (o) => o.area && o.vaAtk && !o.offside && o.saleArquero;
  function ponerPuntos(z, o) {
    const g = nodo("div", "cg-puntos");
    for (let f = 0; f < o.saleArquero.length; f++)
      for (let k = 0; k < 3; k++) {
        const sale = o.saleArquero[f];
        const p = nodo("div", "cg-punto" + (f === 0 ? " area-chica" : ""));
        p.innerHTML = `<small class="sale-arq ${sale === 0 ? "nunca" : sale >= 50 ? "mucho" : ""}">🧤${sale}%</small>`;
        p.title = `${FILAS_CENTRO[f]}: el arquero sale ${sale}%`;
        p.addEventListener("click", (ev) => {
          ev.stopPropagation();
          g.querySelectorAll(".sel").forEach((x) => x.classList.remove("sel"));
          p.classList.add("sel");
          puntoSel = { f, c: o.puntoColIzq + k };
          pie.textContent = `Al ${FILAS_CENTRO[f]}: ` + (o.pelotazo ? "pelotazo, el arquero sale seguro a cortarlo."
            : sale === 0 ? "el arquero no llega a salir." : `el arquero sale a cortarlo ${sale}% (Posicionamiento), y después Atajada contra tu Salto.`)
            + ` Chance de quedártela: ${pct(o.prob)}%.`;
          btn.disabled = false;
        });
        g.appendChild(p);
      }
    z.classList.add("con-puntos");
    z.appendChild(g);
  }

  function elegir(o) {
    centroSel = o;
    puntoSel = null;
    celdas.forEach((z) => { z.classList.remove("sel"); z.querySelector(".marca-caida")?.remove(); z.querySelector(".cg-puntos")?.remove(); z.classList.remove("con-puntos"); });
    const z = celdas[o.zona.f * COLS + o.zona.c];
    z.classList.add("sel");
    if (conPunto(o)) ponerPuntos(z, o);
    else marcaCaida(z);
    pie.textContent = textoCentro(o) + (conPunto(o) ? " 👉 Tocá el punto del área adonde va." : "");
    btn.disabled = conPunto(o);
    ponerLados(o);
    // la cancha chica tambien marca la casilla elegida
    document.querySelectorAll("#cancha .zona.centro-sel").forEach((x) => x.classList.remove("centro-sel"));
    document.querySelectorAll("#cancha .zona")[o.zona.f * COLS + o.zona.c]?.classList.add("centro-sel");
  }
  elegirCentroOpcion = elegir;
  btn.onclick = () => centroSel && (!conPunto(centroSel) || puntoSel) && onListo(centroSel, puntoSel);
  if (centroSel) elegir(ops.find((x) => x.i === centroSel.i) || centroSel);
}

/** Sombra + marca donde va a caer la pelota (en una celda de la cancha). */
function marcaCaida(z) {
  const m = nodo("div", "marca-caida");
  m.innerHTML = `<span class="sombra"></span><span class="pelota-alta">⚽</span>`;
  z.appendChild(m);
}

function renderCanchaAereo(celda, celdas) {
  const e = estado, a = e.aereo;
  const atk = e.ataca === "Azul" ? "azul" : "rojo", df = atk === "azul" ? "rojo" : "azul";
  const yoAtaco = e.rol === "ataque";
  marcaCaida(celda(a.celda));
  celda(a.celda).append(
    ficha(atk, { camiseta: a.atkNum, badge: yoAtaco ? "Vos" : "?", controlado: yoAtaco, title: `#${a.atkNum} de ${e.ataca} va a cabecear` }),
    ficha(df, { chica: true, camiseta: a.defNum, badge: yoAtaco ? "?" : "Vos", controlado: !yoAtaco, title: `#${a.defNum} va a disputarla` })
  );
  if (a.def2Num) celda(a.celda).append(ficha(df, { chica: true, camiseta: a.def2Num, badge: "M", title: `#${a.def2Num}: siguió a su marca (2 contra 1)` }));
  const elegirPase = modoAereo === "pase";
  const lista = yoAtaco ? a.companeros : a.defensores;
  a.companeros.forEach((c) => {
    const f = ficha(atk, { chica: true, camiseta: c.num, title: `#${c.num} de ${e.ataca}` });
    if (elegirPase && yoAtaco) hacerElegible(f, c);
    celda(c.zona).append(f);
  });
  a.defensores.forEach((d) => {
    const marca = d.rol === "marca";
    const f = ficha(df, { chica: true, camiseta: d.num, badge: marca ? "M" : "P",
      title: marca ? `#${d.num}: marca al que está en esa casilla` : `#${d.num}: se paró en esta casilla` });
    if (elegirPase && !yoAtaco) hacerElegible(f, d);
    celda(d.zona).append(f);
  });
  function hacerElegible(f, c) {
    f.classList.add("elegible");
    f.title = `Pase de cabeza al #${c.num} (${nombreZona(c.zona)}): ${pct(c.prob)}%${c.cubren ? `, ${c.cubren} cubriendo` : ""}`;
    f.addEventListener("click", (ev) => { ev.stopPropagation(); jugarAereo(`accion=pase&f=${c.zona.f}&c=${c.zona.c}`); });
  }
  void lista;
}

function renderCanchaCorner(celda) {
  const e = estado, cn = e.corner;
  const atk = e.ataca === "Azul" ? "azul" : "rojo", df = atk === "azul" ? "rojo" : "azul";
  celda(cn.bandera).append(ficha(atk, { pelota: true, camiseta: cn.pateador, title: `#${cn.pateador} patea el córner` }));
  cn.atacantes.forEach((a) => celda(a.c < 3 ? cn.casillaIzq : cn.casillaDer).append(ficha(atk, { chica: true, camiseta: a.num })));
  cn.defensores.forEach((d) => celda(d.c < 3 ? cn.casillaIzq : cn.casillaDer)
    .append(ficha(df, { chica: true, camiseta: d.num, controlado: d.controlado })));
}

/** Panel del duelo aereo: que hace cada uno si gana el salto. */
function renderAereo(cont) {
  const e = estado, a = e.aereo;
  const yoAtaco = e.rol === "ataque";
  const miNum = yoAtaco ? a.atkNum : a.defNum, suNum = yoAtaco ? a.defNum : a.atkNum;
  const miV = yoAtaco ? a.ventajaAtk : a.ventajaDef, suV = yoAtaco ? a.ventajaDef : a.ventajaAtk;
  const chance = yoAtaco ? a.probAtk : 1 - a.probAtk;
  const dos = a.def2Num ? ` y el #${a.def2Num}` : "";
  const cab = `<h2>🟡 Duelo aéreo en ${a.celdaNombre}</h2>
    <p class="sub">${yoAtaco ? `Tu #${miNum}${miV ? ` (+${miV})` : ""} contra el #${suNum}${dos} rival${suV ? ` (+${suV})` : ""}`
      : `Tu #${miNum}${dos}${miV ? ` (+${miV})` : ""} contra el #${suNum} rival${suV ? ` (+${suV})` : ""}`}${a.def2Num
      ? " — 2 contra 1: el que marcaba siguió a su hombre" : ""}. Salto + d10:
    chance de ganar el salto ≈ <b>${pct(chance)}%</b>. Empate = pelota libre; si ganás por 2 o menos, lo que hagas tiene −2.
    Los dos eligen en secreto qué hacer si lo ganan.</p>`;

  if (modoAereo === "pase") {
    const lista = yoAtaco ? a.companeros : a.defensores;
    cont.innerHTML = cab + `<h3 class="sub-titulo">Pase de cabeza: ¿a quién?</h3><div class="opciones"></div>
      <button class="btn-sec" id="btn-volver">← Volver</button>`;
    const ops = cont.querySelector(".opciones");
    lista.forEach((c) => {
      const b = nodo("button", "opcion");
      b.innerHTML = `<span class="n">#${c.num}</span><span><div class="titulo">Al #${c.num} en ${nombreZona(c.zona)}</div>
        <div class="det">${c.cubren ? `${c.cubren} rival${c.cubren > 1 ? "es" : ""} cubriendo` : "Sin marca"} · con Cabezazo, como un pase</div></span>
        <span class="prob ${claseProb(c.prob)}">${pct(c.prob)}%</span>`;
      b.onclick = () => enviarAereoDef(`accion=pase&f=${c.zona.f}&c=${c.zona.c}`);
      ops.appendChild(b);
    });
    if (!lista.length) ops.innerHTML = `<p class="sub">No hay ningún compañero para pasársela.</p>`;
    $("#btn-volver").onclick = () => cambiarModoAereo(null);
    return;
  }
  if (modoAereo === "rematar") {
    cont.innerHTML = cab + `<h3 class="sub-titulo">⚽ Cabezazo al arco: tocá dónde</h3>`;
    elegirEnArco({ cruzada: a.cruzada, recta: a.recta, tapadas: [] }, "tiro", (t) => {
      ultimoTiro = t;
      jugarAereo(`accion=tiro&zona=${t.zona}`);
    });
    cont.insertAdjacentHTML("beforeend", `<button class="btn-sec" id="btn-volver">← Volver</button>`);
    $("#btn-volver").onclick = () => cambiarModoAereo(null);
    return;
  }
  if (modoAereo && modoAereo.guantes) {
    // defendiendo en el area: por si cabecea al arco, a donde se tira el arquero
    cont.innerHTML = cab + `<h3 class="sub-titulo">🧤 Por si cabecea al arco: ¿adónde se tira tu arquero?</h3>`;
    elegirEnArco({ cruzada: a.cruzada, recta: a.recta, tapadas: [] }, "atajada", (t) => {
      ultimaAtajada = t;
      jugarAereo(`${modoAereo.q}&arquero=${t.zona}`);
    });
    return;
  }

  if (yoAtaco) {
    cont.innerHTML = cab + `<div class="acciones-def">
      <button class="btn-accion" id="b-pase" ${a.companeros.length ? "" : "disabled"}><b>🎯 Pase de cabeza</b><span>A un compañero, como un pase pero con Cabezazo.</span></button>
      <button class="btn-accion" id="b-tiro" ${a.puedeRematar ? "" : "disabled"}><b>⚽ Cabezazo al arco</b><span>${a.puedeRematar ? "Elegís dónde, como un tiro (Cabezazo contra Atajada)." : "Solo desde el área."}</span></button>
      <button class="btn-accion" id="b-control"><b>🦶 Control</b><span>Saltás con −2 (≈${pct(a.probAtkControl)}%), pero si ganás te quedás con la pelota y tenés +2 para moverte.</span></button>
    </div>`;
    $("#b-pase").onclick = () => cambiarModoAereo("pase");
    $("#b-tiro").onclick = () => cambiarModoAereo("rematar");
    $("#b-control").onclick = () => jugarAereo("accion=control");
  } else {
    cont.innerHTML = cab + `<div class="acciones-def">
      <button class="btn-accion" id="b-despeje"><b>🧱 Despejar</b><span>Cabezazo + d10: 9 o menos, pelota libre cerca · 10 a 13, al córner (desde el área) o lateral · 14+, despeje largo (lateral).</span></button>
      <button class="btn-accion" id="b-pase" ${a.defensores.length ? "" : "disabled"}><b>🎯 Pase de cabeza</b><span>A un compañero: si sale, la pelota es tuya.</span></button>
    </div>`;
    $("#b-despeje").onclick = () => enviarAereoDef("accion=despeje");
    $("#b-pase").onclick = () => cambiarModoAereo("pase");
  }
}

/** Si defendés y el rival puede cabecear al arco, antes de mandar tu acción ponés los guantes. */
function enviarAereoDef(q) {
  const e = estado;
  if (e.rol === "defensa" && e.aereo.puedeRematar) return cambiarModoAereo({ guantes: true, q });
  jugarAereo(q);
}

function cambiarModoAereo(m) {
  modoAereo = m;
  renderCancha();
  renderAcciones();
}

/** Panel del corner: la grilla fina del area. */
function renderCorner(cont) {
  const e = estado, cn = e.corner;
  const yoAtaco = e.rol === "ataque";
  const atk = e.ataca === "Azul" ? "azul" : "rojo", df = atk === "azul" ? "rojo" : "azul";
  const ctrl = cn.defensores.find((d) => d.controlado);
  cont.innerHTML = `<h2>🚩 Córner ${yoAtaco ? "a favor" : "en contra"}</h2>
    <p class="sub">${yoAtaco
      ? "Tocá a qué compañero se lo tirás. Si tiene un rival pegado (en un punto vecino) cuesta más: 8 solo, 11 con uno, 13 con dos. Después siempre hay duelo aéreo."
      : `Controlás al #${ctrl.num} (borde amarillo). Podés moverte un punto para pegarte a un rival, o quedarte. El que está pegado disputa el salto.`}
    Al área chica sale más el arquero (1 de cada 2).</p>
    <div class="grilla-corner ${cn.arcoArriba ? "arco-arriba" : "arco-abajo"}"></div>
    <p class="ayuda-arco" id="ayuda-corner"></p>
    <button class="btn-prim" id="btn-corner" disabled>${yoAtaco ? "🚩 Patear el córner" : "✔ Listo"}</button>
    ${yoAtaco ? "" : `<button class="btn-sec" id="btn-quedo">Me quedo donde estoy</button>`}`;
  const g = cont.querySelector(".grilla-corner");
  g.style.gridTemplateColumns = `repeat(${cn.cols}, 1fr)`;
  const ayuda = $("#ayuda-corner"), btn = $("#btn-corner");
  for (let f = 0; f < cn.filas; f++) {
    for (let c = 0; c < cn.cols; c++) {
      const p = nodo("div", "punto");
      const a = cn.atacantes.find((x) => x.f === f && x.c === c);
      const d = cn.defensores.find((x) => x.f === f && x.c === c);
      if (a) p.appendChild(ficha(atk, { chica: true, camiseta: a.num }));
      if (d) p.appendChild(ficha(df, { chica: true, camiseta: d.num, controlado: d.controlado }));
      const filaArco = cn.arcoArriba ? 0 : cn.filas - 1;
      if (f === filaArco) p.classList.add("area-chica");
      if (yoAtaco && a) {
        p.classList.add("elegible");
        p.onclick = () => {
          g.querySelectorAll(".elegido").forEach((x) => x.classList.remove("elegido"));
          p.classList.add("elegido");
          cornerElegido = a;
          ayuda.textContent = `Al #${a.num}: ${a.pegados ? `${a.pegados} rival${a.pegados > 1 ? "es" : ""} pegado${a.pegados > 1 ? "s" : ""}` : "nadie lo marca (+2 en el salto)"} → Pelota parada: necesitás ${a.umbral} (${pct(a.prob)}%)`
            + (a.areaChica ? ". Área chica: el arquero sale más." : ".");
          btn.disabled = false;
        };
      }
      if (!yoAtaco && Math.max(Math.abs(f - ctrl.f), Math.abs(c - ctrl.c)) <= 1 && !(f === ctrl.f && c === ctrl.c)) {
        p.classList.add("elegible");
        p.onclick = () => {
          g.querySelectorAll(".elegido").forEach((x) => x.classList.remove("elegido"));
          p.classList.add("elegido");
          cornerElegido = { f, c };
          const pegas = cn.atacantes.filter((x) => Math.max(Math.abs(x.f - f), Math.abs(x.c - c)) <= 1);
          ayuda.textContent = pegas.length ? `Desde ahí quedás pegado a ${pegas.map((x) => "#" + x.num).join(" y ")}.` : "Desde ahí no quedás pegado a nadie.";
          btn.disabled = false;
        };
      }
      g.appendChild(p);
    }
  }
  btn.onclick = () => cornerElegido && accion(yoAtaco ? `/api/corner?receptor=${cornerElegido.k}` : `/api/corner?f=${cornerElegido.f}&c=${cornerElegido.c}`);
  if (!yoAtaco) $("#btn-quedo").onclick = () => accion("/api/corner");
}

/** Pelota por el aire de `a` a `b` (px de la capa), lenta y con su sombra en el piso. */
function vueloAereo(capa, a, b, ms = 1100) {
  const sombra = nodo("div", "sombra-anim");
  const bola = nodo("div", "pelota-anim aerea", "⚽");
  capa.append(sombra, bola);
  const alto = Math.min(110, 40 + Math.hypot(b.x - a.x, b.y - a.y) * 0.35);
  return new Promise((listo) => {
    const t0 = performance.now();
    const paso = (now) => {
      const t = Math.min(1, (now - t0) / ms);
      const x = a.x + (b.x - a.x) * t, y = a.y + (b.y - a.y) * t, h = Math.sin(Math.PI * t) * alto;
      sombra.style.left = `${x}px`; sombra.style.top = `${y + 8}px`;
      sombra.style.transform = `translate(-50%, -50%) scale(${1 - 0.45 * Math.sin(Math.PI * t)})`;
      bola.style.left = `${x}px`; bola.style.top = `${y - h}px`;
      bola.style.transform = `translate(-50%, -50%) scale(${1 + 0.5 * Math.sin(Math.PI * t)})`;
      if (t < 1) requestAnimationFrame(paso);
      else { sombra.remove(); listo(bola); }
    };
    requestAnimationFrame(paso);
  });
}

/** Animacion de un centro (fase normal), de un duelo aereo resuelto o de un corner pateado. */
async function animarAereo(j) {
  const cancha = $("#cancha");
  const R = cancha.getBoundingClientRect();
  const W = R.width / COLS, H = R.height / FILAS;
  const px = (z, dx = 0, dy = 0) => ({ x: (z.c + 0.5) * W + dx, y: (z.f + 0.5) * H + dy });
  const atk = colorEq(j.atacante), df = colorEq(1 - j.atacante);
  cancha.classList.add("animando");
  const capa = nodo("div", "capa-anim");
  cancha.appendChild(capa);
  const poner = (n, p) => { n.style.left = `${p.x}px`; n.style.top = `${p.y}px`; };
  const actor = (n, p) => { n.classList.add("actor"); capa.appendChild(n); poner(n, p); return n; };
  const cartel = (txt, p, clase = "") => { const c = nodo("div", `cartel ${clase}`, txt); capa.appendChild(c); poner(c, p); return c; };
  const d = j.destino || j.desde;
  const marca = actor(nodo("div", "marca-anim"), px(d));
  const arcoY = j.atacante === 0 ? -6 : R.height + 6;
  const arquero = () => actor(ficha(df, { chica: true, camiseta: 1 }), { x: R.width / 2, y: arcoY });
  // centro con el controlado saliendo a presionar: el centro sale antes de que llegue
  if (j.tarde && j.fase !== "aereo" && j.fase !== "corner") cartel("✋ Sale a presionar… ⏱ llega tarde", px(j.desde, 0, -34), "mini-cartel libre");

  if (j.fase === "aereo") {
    // los dos saltan en la casilla
    marca.remove();
    const c = px(j.desde);
    const fa = actor(ficha(atk, { camiseta: j.aereoAtkNum }), { x: c.x - 14, y: c.y + 8 });
    const fd = actor(ficha(df, { chica: true, camiseta: j.aereoDefNum }), { x: c.x + 14, y: c.y + 8 });
    const fd2 = j.aereoDef2Num ? actor(ficha(df, { chica: true, camiseta: j.aereoDef2Num }), { x: c.x + 30, y: c.y + 14 }) : null;
    const bola = actor(nodo("div", "pelota-anim aerea", "⚽"), { x: c.x, y: c.y - 40 });
    await esperar(250);
    fa.classList.add("salta");
    fd.classList.add("salta");
    if (fd2) fd2.classList.add("salta");
    const cd = cartel("⬆ ¡Saltan!", { x: c.x, y: c.y - 62 }, "choque");
    await esperar(650);
    if (j.aereoGana < 0) {
      cd.textContent = "Empate: pelota libre";
      cd.className = "cartel libre";
      bola.classList.add("suelta");
      poner(bola, { x: c.x, y: c.y + 4 });
      await esperar(700);
      if (j.libreGana >= 0) cartel(`La agarra ${nombreEq(j.libreGana)}`, { x: c.x, y: c.y + 34 }, `resultado ${colorEq(j.libreGana)}`);
      await esperar(900);
    } else {
      const ganaAtk = j.aereoGana === j.atacante;
      const gan = ganaAtk ? fa : fd;
      gan.classList.add("gana-salto");
      (ganaAtk ? fd : fa).classList.add("pierde");
      cd.textContent = `¡La gana ${nombreEq(j.aereoGana)}!${j.desventaja ? " (por poco: −2)" : ""}`;
      cd.className = `cartel resultado ${colorEq(j.aereoGana)}`;
      poner(bola, { x: (ganaAtk ? c.x - 14 : c.x + 14), y: c.y - 14 });
      await esperar(700);
      bola.remove();
      const r = j.resultado;
      if (r === "gol" || r === "atajada" || r === "rebote") {
        await tiroDeFrente(j, capa, R);
        cartel(r === "gol" ? "¡GOOOL de cabeza!" : r === "atajada" ? "Se queda con la pelota" : "Rebote",
          { x: R.width / 2, y: j.atacante === 0 ? 40 : R.height - 40 }, r === "gol" ? "gol" : "libre");
        await esperar(900);
      } else if (r === "control") {
        cartel("🦶 La controla (+2 para moverse)", { x: c.x, y: c.y + 38 }, `resultado ${atk}`);
        await esperar(1000);
      } else if (j.destino) {
        const textos = {
          pase_ok: "✔ Pase de cabeza", pase_cortado: "¡Cortado!", pase_libre: "Pelota libre",
          def_pase_ok: "✔ Se la pasa un compañero", def_pase_cortado: "¡La corta el que ataca!", def_pase_libre: "Pelota libre",
          despeje_corto: "Despeje corto: pelota libre", corner: "🚩 ¡Al córner!", lateral: "↔ Lateral",
        };
        await vueloAereo(capa, { x: c.x, y: c.y - 14 }, px(j.destino), r === "corner" || r === "lateral" ? 900 : 1000).then((b) => b.remove());
        cartel(textos[r] || r, px(j.destino, 0, -30), r.includes("libre") || r === "despeje_corto" ? "libre" : "resultado " + (r.startsWith("def") || r === "pase_cortado" ? df : atk));
        await esperar(700);
        if (j.libreGana >= 0) {
          cartel(`La agarra ${nombreEq(j.libreGana)}`, px(j.destino, 0, 26), `resultado ${colorEq(j.libreGana)}`);
          await esperar(800);
        }
      }
    }
  } else {
    // centro o corner: la pelota viaja por el aire hasta la marca; van el atacante y el defensor
    const desde = px(j.desde);
    let fa = null, fd = null;
    if (j.aereoAtkDesde) fa = actor(ficha(atk, { chica: true, camiseta: j.aereoAtkNum }), px(j.aereoAtkDesde, -8));
    if (j.aereoDefDesde) fd = actor(ficha(df, { chica: true, camiseta: j.aereoDefNum }), px(j.aereoDefDesde, 8));
    // el que marcaba al receptor lo sigue (2 contra 1)
    const fd2 = j.aereoDef2Desde ? actor(ficha(df, { chica: true, camiseta: j.aereoDef2Num, controlado: true }), px(j.aereoDef2Desde, 14, 10)) : null;
    if (j.fase === "corner") cartel(`🚩 Córner al #${j.aereoAtkNum}`, { x: desde.x, y: desde.y + (j.atacante === 0 ? 30 : -30) }, `mini-cartel ${atk}`);
    if (j.resultado === "offside") {
      if (fa) poner(fa, px(d, -10));
      cartel("🚩 ¡Fuera de juego!", px(d, 0, -34), "libre");
      await vueloAereo(capa, desde, px(d), 1000).then((b) => b.remove());
      cartel(`Tiro libre ${nombreEq(1 - j.atacante)}`, px(d, 0, 30), `resultado ${df}`);
      await esperar(900);
    } else {
      const vuelo = vueloAereo(capa, desde, px(d), 1200);
      await esperar(300);
      if (fa) poner(fa, px(d, -12, 6));
      if (fd) poner(fd, px(d, 12, 6));
      if (fd2) {
        poner(fd2, px(d, 24, 14));
        cartel("Lo sigue: 2 contra 1", px(d, 0, 40), `mini-cartel ${df}`);
      }
      let gk = null;
      if (j.arqueroSale) { gk = arquero(); await esperar(100); poner(gk, px(d, 0, -8)); }
      const bola = await vuelo;
      const r = j.resultado;
      if (r === "centro_malo" || r === "corner_malo") {
        bola.classList.add("suelta");
        cartel("Sale mal: pelota libre", px(d, 0, -34), "libre");
        await esperar(700);
        if (j.libreGana >= 0) cartel(`La agarra ${nombreEq(j.libreGana)}`, px(d, 0, 30), `resultado ${colorEq(j.libreGana)}`);
      } else if (r === "centro_nadie") {
        cartel(`No llega ningún compañero: es de ${nombreEq(1 - j.atacante)}`, px(d, 0, -34), `resultado ${df}`);
      } else if (j.arqueroGana) {
        poner(bola, px(d, 4, -12));
        cartel("🧤 ¡La agarra el arquero!", px(d, 0, -40), `resultado ${df}`);
      } else if (r === "centro_ok") {
        cartel("✔ La recibe solo", px(d, 0, -34), `resultado ${atk}`);
      } else {
        if (gk) cartel("El arquero no llega", px(d, 0, 34), "mini-cartel libre");
        poner(bola, px(d, 0, -36));
        cartel("⬆ ¡Duelo aéreo! (próximo turno)", px(d, 0, -60), "choque");
      }
      await esperar(1100);
    }
  }
  await esperar(150);
  capa.remove();
  cancha.classList.remove("animando");
}

// ---------------------------------------------------------------- eventos y tiradas
function htmlLado(l, gana) {
  const color = l.equipo === 0 ? "azul" : l.equipo === 1 ? "rojo" : "neutro";
  if (l.dado < 0) {
    return `<div class="lado ${color}"><div class="l-nombre">${esc(l.nombre)}</div>
      <div class="l-stat">${esc(l.stat)}</div><div class="l-calc">necesita <b>${l.total}</b></div></div>`;
  }
  let calc = `🎲${l.dado}`;
  if (l.bono) calc += ` + ${l.bono}`;
  if (l.extra > 0) calc += ` + ${l.extra} <small>${esc(l.extraTxt)}</small>`;
  if (l.extra < 0) calc += ` − ${-l.extra} <small>${esc(l.extraTxt)}</small>`;
  return `<div class="lado ${color} ${gana ? "gana" : ""}"><div class="l-nombre">${esc(l.nombre)}</div>
    <div class="l-stat">${esc(l.stat)}</div><div class="l-calc">${calc} = <b>${l.total}</b></div></div>`;
}

function htmlTirada(t) {
  const neutroB = t.b.dado < 0;
  return `<div class="tirada">
    <div class="t-titulo">${esc(t.titulo)}</div>
    <div class="t-lados">${htmlLado(t.a, t.ganaA)}<div class="vs">vs</div>${htmlLado(t.b, !t.ganaA && !neutroB)}</div>
    <div class="t-res ${t.ganaA ? "res-a" : "res-b"}">${esc(t.resultado)}</div>
  </div>`;
}

function renderEventos(eventos) {
  const ul = $("#eventos");
  ul.innerHTML = "";
  eventos.forEach((ev, k) => {
    const li = document.createElement("li");
    li.className = ev.tipo + (ev.tirada ? " con-tirada" : "");
    li.style.animationDelay = `${k * 140}ms`;
    li.innerHTML = ev.tirada ? htmlTirada(ev.tirada) : esc(ev.texto);
    ul.appendChild(li);
  });
}

function renderHistorial() {
  const h = $("#historial");
  if (!historial.length) {
    h.innerHTML = '<span class="h-turno">Vacío</span>';
    return;
  }
  h.innerHTML = historial
    .map((t) => `<div><div class="h-turno"><b>Turno ${t.turno}</b></div><ul>${t.eventos
      .map((ev) => `<li class="h-${ev.tipo}">${esc(ev.texto)}</li>`).join("")}</ul></div>`)
    .join("");
}

function renderResumen() {
  const filas = estado.resumen || [];
  $("#resumen").innerHTML = `<table class="resumen">
    <thead><tr><th class="t-azul">Azul</th><th></th><th class="t-rojo">Rojo</th></tr></thead>
    <tbody>${filas.map((r) => `<tr><td class="${r.azul > r.rojo ? "mejor" : ""}">${r.azul}</td><td>${esc(r.nombre)}</td><td class="${r.rojo > r.azul ? "mejor" : ""}">${r.rojo}</td></tr>`).join("")}</tbody>
  </table>`;
}

function avisos(eventos) {
  if (eventos.some((ev) => ev.tipo === "gol")) {
    const deAzul = eventos.some((ev) => ev.tipo === "gol" && ev.texto.includes("de Azul"));
    toast(deAzul ? "¡GOOOL!" : "Gol de Rojo");
    const g = $("#goles");
    g.classList.remove("flash");
    void g.offsetWidth;
    g.classList.add("flash");
  } else if (eventos.some((ev) => ev.texto.startsWith("Cambio de posesión"))) {
    toast(estado.rol === "ataque" ? "¡Recuperaste la pelota!" : "Perdiste la pelota", "cambio");
  }
}

let toastTimer;
function toast(txt, clase = "") {
  const t = $("#toast");
  t.textContent = txt;
  t.className = `toast visible ${clase}`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (t.className = `toast ${clase}`), txt.length > 30 ? 5000 : 1600);
}

// ---------------------------------------------------------------- menu y plantilla
/*
 * Antes del partido: un menu con Jugar y Plantilla (en el roguelike va a ser otra cosa).
 * En la plantilla se pone el arquero (solo arqueros, en el arco) y los 6 de campo, cada uno en una casilla de la cancha.
 * El motor los hace aparecer mas seguido en su casilla, un poco menos en las vecinas y menos por cada fila mas lejos.
 * La plantilla se guarda en el navegador (localStorage) y se manda al servidor al empezar cada partido.
 */
const CLAVE_PLANTILLA = "futbol.plantilla";
/** Lo que manda /api/plantilla: jugadores (id, arquero), la plantilla por defecto y los pesos del motor. */
let infoPlantilla = null;
/** { arquero: id | null, campo: { "f,c": id }, capitan: id | null, pateador: id | null } */
let plantilla = null;
/** Carta elegida con un toque (para moverla tocando el destino): { id } o null. */
let plElegida = null;
/** Rol elegido con un toque ("capitan" o "pateador"): el proximo jugador que se toque lo recibe. */
let plRol = null;
/** Los dos roles que se asignan abajo del arco. */
const ROLES = {
  capitan: { logo: "capitan", nombre: "Capitán", nadie: "nadie: lo elige el juego" },
  pateador: { logo: "pateador", nombre: "Córners y tiros libres", nadie: "nadie: patea el más cercano" },
};
/** Club y pais de cada jugador (data/jugadores.txt), y data/equipo.txt / data/paises.txt para las sinergias. */
let CLUB_DE = {}, PAIS_DE = {}, CLUBES = [], PAISES = [];

const esArquero = (id) => !!(infoPlantilla && infoPlantilla.jugadores.some((j) => j.id === id && j.arquero));
const existe = (id) => !!(infoPlantilla && infoPlantilla.jugadores.some((j) => j.id === id));
const enCampo = () => Object.entries(plantilla.campo).map(([k, id]) => { const [f, c] = k.split(",").map(Number); return { id, f, c }; });

/** Los de campo en orden de camiseta (2..7): de atras para adelante, y de izquierda a derecha. */
function titularesOrdenados() {
  return enCampo().sort((a, b) => b.f - a.f || a.c - b.c);
}
const camisetaDe = (id) => titularesOrdenados().findIndex((t) => t.id === id) + 2;
const plantillaCompleta = () => !!plantilla && !!plantilla.arquero && enCampo().length === 6;

async function cargarPlantilla() {
  try {
    const r = await fetch("/api/plantilla", { cache: "no-store" });
    if (!r.ok) throw new Error(`plantilla: ${r.status}`);
    infoPlantilla = await r.json();
  } catch (err) {
    console.warn("No se pudo cargar la plantilla:", err);
    return;
  }
  const porDefecto = { arquero: infoPlantilla.arquero || null, campo: {}, capitan: infoPlantilla.capitan || null, pateador: infoPlantilla.pateador || null };
  for (const t of infoPlantilla.titulares) porDefecto.campo[`${t.f},${t.c}`] = t.id;
  plantilla = porDefecto;
  try {
    const g = JSON.parse(localStorage.getItem(CLAVE_PLANTILLA) || "null");
    // la guardada vale si sus jugadores siguen existiendo y cada uno esta donde puede ir
    const ok = g && g.campo && (!g.arquero || esArquero(g.arquero))
      && Object.entries(g.campo).every(([k, id]) => existe(id) && !esArquero(id) && /^\d+,\d+$/.test(k))
      && new Set(Object.values(g.campo)).size === Object.keys(g.campo).length;
    if (ok) plantilla = { arquero: g.arquero || null, campo: { ...g.campo }, capitan: g.capitan || null, pateador: g.pateador || null };
  } catch { /* guardada rota: queda la de data/planteles.txt */ }
  limpiarRoles();
  await cargarSinergias();
  if (!$("#pantalla-plantilla").hidden) renderPlantilla();
}

function guardarPlantilla() {
  limpiarRoles();
  if (modoRun) return guardarPlantillaRun();
  localStorage.setItem(CLAVE_PLANTILLA, JSON.stringify(plantilla));
}

/** Empieza un partido con la plantilla (si no esta completa, va a la pantalla de plantilla). */
function jugar() {
  if (plantilla && !plantillaCompleta()) {
    toast("La plantilla está incompleta: hace falta un arquero y 6 de campo.", "cambio");
    mostrarPantalla("plantilla");
    return;
  }
  $("#modal").hidden = true;
  mostrarPantalla(null);
  let ruta = "/api/nuevo";
  if (plantilla) {
    const j = titularesOrdenados().map((t) => `${t.id}.${t.f}.${t.c}`).join(",");
    ruta += `?arquero=${encodeURIComponent(plantilla.arquero)}&j=${encodeURIComponent(j)}`;
    if (plantilla.capitan) ruta += `&capitan=${encodeURIComponent(plantilla.capitan)}`;
    if (plantilla.pateador) ruta += `&pateador=${encodeURIComponent(plantilla.pateador)}`;
  }
  accion(ruta);
}

/** "menu", "plantilla" o null (el partido). */
function mostrarPantalla(cual) {
  for (const p of ["menu", "plantilla", "partidas", "directiva", "run", "fichaje", "equipacion"]) $(`#pantalla-${p}`).hidden = cual !== p;
  if (cual === "menu") { $("#menu-principal").hidden = false; $("#menu-probar").hidden = true; }
  // al salir de la plantilla de la partida, vuelve la de Probar
  if (cual !== "plantilla" && modoRun) salirPlantillaRun();
  plElegida = null;
  plRol = null;
  if (cual === "plantilla") renderPlantilla();
}

/** Si el que tenia la cinta o el banderin salio de la plantilla (o el pateador fue al arco), queda libre. */
function limpiarRoles() {
  if (!plantilla) return;
  const enLaPlantilla = new Set([plantilla.arquero, ...Object.values(plantilla.campo)]);
  if (plantilla.capitan && !enLaPlantilla.has(plantilla.capitan)) plantilla.capitan = null;
  if (plantilla.pateador && (!enLaPlantilla.has(plantilla.pateador) || esArquero(plantilla.pateador))) plantilla.pateador = null;
}

/** Le da el rol al jugador (si ya lo tenia, se lo saca). Devuelve si se pudo. */
function asignarRol(rol, id) {
  if (lugarDe(id) === "banco") return toast("Primero ponelo en la plantilla.", "cambio"), false;
  if (rol === "pateador" && esArquero(id)) return toast("Los córners los patea uno de campo.", "cambio"), false;
  plantilla[rol] = plantilla[rol] === id ? null : id;
  return true;
}

/** Donde esta el jugador: "arco", "f,c" o "banco". */
function lugarDe(id) {
  if (plantilla.arquero === id) return "arco";
  const k = Object.keys(plantilla.campo).find((x) => plantilla.campo[x] === id);
  return k || "banco";
}

/** Saca al jugador de donde este (queda en el banco). */
function sacar(id) {
  if (plantilla.arquero === id) plantilla.arquero = null;
  for (const k of Object.keys(plantilla.campo)) if (plantilla.campo[k] === id) delete plantilla.campo[k];
}

/** Pone a `id` en `destino` ("arco", "f,c" o "banco"); si ahi habia otro, cambian de lugar. Devuelve si se pudo. */
function moverJugador(id, destino) {
  const origen = lugarDe(id);
  if (origen === destino) return true;
  if (destino === "banco") {
    sacar(id);
    return true;
  }
  if (destino === "arco") {
    if (!esArquero(id)) return toast("Al arco solo puede ir un arquero.", "cambio"), false;
    sacar(id);
    plantilla.arquero = id; // el que estaba vuelve al banco (un arquero no puede ir a la cancha)
    return true;
  }
  if (esArquero(id)) return toast("Un arquero solo puede ir al arco.", "cambio"), false;
  const ocupante = plantilla.campo[destino];
  if (!ocupante && origen === "banco" && enCampo().length >= 6) {
    return toast("Ya hay 6 en la cancha: soltalo encima de uno para cambiarlos, o sacá a alguno.", "cambio"), false;
  }
  sacar(id);
  plantilla.campo[destino] = id;
  if (ocupante && origen !== "banco") plantilla.campo[origen] = ocupante; // cambian de casilla
  return true;
}

/** Cuanto aparece el que juega en p en la casilla z: 1 en la suya, menos cuanto mas lejos (lo mismo que el motor). */
function pesoPuesto(p, z) {
  const pf = infoPlantilla.pesoFila, pc = infoPlantilla.pesoColumna;
  return Math.pow(pf, Math.abs(p.f - z.f)) * Math.pow(pc, Math.abs(p.c - z.c));
}

/** La cara del jugador (si hay encuadre), si no la camiseta. */
function htmlFichaPl(id, num) {
  const cara = ENCUADRE[id] ? `<span class="cara" style="${estiloCara(id, 1.4, 0.04, 0.95)}"></span>` : "";
  return `<div class="ficha azul ${cara ? "con-cara" : ""}">${cara}<span class="camiseta">${num}</span></div>`;
}

function htmlNombrePl(id) {
  const st = STATS[id] || [];
  const media = st.length ? Math.round(st.reduce((a, x) => a + x.valor, 0) / st.length) : null;
  return `<span class="pl-nombre">${esc(NOMBRES[id] || id)}</span>` + (media != null ? `<span class="pl-media">${media}</span>` : "");
}

function renderPlantilla() {
  const cancha = $("#pl-cancha"), arco = $("#pl-arco"), banco = $("#pl-banco");
  if (!plantilla) {
    cancha.innerHTML = "";
    banco.innerHTML = `<p class="vacio">Cargando jugadores…</p>`;
    return;
  }
  cancha.innerHTML = "";
  for (let f = 0; f < FILAS; f++) {
    for (let c = 0; c < COLS; c++) {
      const z = document.createElement("div");
      z.className = "zona pl-zona" + ((f === 0 || f === FILAS - 1) && (c === 1 || c === 2) ? " area" : "");
      z.dataset.slot = `${f},${c}`;
      z.innerHTML = `<span class="etq">${nombreZona({ f, c })}</span><span class="pl-calor"></span>`;
      const id = plantilla.campo[`${f},${c}`];
      if (id) z.appendChild(fichaArrastrable(id, camisetaDe(id), { f, c }));
      cancha.appendChild(z);
    }
  }
  const linea = document.createElement("div");
  linea.className = "linea-media";
  cancha.appendChild(linea);

  arco.innerHTML = `<span class="pl-arco-etq"><img src="/visual/habilidades/arquero.svg" alt=""> Arquero</span>`;
  if (plantilla.arquero) arco.appendChild(fichaArrastrable(plantilla.arquero, 1, null));
  else arco.insertAdjacentHTML("beforeend", `<span class="pl-vacio">soltá un arquero acá</span>`);

  // suplentes: primero los arqueros, despues los de campo
  const usados = new Set([plantilla.arquero, ...Object.values(plantilla.campo)]);
  // en la partida solo estan las cartas de tu mazo
  const suplentes = infoPlantilla.jugadores.filter((j) => !usados.has(j.id) && (!modoRun || runEstado.mazo.some((m) => m.id === j.id))).sort((a, b) => b.arquero - a.arquero || a.id.localeCompare(b.id));
  banco.innerHTML = suplentes.length ? "" : `<p class="vacio">No quedan suplentes.</p>`;
  for (const j of suplentes) {
    const d = document.createElement("div");
    d.className = "pcard azul en-cancha pl-carta" + (plElegida === j.id ? " elegida" : "");
    d.dataset.id = j.id;
    datosHab(d, j.id);
    d.innerHTML = htmlCartaImg(j.id, "?");
    banco.appendChild(d);
  }

  const n = enCampo().length;
  $("#pl-cuenta").textContent = `${plantilla.arquero ? "1" : "0"}/1 arquero · ${n}/6 de campo`;
  $("#pl-cuenta").classList.toggle("incompleta", !plantillaCompleta());
  $("#pl-jugar").disabled = !plantillaCompleta();
  renderRoles();
  renderSinergias();
  marcarDestinos();
}

/** Abajo del arco: la cinta y el banderin, con quien los tiene. Se arrastran (o se tocan) hasta un jugador. */
function renderRoles() {
  const cont = $("#pl-roles");
  cont.innerHTML = "";
  for (const [rol, r] of Object.entries(ROLES)) {
    const quien = plantilla[rol];
    const d = document.createElement("div");
    d.className = "pl-rol" + (plRol === rol ? " elegida" : "");
    d.dataset.rol = rol;
    d.title = quien ? `${r.nombre}: ${NOMBRES[quien] || quien}. Arrastralo a otro para cambiarlo, o tocá al que lo tiene para sacárselo.` : `${r.nombre}: arrastralo a un jugador`;
    // la cinta solo hace algo si el que la lleva tiene habilidad de capitan (columna capitan de jugadores.txt)
    const sinHab = rol === "capitan" && quien && !(LOGOS_HAB[quien] || []).includes("capitan") ? " · sin habilidad" : "";
    d.innerHTML = `<img src="/visual/habilidades/${r.logo}.svg" alt="" draggable="false"><span><b>${r.nombre}</b><small>${quien ? esc(NOMBRES[quien] || quien) + sinHab : r.nadie}</small></span>`;
    cont.appendChild(d);
  }
}

/** Lee el club y el pais de cada jugador, los clubes (data/equipo.txt, sin cabecera) y los paises (data/paises.txt). */
async function cargarSinergias() {
  const leer = async (archivo) => {
    const r = await fetch(`/data/${archivo}`, { cache: "no-store" });
    if (!r.ok) return [];
    return (await r.text()).split(/\r?\n/).map((l) => l.trim()).filter(Boolean).map((l) => l.split(",").map((c) => c.trim()));
  };
  try {
    const [jug, eq, pa] = await Promise.all([leer("jugadores.txt"), leer("equipo.txt"), leer("paises.txt")]);
    const cab = (jug.shift() || []).map((c) => c.toLowerCase());
    const iEq = cab.indexOf("equipo"), iPais = cab.indexOf("pais");
    const valido = (v) => v && v.toLowerCase() !== "none";
    for (const f of jug) {
      if (iEq >= 0 && valido(f[iEq])) CLUB_DE[f[0]] = f[iEq].toLowerCase();
      if (iPais >= 0 && valido(f[iPais])) PAIS_DE[f[0]] = f[iPais].toLowerCase();
    }
    // columnas 4 en adelante (opcionales): lo que suma el club en cada escalon, en tirada ("0.5,1,1.5") -> puntos de stat
    CLUBES = eq.filter((f) => /^\d+$/.test(f[0])).map((f) => ({
      id: f[0], nombre: f[1] || f[0], stat: (f[2] || "").toLowerCase(),
      bonos: f.slice(3).filter((x) => /^\d+(\.\d+)?$/.test(x)).map((x) => Math.round(parseFloat(x) * 10)),
    }));
    if (pa.length && !/^\d+$/.test(pa[0][0])) pa.shift(); // cabecera
    PAISES = pa.map((f) => ({ id: f[0], clave: (f[1] || "").toLowerCase(), nombre: f[2] || f[1] || f[0], stat: (f[3] || "").toLowerCase() }));
  } catch (err) {
    console.warn("No se pudieron cargar las sinergias:", err);
  }
}

/**
 * A la derecha: cuantos de la plantilla (arquero incluido) son del mismo club o del mismo pais.
 * Los clubes de data/equipo.txt suman a una stat desde 3 (escalones de Reglas.sinergia); los paises todavia no suman.
 */
function renderSinergias() {
  const cont = $("#pl-sinergias");
  if (!cont || !plantilla) return;
  const ids = [plantilla.arquero, ...Object.values(plantilla.campo)].filter(Boolean);
  const escalones = (infoPlantilla && infoPlantilla.sinergia) || [];
  const agrupar = (de, buscar) => {
    const g = new Map();
    for (const id of ids) {
      const v = de[id];
      if (!v) continue;
      const info = buscar(v);
      const k = info ? info.id : v;
      if (!g.has(k)) g.set(k, { info, clave: v, jugadores: [] });
      g.get(k).jugadores.push(id);
    }
    return [...g.values()].sort((a, b) => b.jugadores.length - a.jugadores.length);
  };
  const clubes = agrupar(CLUB_DE, (v) => CLUBES.find((c) => c.id === v || c.nombre.toLowerCase() === v));
  const paises = agrupar(PAIS_DE, (v) => PAISES.find((p) => p.id === v || p.clave === v || p.nombre.toLowerCase() === v));
  const nombres = (g) => g.jugadores.map((id) => NOMBRES[id] || id).join(", ");
  const decimal = (b) => String(b / 10).replace(".", ",");
  const fila = (g, img, nombre, detalle, activa) => `<li class="pl-sin${activa ? " activa" : ""}" title="${esc(nombres(g))}">
      <span class="pl-sin-logo">${img ? `<img src="${img}" alt="" onerror="this.remove()">` : ""}</span>
      <span class="pl-sin-txt"><b>${esc(nombre)}</b><small>${detalle}</small></span>
      <span class="pl-sin-n">${g.jugadores.length}</span></li>`;
  // clubes y paises suman igual: desde 3 del mismo grupo, a la stat que dice equipo.txt / paises.txt
  // (un club puede tener sus propios bonos por escalon en equipo.txt)
  const htmlGrupo = (g, img, nombre, stat, archivo, propios = []) => {
    const n = g.jugadores.length;
    if (!stat) return fila(g, img, nombre, `no suma (no está en ${archivo})`, false);
    const esc_ = escalones.map((e, k) => ({ desde: e.desde, bono: propios[k] != null ? propios[k] : e.bono }));
    let bono = 0;
    for (const e of esc_) if (n >= e.desde) bono = e.bono;
    const prox = esc_.find((e) => e.desde > n);
    // lo que suma ahora y cuantos faltan para el proximo escalon
    stat = stat.replace(/_/g, " "); // "pelota_parada" -> "pelota parada"
    const falta = prox ? `faltan ${prox.desde - n} para +${decimal(prox.bono)} ${esc(stat)}` : "";
    const detalle = bono ? `+${decimal(bono)} ${esc(stat)}` + (falta ? ` · ${falta}` : " (máximo)") : falta;
    return fila(g, img, nombre, detalle, bono > 0);
  };
  const htmlClubes = clubes.map((g) => {
    const c = g.info;
    const img = /^\d+$/.test(c ? c.id : g.clave) ? `/visual/equipos/${c ? c.id : g.clave}.png` : "";
    return htmlGrupo(g, img, capitalizar(c ? c.nombre : g.clave), c && c.stat, "equipo.txt", c ? c.bonos : []);
  }).join("");
  const htmlPaises = paises.map((g) => {
    const p = g.info;
    const img = p ? `/visual/banderas/${p.id}.png` : /^\d+$/.test(g.clave) ? `/visual/banderas/${g.clave}.png` : "";
    return htmlGrupo(g, img, p ? p.nombre : capitalizar(g.clave), p && p.stat, "paises.txt");
  }).join("");
  cont.innerHTML = `<h4>Clubes</h4><ul>${htmlClubes || `<li class="vacio">Ninguno.</li>`}</ul>`
    + `<h4>Países</h4><ul>${htmlPaises || `<li class="vacio">Ninguno.</li>`}</ul>`
    + htmlCapitanPl();
}

/**
 * El capitan: el que lleva la cinta o, si no se la diste a nadie, el que elige el juego
 * (el arquero si tiene habilidad de capitan, si no el de menor camiseta que la tenga). Si tiene habilidad, su descripcion.
 */
function htmlCapitanPl() {
  let id = plantilla.capitan, elegido = !!id;
  if (!id) {
    const orden = [plantilla.arquero, ...titularesOrdenados().map((t) => t.id)].filter(Boolean);
    id = orden.find((x) => CAPITAN_ID[x]);
  }
  if (!id) return `<h4>Capitán</h4><p class="pl-cap-nada">Nadie de la plantilla tiene habilidad de capitán.</p>`;
  const nombre = esc(NOMBRES[id] || id);
  const hab = CAPITAN_ID[id] && CAPITANES[claveHab(CAPITANES, CAPITAN_ID[id])];
  if (!hab) return `<h4>Capitán</h4><p class="pl-cap-nada">${nombre} lleva la cinta, pero no tiene habilidad de capitán.</p>`;
  return `<h4>Capitán</h4><div class="pl-cap">
      <img src="${srcSimbolo("capitan", id)}" alt="">
      <div><b>${esc(hab.nombre)}</b><small>${nombre}${elegido ? "" : " (lo elige el juego)"}</small>
      ${hab.descripcion ? `<p>${esc(hab.descripcion)}</p>` : ""}</div></div>`;
}

/** Un jugador puesto (en la cancha o el arco): su cara, camiseta y nombre. `p` = su casilla (para el mapa de calor). */
function fichaArrastrable(id, num, p) {
  const d = document.createElement("div");
  d.className = "pl-ficha" + (plElegida === id ? " elegida" : "");
  d.dataset.id = id;
  datosHab(d, id);
  d.innerHTML = htmlFichaPl(id, num) + htmlNombrePl(id);
  // la cinta y el banderin, pegados a su ficha
  const roles = Object.entries(ROLES).filter(([rol]) => plantilla[rol] === id)
    .map(([rol, r]) => `<img class="pl-rol-badge ${rol}" src="/visual/habilidades/${r.logo}.svg" alt="" title="${r.nombre}" draggable="false">`).join("");
  if (roles) d.insertAdjacentHTML("beforeend", `<span class="pl-rol-badges">${roles}</span>`);
  if (p) {
    d.addEventListener("pointerenter", () => mostrarCalor(p));
    d.addEventListener("pointerleave", () => mostrarCalor(null));
  }
  return d;
}

/** Pinta la cancha segun cuanto aparece ahi el que juega en p (null = borra). */
function mostrarCalor(p) {
  for (const z of document.querySelectorAll("#pl-cancha .pl-zona")) {
    const [f, c] = z.dataset.slot.split(",").map(Number);
    const calor = z.querySelector(".pl-calor");
    if (!p || arrastre) { calor.style.opacity = 0; calor.textContent = ""; continue; }
    const w = pesoPuesto(p, { f, c });
    calor.style.opacity = Math.max(0.05, w).toFixed(2);
  }
}

/** Con una carta elegida, resalta a donde puede ir. */
function marcarDestinos() {
  const id = plElegida || (arrastre && arrastre.id);
  for (const el of document.querySelectorAll("#pantalla-plantilla [data-slot]")) {
    const s = el.dataset.slot;
    const ok = id && (s === "banco" || (s === "arco") === esArquero(id));
    el.classList.toggle("pl-destino", !!(id && ok));
    el.classList.toggle("pl-prohibido", !!(id && !ok));
  }
}

/* arrastrar con el mouse (o el dedo): una copia sigue al puntero y al soltar se mira que hay abajo */
let arrastre = null;

/** El jugador puesto que esta en el elemento `el` (su ficha, o la casilla / el arco donde esta). */
function jugadorBajo(el) {
  const f = el.closest("#pantalla-plantilla .pl-ficha[data-id]");
  if (f) return f;
  const slot = el.closest("#pl-cancha [data-slot], #pl-arco");
  return slot ? slot.querySelector(".pl-ficha[data-id]") : null;
}

document.addEventListener("pointerdown", (ev) => {
  if (ev.button !== 0 || $("#pantalla-plantilla").hidden) return;
  const el = ev.target.closest("#pantalla-plantilla [data-rol], #pantalla-plantilla [data-id]");
  if (!el) return;
  ev.preventDefault();
  arrastre = { id: el.dataset.id, rol: el.dataset.rol, el, x0: ev.clientX, y0: ev.clientY, fantasma: null };
});

document.addEventListener("pointermove", (ev) => {
  if (!arrastre) return;
  if (!arrastre.fantasma) {
    if (Math.hypot(ev.clientX - arrastre.x0, ev.clientY - arrastre.y0) < 6) return;
    const r = arrastre.el.getBoundingClientRect();
    const g = arrastre.el.cloneNode(true);
    g.classList.add("pl-fantasma");
    g.style.width = `${r.width}px`;
    g.style.height = `${r.height}px`;
    arrastre.dx = arrastre.x0 - r.left;
    arrastre.dy = arrastre.y0 - r.top;
    document.body.appendChild(g);
    arrastre.fantasma = g;
    arrastre.el.classList.add("pl-arrastrada");
    plElegida = null;
    plRol = null;
    mostrarCalor(null);
    marcarDestinos();
  }
  arrastre.fantasma.style.left = `${ev.clientX - arrastre.dx}px`;
  arrastre.fantasma.style.top = `${ev.clientY - arrastre.dy}px`;
  const abajo = document.elementFromPoint(ev.clientX, ev.clientY);
  const slot = abajo && (arrastre.rol ? jugadorBajo(abajo) : abajo.closest("#pantalla-plantilla [data-slot]"));
  for (const el of document.querySelectorAll(".pl-sobre")) if (el !== slot) el.classList.remove("pl-sobre");
  if (slot) slot.classList.add("pl-sobre");
});

document.addEventListener("pointerup", (ev) => {
  if (!arrastre) return;
  const a = arrastre;
  arrastre = null;
  if (a.fantasma) {
    a.fantasma.remove();
    const abajo = document.elementFromPoint(ev.clientX, ev.clientY);
    if (a.rol) {
      // la cinta o el banderin: al jugador que este abajo (o en la casilla de abajo)
      const j = abajo && jugadorBajo(abajo);
      if (j && asignarRol(a.rol, j.dataset.id)) guardarPlantilla();
      renderPlantilla();
      return;
    }
    const slot = abajo && abajo.closest("#pantalla-plantilla [data-slot]");
    if (slot && moverJugador(a.id, slot.dataset.slot)) guardarPlantilla();
    renderPlantilla();
    return;
  }
  // fue un toque en un rol: lo elige (o lo suelta)
  if (a.rol) {
    plRol = plRol === a.rol ? null : a.rol;
    plElegida = null;
    renderPlantilla();
    return;
  }
  // con un rol elegido, tocar a un jugador se lo da
  if (plRol) {
    if (asignarRol(plRol, a.id)) guardarPlantilla();
    plRol = null;
    renderPlantilla();
    return;
  }
  // fue un toque: con otra carta elegida, cambian de lugar (si una de las dos esta puesta);
  // si no, elige esta carta (o la suelta si ya estaba elegida)
  const otra = plElegida;
  if (otra && otra !== a.id && (lugarDe(a.id) !== "banco" || lugarDe(otra) !== "banco")) {
    const ok = lugarDe(a.id) !== "banco" ? moverJugador(otra, lugarDe(a.id)) : moverJugador(a.id, lugarDe(otra));
    if (ok) guardarPlantilla();
    plElegida = null;
  } else {
    plElegida = otra === a.id ? null : a.id;
  }
  renderPlantilla();
});

// con una carta elegida, tocar una casilla (o el banco, o el arco) la lleva ahi
document.addEventListener("click", (ev) => {
  if (!plElegida || $("#pantalla-plantilla").hidden || ev.target.closest("[data-id]")) return;
  const slot = ev.target.closest("#pantalla-plantilla [data-slot]");
  if (!slot) return;
  if (moverJugador(plElegida, slot.dataset.slot)) guardarPlantilla();
  plElegida = null;
  renderPlantilla();
});

document.addEventListener("keydown", (ev) => {
  if (ev.key !== "Escape" || $("#pantalla-plantilla").hidden) return;
  if (plElegida || plRol) { plElegida = null; plRol = null; renderPlantilla(); } else mostrarPantalla("menu");
});

// ---------------------------------------------------------------- modo roguelike (Jugar)
/*
 * Jugar: arrancás con el mazo base y vas por temporadas. Cada temporada es un recorrido: salida arriba, tres ramas
 * y el jefe abajo. En cada casilla hay un partido (con los objetivos de la directiva) o un fichaje (una de tres cartas).
 * Si no cumplís lo que pide la directiva, perdés una vida. El estado de la partida lo guarda el servidor (/api/run/...).
 */
/** Lo que manda /api/run/...: estado, vidas, temporada, mazo, alineacion, nodos, encuentro, ofertas. */
let runEstado = null;
/** La plantilla esta editando la de la partida (solo con tus cartas) y no la de Probar. */
let modoRun = false;
let plantillaProbar = null;

const DIRECTIVAS = [
  { clave: "paciente", nombre: "Paciente", desc: "Un objetivo concreto por partido, de los accesibles.", ej: "Patear 5 veces al arco" },
  { clave: "ambiciosa", nombre: "Ambiciosa", desc: "Dos objetivos concretos por partido.", ej: "Recuperar 5 pelotas · tirar 2 centros" },
  { clave: "exigente", nombre: "Exigente", desc: "Tres objetivos y más altos. Muy jodida.", ej: "Ganar por 2 · completar 6 pases · leer 4 jugadas" },
];

async function runApi(accion, params = {}) {
  try {
    const r = await fetch(`/api/run/${accion}?${new URLSearchParams(params)}`, { method: "POST" });
    const j = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(j.error || `Error del servidor (${r.status})`);
    runEstado = j;
    return j;
  } catch (err) {
    toast(err.message, "cambio");
    return null;
  }
}

const TOLERANCIAS = [
  { clave: "abundante", nombre: "Abundante", desc: "Te banca varios tropiezos." },
  { clave: "moderada", nombre: "Moderada", desc: "Algo de margen, no mucho." },
  { clave: "critica", nombre: "Crítica", desc: "Casi no perdona." },
];
let dirElegida = null, tolElegida = null, tablaTolerancias = null;
/** La casilla donde va a quedar guardada la partida nueva. */
let casillaElegida = null;

/** Jugar: las 3 casillas de guardado (partidas/casillaN.txt). Vacias: partida nueva; ocupadas: seguir o borrar. */
async function abrirJugar() {
  const r = await runApi("casillas");
  if (!r) return;
  tablaTolerancias = r.tolerancias || null;
  const abierta = r.activa ? r.casilla : null;
  const fin = { ganada: "🏆 Campeón", perdida: "Sin vidas: terminada" };
  $("#casillas").innerHTML = (r.casillas || []).map((c) => {
    if (c.vacia) return `<div class="casilla vacia"><span class="cas-num">Casilla ${c.n}</span><span>Vacía</span>
      <button class="btn-prim" data-nueva="${c.n}">Nueva partida</button></div>`;
    const vidas = "♥".repeat(Math.max(0, c.vidas)) + "♡".repeat(Math.max(0, c.vidasMax - c.vidas));
    return `<div class="casilla${abierta === c.n ? " abierta" : ""}"><span class="cas-num">Casilla ${c.n}${abierta === c.n ? " · abierta" : ""}</span>
      <b>Temporada ${c.temporada} de ${c.temporadas}</b>
      ${fin[c.estado] ? `<span class="cas-fin ${c.estado}">${fin[c.estado]}</span>` : ""}
      <span class="cas-linea">${esc(c.directiva)} · ${esc(c.tolerancia)}</span>
      <span class="cas-linea"><span class="cas-vidas">${vidas}</span> · ${c.mazo} cartas</span>
      <span class="cas-fecha">Guardada el ${esc(c.guardado)}</span>
      <div class="cas-botones"><button class="btn-prim" data-cargar="${c.n}">Continuar</button>
        <button class="btn-sec" data-borrar="${c.n}">Borrar</button></div></div>`;
  }).join("");
  $("#casillas").querySelectorAll("[data-nueva]").forEach((b) => (b.onclick = () => nuevaPartida(+b.dataset.nueva)));
  $("#casillas").querySelectorAll("[data-cargar]").forEach((b) => (b.onclick = async () => {
    if (await runApi("cargar", { casilla: b.dataset.cargar })) abrirRun();
  }));
  $("#casillas").querySelectorAll("[data-borrar]").forEach((b) => (b.onclick = async () => {
    if (!confirm(`¿Borrar la partida de la casilla ${b.dataset.borrar}? No se puede recuperar.`)) return;
    if (await runApi("borrar", { casilla: b.dataset.borrar })) abrirJugar();
  }));
  mostrarPantalla("partidas");
}

/** Partida nueva en la casilla k: elegir la directiva y la tolerancia. */
function nuevaPartida(k) {
  casillaElegida = k;
  dirElegida = null;
  tolElegida = null;
  renderDirectiva();
  mostrarPantalla("directiva");
}

/** Los corazones de una directiva y tolerancia (data/tolerancia.txt, via el servidor). */
function corazonesDe(dir, tol) {
  return tablaTolerancias && tablaTolerancias[dir] ? tablaTolerancias[dir][tol] : null;
}

function renderDirectiva() {
  $("#dir-opciones").innerHTML = DIRECTIVAS.map((d) => `<button class="dir-op ${d.clave} ${dirElegida === d.clave ? "elegida" : ""}" data-d="${d.clave}">
      <b>${d.nombre}</b><span>${esc(d.desc)}</span><small>Ej.: ${esc(d.ej)}</small></button>`).join("");
  $("#dir-opciones").querySelectorAll(".dir-op").forEach((b) => (b.onclick = () => {
    dirElegida = b.dataset.d;
    renderDirectiva();
  }));
  $("#tol-bloque").hidden = !dirElegida;
  $("#tol-opciones").innerHTML = TOLERANCIAS.map((t) => {
    const n = dirElegida ? corazonesDe(dirElegida, t.clave) : null;
    const cor = n == null ? "" : `<span class="tol-cor">${"♥".repeat(n)}</span><small>${n} ${n === 1 ? "corazón" : "corazones"}</small>`;
    return `<button class="tol-op ${t.clave} ${tolElegida === t.clave ? "elegida" : ""}" data-t="${t.clave}">
      <b>${t.nombre}</b>${cor}<span>${esc(t.desc)}</span></button>`;
  }).join("");
  $("#tol-opciones").querySelectorAll(".tol-op").forEach((b) => (b.onclick = () => {
    tolElegida = b.dataset.t;
    renderDirectiva();
  }));
  $("#dir-empezar").disabled = !(dirElegida && tolElegida);
}

$("#dir-empezar").onclick = async () => {
  if (!dirElegida || !tolElegida) return;
  if (await runApi("nueva", { directiva: dirElegida, tolerancia: tolElegida, casilla: casillaElegida || 0 })) abrirRun();
};

async function abrirRun() {
  if (!runEstado || !runEstado.activa) await runApi("estado");
  if (!runEstado || !runEstado.activa) return abrirJugar();
  $("#modal").hidden = true;
  if (runEstado.estado === "fichaje") return abrirFichaje();
  mostrarPantalla("run");
  renderRun();
}

function renderRun() {
  const r = runEstado;
  $("#run-titulo").textContent = `Temporada ${r.temporada} de ${r.temporadas}`;
  $("#run-vidas").innerHTML = Array.from({ length: r.vidasMax }, (_, i) => `<span class="${i < r.vidas ? "viva" : "perdida"}">♥</span>`).join("");
  $("#run-directiva").innerHTML = `Directiva <b>${esc(r.directiva)}</b> · Tolerancia <b>${esc(r.tolerancia || "")}</b>`;
  $("#run-guardado").textContent = r.casilla ? `Casilla ${r.casilla} · se guarda sola` : "Sin casilla: no se guarda";
  $("#run-guardar").hidden = !r.casilla;
  $("#run-directiva").title = r.directivaDesc;
  const aviso = $("#run-aviso");
  aviso.hidden = !r.ultimo;
  aviso.textContent = r.ultimo || "";
  renderMapaRun();
  renderEventoRun();
  renderEquipoRun();
}

/** Un simbolo por tipo de casilla (en un circulo de color claro u oscuro segun si esta disponible o ya paso). */
const ICONOS_NODO = {
  inicio: '<path d="M7 21V4M7 4h10l-2 4 2 4H7"/>',
  partido: '<circle cx="12" cy="12" r="8.5"/><path d="M12 8.2l3.2 2.3-1.2 3.8h-4l-1.2-3.8z M12 3.5v4.7 M15.2 10.5l4.3-1.4 M14 14.3l2.7 3.6 M10 14.3l-2.7 3.6 M8.8 10.5L4.5 9.1"/>',
  fichaje: '<rect x="6" y="3" width="12" height="18" rx="2"/><path d="M12 8.5l1.2 2.5 2.7.3-2 1.8.6 2.7-2.5-1.4-2.5 1.4.6-2.7-2-1.8 2.7-.3z"/>',
  jefe: '<path d="M4 18h16l1-10-5 4-4-7-4 7-5-4z M4 21h16"/>',
};
const NOMBRE_NODO = { inicio: "Salida", partido: "Partido", fichaje: "Fichaje", jefe: "Jefe" };

/** La casilla que estas mirando en el recorrido (todavia sin elegir): se confirma con "Aceptar". */
let runSel = null;

function renderMapaRun() {
  const r = runEstado, W = 400, H = 560, R = 25;
  if (runSel != null && !(r.nodos[runSel] && r.nodos[runSel].disponible)) runSel = null;
  const pos = (n) => ({ x: 30 + n.x * (W - 60), y: 30 + n.y * (H - 60) });
  let lineas = "", nodos = "";
  for (const n of r.nodos) for (const s of n.siguientes) {
    const a = pos(n), b = pos(r.nodos[s.id]), hecho = n.hecho && (r.nodos[s.id].hecho || r.nodos[s.id].actual);
    lineas += `<line x1="${a.x}" y1="${a.y}" x2="${b.x}" y2="${b.y}" class="${hecho ? "hecha" : ""}"/>`;
  }
  for (const n of r.nodos) {
    const p = pos(n);
    const clase = `nodo ${n.tipo}` + (n.disponible ? " disponible" : "") + (n.actual ? " actual" : "") + (n.hecho ? " hecho" : "")
      + (n.id === runSel ? " elegido" : "");
    nodos += `<g class="${clase}" data-id="${n.id}" transform="translate(${p.x} ${p.y})">
        <title>${NOMBRE_NODO[n.tipo]}${n.disponible ? " — tocá para ver qué hay" : ""}</title>
        <circle r="${n.tipo === "jefe" ? R + 6 : R}" class="fondo"/>
        <g class="icono" transform="translate(-12 -12)">${ICONOS_NODO[n.tipo]}</g></g>`;
  }
  $("#run-mapa").innerHTML = `<svg viewBox="0 0 ${W} ${H}" class="mapa-svg">${lineas}${nodos}</svg>`;
  // tocar una casilla solo la muestra (rival y objetivos); se puede cambiar de idea hasta tocar "Aceptar"
  $("#run-mapa").querySelectorAll(".nodo.disponible").forEach((g) => (g.onclick = () => {
    runSel = +g.dataset.id;
    renderMapaRun();
    renderEventoRun();
  }));
}

/** Ir a la casilla que estas mirando: el fichaje se abre; el partido se juega directo. */
async function aceptarCasillaRun() {
  const id = runSel;
  if (id == null) return;
  if (!(await runApi("mover", { nodo: id }))) return;
  runSel = null;
  if (runEstado.estado === "fichaje") return abrirFichaje();
  if (runEstado.estado === "previa" && await runApi("jugar")) {
    historial = [];
    equipacionRival = null;
    mostrarPantalla(null);
    return accion("/api/estado");
  }
  renderRun(); // si no se pudo jugar (plantilla incompleta), queda la previa
}

/** El rival de un encuentro, sus caras y lo que pide la directiva. */
function htmlEncuentroRun(e) {
  return `<p class="run-rival">Rival de <b class="cal-${e.calidad}">${NOMBRE_CALIDAD[e.calidad] || e.calidad}</b> · ${e.turnos} turnos</p>
    <div class="run-rival-caras">${e.rival.map((j) => `<span title="${esc(NOMBRES[j.id] || j.id)}">${htmlFichaPl(j.id, "")}</span>`).join("")}</div>
    <h4>La directiva pide</h4>
    <ul class="run-objetivos">${e.objetivos.map((o) => `<li>${esc(o.texto)}</li>`).join("")}</ul>`;
}

const NOMBRE_CALIDAD = { bronze: "bronce", plata: "plata", oro: "oro", diamond: "diamante" };

function renderEventoRun() {
  const r = runEstado, cont = $("#run-evento");
  if (r.estado === "ganada" || r.estado === "perdida") {
    cont.innerHTML = `<h3>${r.estado === "ganada" ? "🏆 ¡Campeón!" : "Se terminó la partida"}</h3>
      <p>${esc(r.ultimo || "")}</p><button class="btn-prim" id="run-nueva">Nueva partida</button>`;
    // la partida terminada se borra de su casilla y se arranca otra en el mismo lugar
    $("#run-nueva").onclick = async () => { const k = r.casilla; await runApi("abandonar"); await runApi("casillas"); if (k) nuevaPartida(k); else abrirJugar(); };
    return;
  }
  if (r.estado === "previa" || r.estado === "partido") {
    const e = r.encuentro;
    cont.innerHTML = `<h3>${e.jefe ? "👑 Jefe: " : "⚽ "}${esc(e.nombre)}</h3>
      ${htmlEncuentroRun(e)}
      <button class="btn-prim" id="run-jugar">${r.estado === "partido" ? "Seguir el partido" : "Jugar el partido"}</button>`;
    $("#run-jugar").onclick = () => (r.estado === "partido" ? (mostrarPantalla(null), accion("/api/estado")) : jugarPartidoRun());
    return;
  }
  // mirando una casilla (todavia sin elegir)
  const n = runSel != null ? r.nodos[runSel] : null;
  if (n && n.disponible) {
    const otras = r.nodos.filter((x) => x.disponible).length > 1
      ? `<p class="sub">Podés tocar las otras casillas que brillan para comparar.</p>` : "";
    if (n.tipo === "fichaje") {
      const ch = n.chances || [];
      const tot = ch.reduce((a, c) => a + c.p, 0) || 1;
      const nombres = ["bronce", "plata", "oro", "diamante"], claves = ["bronze", "plata", "oro", "diamond"];
      cont.innerHTML = `<h3>🃏 Fichaje</h3><p>Se dan vuelta 3 cartas que no tenés y te quedás con una.</p>
        <h4>Chances de cada carta</h4>
        <ul class="run-objetivos">${ch.map((c, k) => `<li><b class="cal-${claves[k]}">${nombres[k]}</b> · ${Math.round((100 * c.p) / tot)}%</li>`).join("")}</ul>
        ${otras}<button class="btn-prim" id="run-aceptar">Aceptar</button>`;
    } else {
      const e = n.encuentro;
      cont.innerHTML = `<h3>${e.jefe ? "👑 Jefe: " : "⚽ "}${esc(e.nombre)}</h3>${htmlEncuentroRun(e)}
        ${otras}<button class="btn-prim" id="run-aceptar">Aceptar y jugar</button>`;
    }
    $("#run-aceptar").onclick = aceptarCasillaRun;
    return;
  }
  cont.innerHTML = `<h3>Elegí la próxima casilla</h3><p class="sub">Tocá una de las que brillan para ver el rival y lo que pide la directiva.
    Podés mirar todas antes de decidir.
    <span class="leyenda-nodos"><i class="partido"></i> partido <i class="fichaje"></i> fichaje <i class="jefe"></i> jefe</span></p>`;
}

/** A la derecha: los 7 que juegan (con su cara) y cuantas cartas tenes. */
function renderEquipoRun() {
  $("#escudo-run").innerHTML = htmlEscudo(equipacion.escudo);
  const a = runEstado.alineacion;
  const ids = [a.arquero, ...a.titulares.map((t) => t.id)].filter(Boolean);
  $("#run-equipo").innerHTML = ids.map((id, k) => `<div class="pl-ficha">${htmlFichaPl(id, k + 1)}${htmlNombrePl(id)}</div>`).join("");
  $("#run-mazo-txt").textContent = `Tu mazo: ${runEstado.mazo.length} cartas. Solo ves las tuyas: las demás las conseguís fichando.`;
}

async function jugarPartidoRun() {
  if (!(await runApi("jugar"))) return;
  historial = [];
  equipacionRival = null;
  mostrarPantalla(null);
  await accion("/api/estado");
}

async function cerrarPartidoRun() {
  if (!(await runApi("cerrar"))) return;
  $("#modal").hidden = true;
  abrirRun();
}

/* la plantilla de la partida: la misma pantalla de siempre, pero solo con tus cartas y se guarda en el servidor */
function abrirPlantillaRun() {
  if (!plantilla) return;
  const a = runEstado.alineacion;
  if (!modoRun) plantillaProbar = plantilla;
  modoRun = true;
  const campo = {};
  const libres = [];
  a.titulares.forEach((t, k) => (t.f != null ? (campo[`${t.f},${t.c}`] = t.id) : libres.push(t.id)));
  // los que no tienen casilla, en la formacion de siempre
  for (const id of libres) {
    const k = [[3, 1], [3, 2], [2, 0], [2, 3], [1, 1], [1, 2], [4, 1], [0, 1]].find(([f, c]) => !campo[`${f},${c}`]);
    if (k) campo[`${k[0]},${k[1]}`] = id;
  }
  plantilla = { arquero: a.arquero || null, campo, capitan: a.capitan || null, pateador: a.pateador || null };
  $("#pl-jugar").textContent = "Listo";
  $("#pl-volver").textContent = "← Recorrido";
  $("#pantalla-plantilla").hidden = false;
  for (const p of ["menu", "directiva", "run", "fichaje", "equipacion"]) $(`#pantalla-${p}`).hidden = true;
  plElegida = null;
  plRol = null;
  renderPlantilla();
}

function salirPlantillaRun() {
  modoRun = false;
  if (plantillaProbar) plantilla = plantillaProbar;
  $("#pl-jugar").textContent = "Jugar";
  $("#pl-volver").textContent = "← Volver";
}

async function guardarPlantillaRun() {
  if (!plantillaCompleta()) return;
  const params = { arquero: plantilla.arquero, j: titularesOrdenados().map((t) => `${t.id}.${t.f}.${t.c}`).join(",") };
  if (plantilla.capitan) params.capitan = plantilla.capitan;
  if (plantilla.pateador) params.pateador = plantilla.pateador;
  await runApi("alineacion", params);
}

/** El fichaje: tres cartas boca abajo que se dan vuelta solas, una por una. Una diamante, con efecto. */
function abrirFichaje() {
  mostrarPantalla("fichaje");
  $("#fichaje-titulo").textContent = runEstado.fichajeInicial
    ? `Fichaje inicial ${runEstado.fichajeInicial} de ${runEstado.fichajesIniciales}` : "Fichaje";
  const cont = $("#fichaje-cartas");
  const ofertas = runEstado.ofertas || [];
  $("#fichaje-suerte").textContent = "";
  cont.innerHTML = ofertas.map((o) => `<div class="fichaje-carta cal-${CALIDAD_DE[o.id] || ""}" data-id="${o.id}">
      <div class="fc-dorso">⚽</div>
      <div class="fc-frente pcard azul en-cancha pl-carta">${htmlCartaImg(o.id, "?")}</div></div>`).join("");
  const cartas = [...cont.querySelectorAll(".fichaje-carta")];
  // click derecho en una carta: que hacen sus habilidades (para elegir sabiendo)
  cartas.forEach((c) => datosHab(c, c.dataset.id));
  cartas.forEach((c, k) => setTimeout(() => {
    c.classList.add("vuelta");
    if (CALIDAD_DE[c.dataset.id] === "diamond") {
      c.classList.add("diamante");
      $("#fichaje-suerte").textContent = "💎 ¡Una diamante! Tuviste mucha suerte.";
    }
    if (k === cartas.length - 1) cartas.forEach((x) => x.classList.add("elegible"));
  }, 700 + k * 650));
  cartas.forEach((c) => (c.onclick = async () => {
    if (!c.classList.contains("elegible")) return;
    cerrarDetalle();
    if (await runApi("fichar", { id: c.dataset.id })) abrirRun();
  }));
}

// ---------------------------------------------------------------- equipacion (escudo y colores)
/*
 * Tu equipo se ve como elijas: un escudo (uno de los de por defecto, del color que quieras, o un PNG tuyo)
 * y la remera principal y secundaria, de una paleta fija. Se guarda en el navegador.
 * Los rivales salen con una equipacion al azar (distinta de la tuya); los jefes, con la de data/jefes.txt.
 * En la cancha se aplica cambiando las variables --azul (vos) y --rojo (el rival) del CSS.
 */
const PALETA = {
  azul: "#3b82f6", rojo: "#ef4444", verde: "#22c55e", naranja: "#f97316", negro: "#1f2937", fucsia: "#d946ef",
  amarillo: "#facc15", blanco: "#f3f4f6", celeste: "#38bdf8", violeta: "#8b5cf6", bordo: "#9f1239", gris: "#6b7280",
};
/** Colores claros: el texto encima va oscuro. */
const CLAROS = new Set(["amarillo", "blanco", "celeste"]);
/** Colores oscuros: escritos sobre el fondo de la pagina no se leen. */
const OSCUROS = new Set(["negro", "bordo", "gris"]);
const colorDe = (c) => PALETA[c] || PALETA.azul;
const CLAVE_EQUIPACION = "futbol.equipacion";

/** Escudos por defecto: la forma con el color principal y los detalles en blanco. */
const FORMAS_ESCUDO = {
  clasico: (c) => `<path d="M32 4 56 12v18c0 15-10 26-24 30C18 56 8 45 8 30V12z" fill="${c}" stroke="#fff" stroke-width="3"/>
    <path d="M32 10v44M14 24h36" stroke="#fff" stroke-width="3" opacity=".85"/>`,
  redondo: (c) => `<circle cx="32" cy="32" r="27" fill="${c}" stroke="#fff" stroke-width="3"/>
    <circle cx="32" cy="32" r="19" fill="none" stroke="#fff" stroke-width="2" opacity=".85"/>
    <path d="M32 21l3.2 6.6 7.3 1-5.3 5.1 1.3 7.2L32 37.5l-6.5 3.4 1.3-7.2-5.3-5.1 7.3-1z" fill="#fff"/>`,
  estrella: (c) => `<path d="M32 3l8.5 17.3 19 2.8-13.8 13.4 3.3 19L32 46.6 15 55.5l3.3-19L4.5 23.1l19-2.8z" fill="${c}" stroke="#fff" stroke-width="3" stroke-linejoin="round"/>`,
  banda: (c) => `<path d="M10 8h44v24c0 14-10 23-22 26C20 55 10 46 10 32z" fill="${c}" stroke="#fff" stroke-width="3"/>
    <path d="M12 44 52 14" stroke="#fff" stroke-width="7" opacity=".9"/>`,
  rombo: (c) => `<path d="M32 3 60 32 32 61 4 32z" fill="${c}" stroke="#fff" stroke-width="3" stroke-linejoin="round"/>
    <path d="M32 15 48 32 32 49 16 32z" fill="none" stroke="#fff" stroke-width="2.5" opacity=".85"/>`,
};

const EQUIPACION_INICIAL = { c1: "azul", c2: "blanco", escudo: { tipo: "forma", forma: "clasico", color: "azul" } };
let equipacion = (() => {
  try {
    const g = JSON.parse(localStorage.getItem(CLAVE_EQUIPACION) || "null");
    if (g && PALETA[g.c1] && PALETA[g.c2] && g.escudo) return g;
  } catch { /* rota: la inicial */ }
  return structuredClone(EQUIPACION_INICIAL);
})();
/** La equipacion del rival del partido que se esta jugando (se elige al empezar cada partido). */
let equipacionRival = null;

function guardarEquipacion() {
  try {
    localStorage.setItem(CLAVE_EQUIPACION, JSON.stringify(equipacion));
  } catch {
    toast("No se pudo guardar el escudo: el PNG es muy pesado.", "cambio");
  }
}

/** El escudo como HTML: un PNG subido, el de un club ("005" = src/futbol/visual/equipos/005.png) o una forma de color. */
function htmlEscudo(esc_) {
  if (!esc_) return "";
  if (esc_.tipo === "png" && esc_.data) return `<img src="${esc_.data}" alt="" class="escudo-img">`;
  if (esc_.tipo === "club") return `<img src="/visual/equipos/${encodeURIComponent(esc_.id)}.png" alt="" class="escudo-img">`;
  const forma = FORMAS_ESCUDO[esc_.forma] || FORMAS_ESCUDO.clasico;
  return `<svg viewBox="0 0 64 64" class="escudo-img">${forma(colorDe(esc_.color))}</svg>`;
}

/** Equipacion de data/jefes.txt ({c1, c2, escudo}): escudo "005" es el de un club; si no, una forma por defecto. */
function equipacionDeJefe(e) {
  const c1 = PALETA[e.c1] ? e.c1 : "rojo", c2 = PALETA[e.c2] ? e.c2 : "blanco";
  const escudo = /^\d+$/.test(e.escudo || "") ? { tipo: "club", id: e.escudo }
    : { tipo: "forma", forma: FORMAS_ESCUDO[e.escudo] ? e.escudo : "clasico", color: c1 };
  return { c1, c2, escudo };
}

/** Un rival al azar: colores distintos a los tuyos y una forma de escudo cualquiera. */
function equipacionAlAzar() {
  const colores = Object.keys(PALETA).filter((c) => c !== equipacion.c1 && c !== equipacion.c2);
  const c1 = colores[Math.floor(Math.random() * colores.length)];
  const otros = Object.keys(PALETA).filter((c) => c !== c1);
  const c2 = otros[Math.floor(Math.random() * otros.length)];
  const formas = Object.keys(FORMAS_ESCUDO);
  return { c1, c2, escudo: { tipo: "forma", forma: formas[Math.floor(Math.random() * formas.length)], color: c1 } };
}

/** Pinta la cancha con las dos equipaciones (--azul = vos, --rojo = el rival) y pone los escudos en el marcador. */
function aplicarEquipaciones(e = estado) {
  const jefe = e && e.run && e.run.encuentro && e.run.encuentro.equipacion;
  if (jefe) equipacionRival = equipacionDeJefe(jefe);
  if (!equipacionRival) equipacionRival = equipacionAlAzar();
  const raiz = document.documentElement.style;
  for (const [pre, eq] of [["azul", equipacion], ["rojo", equipacionRival]]) {
    raiz.setProperty(`--${pre}`, colorDe(eq.c1));
    raiz.setProperty(`--${pre}-2`, colorDe(eq.c2));
    raiz.setProperty(`--${pre}-txt`, CLAROS.has(eq.c1) ? "#111" : "#fff");
    // para escribir sobre el fondo oscuro: el principal, salvo que sea oscuro (entonces el secundario)
    raiz.setProperty(`--${pre}-letra`, colorDe(OSCUROS.has(eq.c1) && !OSCUROS.has(eq.c2) ? eq.c2 : eq.c1));
  }
  $("#escudo-azul").innerHTML = htmlEscudo(equipacion.escudo);
  $("#escudo-rojo").innerHTML = htmlEscudo(equipacionRival.escudo);
  $("#nombre-rojo").textContent = e && e.run && e.run.encuentro ? e.run.encuentro.nombre : "Rival";
  const er = $("#escudo-run");
  if (er) er.innerHTML = htmlEscudo(equipacion.escudo);
}

/** Una remera vista de frente: cuerpo del color principal, cuello, mangas y franja del secundario. */
function svgRemera(c1, c2) {
  return `<svg viewBox="0 0 120 110" class="eq-remera">
    <path d="M38 8 18 16 4 40l18 10 6-10v62h64V40l6 10 18-10-14-24-20-8c-2 8-10 13-22 13S40 16 38 8z" fill="${colorDe(c1)}" stroke="rgba(0,0,0,.35)" stroke-width="2"/>
    <path d="M38 8c2 8 10 13 22 13s20-5 22-13" fill="none" stroke="${colorDe(c2)}" stroke-width="6"/>
    <path d="M4 40l18 10M116 40 98 50" stroke="${colorDe(c2)}" stroke-width="6"/>
    <path d="M56 21h8v81h-8z" fill="${colorDe(c2)}" opacity=".9"/></svg>`;
}

function abrirEquipacion(volver = "menu") {
  $("#eq-volver").onclick = () => (volver === "run" ? abrirRun() : mostrarPantalla("menu"));
  mostrarPantalla("equipacion");
  renderEquipacion();
}

function renderEquipacion() {
  const eq = equipacion;
  $("#eq-vista").innerHTML = `<div class="eq-escudo-grande">${htmlEscudo(eq.escudo)}</div>${svgRemera(eq.c1, eq.c2)}
    <div class="eq-ficha"><div class="ficha azul"><span class="camiseta">7</span></div><small>así se ven tus fichas</small></div>`;
  const colorEscudo = eq.escudo.tipo === "forma" ? eq.escudo.color : eq.c1;
  $("#eq-escudos").innerHTML = Object.keys(FORMAS_ESCUDO).map((f) => `<button class="eq-escudo ${eq.escudo.tipo === "forma" && eq.escudo.forma === f ? "elegido" : ""}" data-f="${f}" title="${f}">${htmlEscudo({ tipo: "forma", forma: f, color: colorEscudo })}</button>`).join("")
    + (eq.escudo.tipo === "png" ? `<button class="eq-escudo elegido" title="tu PNG">${htmlEscudo(eq.escudo)}</button>` : "");
  const swatches = (sel, actual, alElegir) => {
    $(sel).innerHTML = Object.entries(PALETA).map(([n, hex]) => `<button class="eq-color ${n === actual ? "elegido" : ""}" data-c="${n}" title="${n}" style="background:${hex}"></button>`).join("");
    $(sel).querySelectorAll(".eq-color").forEach((b) => (b.onclick = () => { alElegir(b.dataset.c); cambioEquipacion(); }));
  };
  swatches("#eq-color-escudo", eq.escudo.tipo === "forma" ? eq.escudo.color : null, (c) => {
    if (eq.escudo.tipo !== "forma") eq.escudo = { tipo: "forma", forma: "clasico", color: c };
    else eq.escudo.color = c;
  });
  swatches("#eq-color1", eq.c1, (c) => { eq.c1 = c; });
  swatches("#eq-color2", eq.c2, (c) => { eq.c2 = c; });
  $("#eq-escudos").querySelectorAll(".eq-escudo[data-f]").forEach((b) => (b.onclick = () => {
    eq.escudo = { tipo: "forma", forma: b.dataset.f, color: colorEscudo };
    cambioEquipacion();
  }));
}

function cambioEquipacion() {
  // si el rival quedo con tus mismos colores, se le elige otra
  if (equipacionRival && (equipacionRival.c1 === equipacion.c1)) equipacionRival = null;
  guardarEquipacion();
  aplicarEquipaciones();
  renderEquipacion();
}

/** Subir un PNG: se achica a 256 px (asi entra en el navegador) y queda como escudo. */
$("#eq-png").addEventListener("change", (ev) => {
  const f = ev.target.files && ev.target.files[0];
  if (!f) return;
  const lector = new FileReader();
  lector.onload = () => {
    const img = new Image();
    img.onload = () => {
      const k = Math.min(1, 256 / Math.max(img.width, img.height));
      const cv = document.createElement("canvas");
      cv.width = Math.round(img.width * k);
      cv.height = Math.round(img.height * k);
      cv.getContext("2d").drawImage(img, 0, 0, cv.width, cv.height);
      equipacion.escudo = { tipo: "png", data: cv.toDataURL("image/png") };
      cambioEquipacion();
    };
    img.src = lector.result;
  };
  lector.readAsDataURL(f);
  ev.target.value = "";
});

// ---------------------------------------------------------------- inicio
document.addEventListener("keydown", (ev) => {
  if (ev.key === "Escape" && modoDef) cambiarModo(null);
  if (ev.key === "Escape" && modoAtk) cambiarModoAtk(null);
});
$("#btn-nuevo").onclick = () => jugar();
$("#btn-revancha").onclick = () => jugar();
$("#btn-menu").onclick = () => (estado && estado.run ? abrirRun() : mostrarPantalla("menu"));
$("#btn-modal-menu").onclick = () => { $("#modal").hidden = true; mostrarPantalla("menu"); };
$("#btn-volver-run").onclick = () => cerrarPartidoRun();
$("#btn-jugar").onclick = () => abrirJugar();
$("#btn-probar").onclick = () => { $("#menu-principal").hidden = true; $("#menu-probar").hidden = false; };
$("#btn-probar-volver").onclick = () => mostrarPantalla("menu");
$("#btn-partido-rapido").onclick = () => jugar();
$("#btn-plantilla").onclick = () => mostrarPantalla("plantilla");
$("#pl-volver").onclick = () => (modoRun ? abrirRun() : mostrarPantalla("menu"));
$("#pl-jugar").onclick = () => (modoRun ? abrirRun() : jugar());
$("#dir-volver").onclick = () => abrirJugar();
$("#partidas-volver").onclick = () => mostrarPantalla("menu");
$("#run-guardar").onclick = async () => {
  if (!(await runApi("guardar"))) return;
  const b = $("#run-guardar");
  b.textContent = "Guardada ✔";
  setTimeout(() => (b.textContent = "Guardar"), 1500);
};
$("#run-menu").onclick = () => mostrarPantalla("menu");
$("#run-editar").onclick = () => abrirPlantillaRun();
$("#run-equipacion").onclick = () => abrirEquipacion("run");
$("#btn-equipacion").onclick = () => abrirEquipacion("menu");
$("#run-abandonar").onclick = async () => {
  const k = runEstado && runEstado.casilla;
  if (!confirm(`¿Abandonar la partida? Se pierde todo lo que llevás${k ? ` y se borra de la casilla ${k}` : ""}.`)) return;
  await runApi("abandonar");
  abrirJugar();
};
cargarPlantilla();
accion("/api/estado");
