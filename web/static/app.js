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
      try {
        await animar(nuevo.jugada);
      } catch (err) {
        console.error("Error en la animación", err);
      }
    }
    estado = nuevo;
    if (ruta === "/api/nuevo") historial = [];
    render(ruta !== "/api/estado" && ruta !== "/api/nuevo");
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
const centrar = (z) => accion(`/api/centrar?f=${z.f}&c=${z.c}`);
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
 * Quien es cada camiseta (igual en los dos equipos). Cada jugador NNN tiene su cara en
 * src/futbol/visual/playerlogo/NNN.png (la que se ve en la cancha) y su carta en
 * src/futbol/visual/playercard/NNN.png (la que se ve en la mesa).
 * Por ahora solo juegan 001 Elias Vinter, 002 Riku Matsuda y 003 Ener Valencia, repetidos
 * (004 y 005 quedan para mas adelante). El 1 (arquero) va sin cara.
 */
const JUGADORES = { 2: "002", 3: "003", 4: "001", 5: "002", 6: "003", 7: "001" };
const jugadorDe = (num) => (num && num !== 1 && JUGADORES[num]) || null;
/**
 * Donde esta la cabeza en cada cara (en px de la imagen): tamano, arriba del pelo, menton y centro.
 * Con esto cada cara se encuadra igual aunque las imagenes vengan distintas.
 */
const ENCUADRE = {
  "001": { w: 420, h: 594, arriba: 80, menton: 420, cx: 210 },
  "002": { w: 420, h: 594, arriba: 72, menton: 370, cx: 221 },
  "003": { w: 448, h: 557, arriba: 13, menton: 345, cx: 253 },
};
const caraDe = jugadorDe;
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
  return `background-image:url('/visual/playerlogo/${id}.png');background-size:${(anchoImg * 100).toFixed(1)}% auto;`
    + `background-position:${px.toFixed(1)}% ${py.toFixed(1)}%`;
}

function ficha(color, o = {}) {
  const d = document.createElement("div");
  const cara = caraDe(o.camiseta);
  d.className = `ficha ${color}` + (o.chica ? " chica" : "") + (o.persist ? " persist" : "") + (o.controlado ? " controlado" : "") + (cara ? " con-cara" : "");
  d.innerHTML = cara
    // la caja de la cara es 40% mas alta que el circulo: la cabeza sobresale por arriba
    ? `<span class="cara" style="${estiloCara(cara, 1.4, 0.04, 0.95)}"></span><span class="camiseta">${o.camiseta}</span>`
    : o.camiseta ? `<span class="camiseta">${o.camiseta}</span>` : ICONO;
  if (o.pelota) d.insertAdjacentHTML("beforeend", '<span class="pelota">⚽</span>');
  if (o.badge) d.insertAdjacentHTML("beforeend", `<span class="badge">${o.badge}</span>`);
  if (o.num) d.insertAdjacentHTML("beforeend", `<span class="num">${o.num}</span>`);
  if (o.energia != null) d.insertAdjacentHTML("beforeend", htmlPips(o.energia, "en-ficha"));
  if (o.title) d.title = o.title;
  return d;
}

function detalleCobertura(o) {
  if (o.tipo === "tiro") {
    const partes = [o.enArea ? "Desde el área" : `De afuera del área (−${o.distancia}, sin presión)`];
    if (o.costoAtk) partes.push(textoGastoAtk(o));
    if (o.presion) partes.push(`marca encima (−${o.presion})`);
    if (o.tapadas.length) partes.push(o.tapadas.map((c) => `un defensor tapa el ${c === o.cruzada ? "cruzado" : "recto"} (−1 si pateás ahí)`).join(", "));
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
      <text class="txt-tapada" x="${c * w + w / 2}" y="${ARCO_H / 2 + 5}" text-anchor="middle">🛡 −1</text>`;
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

/**
 * Pone el arco en `cont` para elegir un punto: modo "tiro" (diana) o "atajada" (guantes).
 * onListo({zona, x, y}) se llama al confirmar.
 */
function elegirEnArco(cont, info, modo, onListo) {
  const caja = nodo("div", "arco-vista");
  caja.innerHTML = svgArco(info);
  const svg = caja.querySelector("svg");
  const marcas = svg.querySelector(".marcas");
  const btn = nodo("button", "btn-prim btn-arco", modo === "tiro" ? "⚽ Patear" : "🧤 Atajar");
  btn.disabled = true;
  const pie = nodo("p", "ayuda-arco", modo === "tiro"
    ? "Tocá exactamente dónde querés patear. Para el ángulo, tocá la punta."
    : "Tocá dónde se tira tu arquero: si adivina la zona exacta ataja seguro, si adivina el lado +1. Si se tira al otro palo y patean desde el área, es gol.");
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
      + ((info.tapadas || []).includes(col) && modo === "tiro" ? ": ojo, ese lado lo tapa un defensor (−1)." : ".");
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

  if (e.terminado) {
    const [a, r] = e.goles;
    $("#modal-titulo").textContent = a > r ? "¡Ganaste!" : a < r ? "Perdiste" : "Empate";
    $("#modal-texto").textContent = `Azul ${a} - ${r} Rojo`;
    $("#modal").hidden = false;
  } else {
    $("#modal").hidden = true;
  }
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
    if (o.tipo !== "pase") return;
    const f = ficha(atk, { chica: true, num: o.i + 1, camiseta: o.num, title: `#${o.num}: receptor del pase ${o.i + 1}` });
    if (modoDef === "marcar") {
      const lejos = distancia(e.libre, o.zona), costo = costoMover(lejos);
      if (lejos > e.alcance) {
        f.classList.add("fuera-alcance");
        f.title = `#${o.num}: está a ${lejos} casillas, no te alcanza la energía`;
      } else {
        f.classList.add("elegible");
        f.title = `Marcar al #${o.num} (${nombreZona(o.zona)}) · gasta ${costo} de energía`;
        f.addEventListener("click", (ev) => { ev.stopPropagation(); marcar(o.zona); });
        f.addEventListener("mouseenter", () => { resaltar(o.i); ayudaDef(`Marcar al #${o.num} (${nombreZona(o.zona)}): pase ${o.i + 1} queda en ${pct(o.siMarca)}% (ahora ${pct(o.prob)}%). ${textoCosto(costo)} Lo seguís marcando el próximo turno.`); });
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
      z.addEventListener("click", () => centrar(o.zona));
      z.addEventListener("mouseenter", () => ayudaCentro(o));
      z.addEventListener("mouseleave", () => ayudaCentro(null));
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

/** La playercard de cada camiseta: la del mismo jugador que su cara (ver JUGADORES). */
const cartaDe = jugadorDe;

/**
 * La mesa: una playercard por jugador de cada plantel. Arriba las del rival (Rojo), abajo las tuyas (Azul),
 * cada fila ordenada por camiseta. Cada carta dice que esta haciendo ese jugador en la jugada actual.
 */
function renderMesa() {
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
      if (o.tipo === "pase" && o.num) poner(idxAtk, o.num, `Pase ${o.i + 1} · <span class="prob ${claseProb(o.prob)}">${pct(o.prob)}%</span>`, "", o);
    });
    const usuarioDefiende = e.rol === "defensa";
    poner(idxDef, e.libreNum, usuarioDefiende ? "Vos (libre)" : "Libre · ?", "ctrl");
    e.defensores.forEach((d) => poner(idxDef, d.num, rolDef[d.rol] || "Protege"));
  }

  const carta = (pl, k) => (j) => {
    const color = pl.equipo.toLowerCase();
    const s = info[k].get(j.num);
    const clase = `pcard ${color}` + (s ? " en-cancha" : "") + (s && s.clase ? ` ${s.clase}` : "");
    const titulo = `#${j.num} de ${pl.equipo} · energía ${j.energia}/${e.energiaMax}` + (s ? "" : " · fuera de la jugada");
    const id = cartaDe(j.num);
    const img = id
      ? `<img class="pc-img" src="/visual/playercard/${id}.png" alt="" draggable="false" onerror="this.outerHTML='<div class=&quot;pc-img sin-img&quot;>${j.num}</div>'">`
      : `<div class="pc-img sin-img">${j.num}</div>`;
    return `<div class="${clase}" title="${esc(titulo)}" data-opcion="${s && s.opcion ? s.opcion.i : ""}">
        ${img}
        <span class="pc-camiseta">${j.num}</span>
        <div class="pc-pie">
          <div class="pc-estado">${s ? s.txt : "Fuera de la jugada"}</div>
          ${htmlPips(j.energia)}
        </div>
      </div>`;
  };
  const llenar = (sel, nombre) => {
    const k = e.planteles.findIndex((pl) => pl.equipo === nombre);
    const cont = $(sel);
    if (k < 0) { cont.innerHTML = ""; return; }
    const pl = e.planteles[k];
    cont.innerHTML = [...pl.jugadores].sort((a, b) => a.num - b.num).map(carta(pl, k)).join("");
    // pasar el mouse por un receptor resalta su flecha en la cancha
    cont.querySelectorAll(".pcard[data-opcion]:not([data-opcion=''])").forEach((c) => {
      const i = Number(c.dataset.opcion);
      c.addEventListener("mouseenter", () => resaltar(i));
      c.addEventListener("mouseleave", () => resaltar(null));
    });
  };
  llenar("#mesa-rival", "Rojo");
  llenar("#mesa-propia", "Azul");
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
      <path d="M0,0 L10,5 L0,10 z" fill="#fff"/></marker></defs>`;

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
    g.dataset.i = o.i;
    // pase largo (3+ casillas): va por arriba, se dibuja como una curva
    const largo3 = o.tipo === "pase" && o.distancia >= 3;
    const curva = largo3 ? 0.28 * Math.hypot(fin.x - ini.x, fin.y - ini.y) : 0;
    const ctrl = { x: (ini.x + fin.x) / 2 - uy * curva, y: (ini.y + fin.y) / 2 + ux * curva };
    const l = document.createElementNS(SVGNS, "path");
    l.setAttribute("d", `M${ini.x},${ini.y} Q${ctrl.x},${ctrl.y} ${fin.x},${fin.y}`);
    l.setAttribute("fill", "none");
    l.setAttribute("marker-end", "url(#punta)");
    g.appendChild(l);

    // la etiqueta va cerca del destino para que no se pisen entre flechas que salen del mismo lugar
    const t = o.tipo === "tiro" ? 0.5 : 0.72;
    // punto de la curva cuadratica en t
    const ex = (1 - t) ** 2 * ini.x + 2 * (1 - t) * t * ctrl.x + t * t * fin.x;
    const ey = (1 - t) ** 2 * ini.y + 2 * (1 - t) * t * ctrl.y + t * t * fin.y;
    const et = document.createElementNS(SVGNS, "g");
    et.classList.add("etiqueta");
    const texto = o.offside ? `${o.i + 1}·🚩` : `${o.i + 1}·${pct(o.prob)}%`;
    const w = 12 + texto.length * 7.6;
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
  if (e.terminado) {
    cont.innerHTML = `<h2>Partido terminado</h2><button class="btn-prim" id="btn-otro">Jugar de nuevo</button>`;
    $("#btn-otro").onclick = () => accion("/api/nuevo");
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
      (si el arquero adivina la zona exacta, ataja seguro; si adivina el lado, +1; ${tiro.enArea ? "si se tira al otro palo, es gol" : "de afuera, aunque se tire al otro palo, se tira igual"}).</p>`;
    elegirEnArco(cont, tiro, "tiro", (t) => patear(tiro.i, t));
    cont.insertAdjacentHTML("beforeend", `<button class="btn-sec" id="btn-volver">← Volver</button>`);
    $("#btn-volver").onclick = () => cambiarModoAtk(null);
    return;
  }
  if (modoAtk === "centrar") {
    const base = `Tocá la casilla adonde mandar el centro. El % es la chance de quedarte con la pelota (que salga bien y ganar el salto). Cada casilla de distancia gasta 1⚡ (el #${e.portador} tiene ${e.portadorEnergia}; si no le alcanza, centra igual con −${e.malusAtkSinEnergia}). Los compañeros en offside no pueden ir a buscarlo.`;
    cont.innerHTML = `<h2>🎯 Centrar: elegí la casilla</h2>
      <p class="ayuda-def" id="ayuda-def" data-base="${esc(base)}">${esc(base)}</p>
      <button class="btn-sec" id="btn-volver">← Volver</button>`;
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
    ? `<p class="aviso-encima">⚠ Te marcan encima: −1 a los pases, −1 al tiro por cada uno (hasta −3 contando la presión), y avanzar a cualquier lado es duelo.</p>` : "";
  cont.innerHTML = `<h2>Elegí tu jugada</h2>
    <p class="sub">El % ya cuenta a los defensores que ves. Si el defensor libre de Rojo (<b>?</b>, el <b>#${e.libreNum}</b>) adivina tu jugada, baja.
      Tiene ${htmlPips(e.libreEnergia)} de energía: llega hasta ${e.alcance} casilla${e.alcance === 1 ? "" : "s"} (zona sombreada)${e.puedePresionar ? "" : " y no llega a presionarte"}.</p>
    ${avisoEncima}
    <div class="opciones"></div>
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
  const lista = cont.querySelector(".opciones");
  e.opciones.forEach((o) => {
    if (o.tipo !== "pase") return;
    const b = document.createElement("button");
    b.className = "opcion";
    b.innerHTML = `<span class="n">${o.i + 1}</span>
      <span><div class="titulo">${esc(capitalizar(o.texto))}</div><div class="det">${detalleCobertura(o)}</div></span>
      ${htmlProb(o)}`;
    if (o.offside) b.classList.add("offside");
    b.onclick = () => atacar(o.i);
    hover(b, o.i);
    lista.appendChild(b);
  });
}

function cambiarModoAtk(m) {
  modoAtk = m;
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
    elegirEnArco(cont, tiro || {}, "atajada", atajar);
    return;
  }
  const hayReceptores = e.opciones.some((o) => o.tipo === "pase");
  const efectosPresion = e.opciones.filter((o) => o.tipo === "pase" || o.tipo === "tiro")
    .map((o) => `${o.tipo === "tiro" ? "tiro" : o.i + 1}: ${pct(o.prob)}→${pct(o.siPresiona)}%`).join(" · ") + " · si avanza, duelo";

  const marcables = e.opciones.filter((o) => o.tipo === "pase" && distancia(e.libre, o.zona) <= e.alcance);
  const efectosDescanso = e.opciones.filter((o) => (o.tipo === "pase" || o.tipo === "tiro") && Math.round(o.siDescansa * 100) !== Math.round(o.prob * 100))
    .map((o) => `${o.i + 1}: ${pct(o.prob)}→${pct(o.siDescansa)}%`).join(" · ");
  const cansadoPresion = e.costoPresion > e.libreEnergia;
  const energiaHtml = `<div class="energia-ctrl ${e.libreEnergia === 0 ? "seco" : ""}">
      <span>Controlás al <b>#${e.libreNum}</b></span>${htmlPips(e.libreEnergia)}
      <span class="sub-e">${e.libreEnergia}/${e.energiaMax} · llegás hasta <b>${e.alcance}</b> casilla${e.alcance === 1 ? "" : "s"} (zona sombreada)</span>
    </div>${e.libreEnergia < costoMover(1) ? `<p class="aviso-encima">😮‍💨 ${e.libreEnergia === 0 ? "Sin energía" : `Con ${e.libreEnergia} de energía`}: moverte 1 casilla gasta ${costoMover(1)}, así que vas cansado (pesás menos y −2 en los duelos). Si descansás, el #${e.libreNum} queda con ${Math.min(e.energiaMax, e.libreEnergia + 2)}.</p>` : ""}`;

  let paso;
  if (!modoDef) {
    paso = `<h2>¿Qué hace tu defensor?</h2>
      ${energiaHtml}
      <div class="acciones-def">
        <button class="btn-accion" id="btn-presionar" ${e.puedePresionar ? "" : "disabled"}><b>✋ Presionar <em class="gasto">−${e.costoPresion}⚡</em></b><span>${e.puedePresionar
          ? `Al de la pelota. Se resuelve ya.${cansadoPresion ? " <b>Vas cansado.</b>" : ""}<br>${efectosPresion}`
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
    let efectos = e.puedePresionar ? `si presionás ${pct(o.siPresiona)}%` : "no llegás a presionar";
    if (o.tipo === "tiro") {
      efectos = !o.enArea ? "de afuera del área la presión no cuenta"
        : o.presionTarde ? "estás a 2 casillas: si presionás llegás tarde"
        : `si presionás ${pct(o.siPresiona)}%`;
      if (o.frente) efectos += ` · si protegés ${nombreZona(o.frente)} tapás el recto (−1 si patea ahí)`;
    }
    if (o.siMarca != null) efectos += ` · si lo marcás ${pct(o.siMarca)}%`;
    if (o.siProtege != null) efectos += ` · si protegés ${o.zonaNombre} ${pct(o.siProtege)}%`;
    d.innerHTML = `<span class="n">${o.i + 1}</span>
      <span><div class="titulo">Rojo puede ${esc(o.texto)}</div><div class="det">${detalleCobertura(o)}${o.offside ? "" : " — " + efectos}</div></span>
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

  // 1) el defensor libre va a marcar / proteger, descansa en su lugar, o se le tira encima al de la pelota
  const gasto = j.cansado ? "😮‍💨 cansado" : j.costo > 0 ? `−${j.costo}⚡` : "";
  if (j.defensa === "descansar") {
    defensor.classList.add("descansa");
    cartel("😴 Descansa +1⚡", px(j.defensaZona, 10, -22), `mini-cartel ${df}`);
  } else if (j.defensaZona) {
    poner(defensor, px(j.defensaZona, 14, 12));
    cartel((j.defensa === "marcar" ? "Marca" : "Protege") + (gasto ? ` ${gasto}` : ""), px(j.defensaZona, 14, -18), `mini-cartel ${df}`);
  } else if (j.tarde) {
    // estaba a 2 casillas: sale a presionar pero llega tarde (queda a mitad de camino hasta que patea)
    const a = px(inicioLibre), b = px(j.desde);
    poner(defensor, { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 });
    cartel("Sale a presionar…" + (gasto ? ` ${gasto}` : ""), { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 - 28 }, `mini-cartel ${df}`);
  } else {
    defensor.classList.add("presiona");
    poner(defensor, px(j.desde, 4, 4));
    cartel("¡Presiona!" + (gasto ? ` ${gasto}` : ""), px(j.desde, 0, -34), `mini-cartel ${df}`);
  }
  await esperar(500);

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
  } else if (j.tipo === "pase" && j.corteEn) {
    // lo corta el defensor que estaba en el camino: la pelota no llega
    if (j.defensa === "presionar") poner(defensor, px(j.desde, 2, 2));
    const fichasCorte = [...celda(j.corteEn).querySelectorAll(`.ficha.${df}`)];
    pelota.classList.add("vuela");
    let p = px(j.corteEn, 0, -10);
    if (igual(j.defensaZona, j.corteEn)) p = posDe(defensor);
    else if (fichasCorte.length) {
      const fr = fichasCorte[0].getBoundingClientRect();
      p = { x: fr.left - R.left + fr.width / 2, y: fr.top - R.top + fr.height / 2 };
    }
    poner(pelota, { x: p.x + 4, y: p.y - 16 });
    await esperar(600);
    fichasCorte.forEach((f) => f.classList.add("en-duelo"));
    if (igual(j.defensaZona, j.corteEn)) defensor.classList.add("en-duelo");
    cartel(`¡Intercepta ${nombreEq(1 - j.atacante)} en el camino!`, px(j.corteEn, 0, -36), `resultado ${df}`);
    await esperar(1000);
  } else if (j.tipo === "pase" && j.resultado === "offside") {
    pelota.classList.add("vuela");
    poner(pelota, px(d, 0, -10));
    await esperar(600);
    cartel("🚩 ¡Fuera de juego!", px(d, 0, -36), "libre");
    await esperar(800);
    cartel(`Tiro libre ${nombreEq(1 - j.atacante)}`, px(d, 0, 30), `resultado ${df}`);
    await esperar(700);
  } else if (j.tipo === "pase") {
    if (j.defensa === "presionar") poner(defensor, px(j.desde, 2, 2));
    pelota.classList.add("vuela");
    poner(pelota, px(d, 0, -10));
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
    if (j.defensa === "presionar" && !j.tarde) poner(defensor, px(j.desde, 2, -10));
    pelota.classList.add("vuela");
    poner(pelota, { x: R.width / 2, y: yArco });
    if (j.tarde) {
      // termina de llegar cuando la pelota ya salio
      await esperar(250);
      poner(defensor, px(j.desde, 4, 4));
      cartel("⏱ Llega tarde", px(j.desde, 0, -34), "mini-cartel libre");
    }
    await tiroDeFrente(j, capa, R);
    // el arquero del que defiende se tira: ataja o queda vencido
    const arquero = document.querySelector(`.arco.${j.atacante === 0 ? "arriba" : "abajo"} .arquero`);
    if (arquero) {
      arquero.classList.remove("ataja", "vencido");
      void arquero.offsetWidth;
      arquero.classList.add(j.resultado === "gol" ? "vencido" : "ataja");
      setTimeout(() => arquero.classList.remove("ataja", "vencido"), 1600);
    }
    await esperar(650);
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
 */
async function tiroDeFrente(j, capa, R) {
  if (j.zonaTiro < 0) return;
  const info = { cruzada: j.colCruzada, recta: 2 - j.colCruzada, tapadas: j.tapadas || [] };
  const caja = nodo("div", "arco-anim");
  caja.innerHTML = svgArco(info);
  caja.style.top = j.atacante === 0 ? "4%" : "auto";
  caja.style.bottom = j.atacante === 0 ? "auto" : "4%";
  capa.appendChild(caja);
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
    : j.zonaArquero % 3 === j.zonaTiro % 3 ? "Adivinó el lado (+1)" : lejos && gol ? "Se tiró al otro palo" : "No adivinó";
  caja.insertAdjacentHTML("beforeend", `<div class="arco-res ${gol ? "gol" : "ataja"}">${gol ? "¡Adentro!" : "¡La ataja!"}<small>${adivino}</small></div>`);
  // atajada: la pelota se queda donde pateo y el guante va a buscarla (aunque no haya adivinado la zona)
  if (!gol) guantes.style.transform = `translate(${d.x}px, ${d.y - 6}px)`;
  await esperar(1200);
  caja.classList.add("sale");
  await esperar(250);
  caja.remove();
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
function ayudaCentro(o) {
  if (!o) return ayudaDef(null);
  let t = `Centro a ${o.zonaNombre}${o.lejos ? " (lejos: −1)" : ""}${o.costoAtk ? ` · ${textoGastoAtk(o)}` : ""}: `;
  if (o.offside) t += `🚩 el #${o.vaAtk.num} que iría a buscarlo está en offside: tiro libre para el rival.`;
  else if (!o.vaAtk) t += "no llega ningún compañero: la pelota sería del rival.";
  else {
    t += `va el #${o.vaAtk.num} (desde ${nombreZona(o.vaAtk.zona)}${mismaZona(o.vaAtk.zona, o.zona) ? ", ya está ahí: +2" : ""})`;
    t += o.vaDef ? ` contra el #${o.vaDef.num} (desde ${nombreZona(o.vaDef.zona)}${mismaZona(o.vaDef.zona, o.zona) ? ", ya está ahí: +2" : ""}): duelo aéreo el turno que viene.`
      : ": no llega ningún defensor, la recibe solo.";
    if (o.area) t += " Al área puede salir el arquero a cortarlo (1 de cada 4).";
    t += ` Chance de quedártela: ${pct(o.prob)}%.`;
  }
  ayudaDef(t);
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
    const f = ficha(df, { chica: true, camiseta: d.num, badge: "M", title: `#${d.num}: marca al que está en esa casilla` });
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
    elegirEnArco(cont, { cruzada: a.cruzada, recta: a.recta, tapadas: [] }, "tiro", (t) => {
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
    elegirEnArco(cont, { cruzada: a.cruzada, recta: a.recta, tapadas: [] }, "atajada", (t) => {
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
          ayuda.textContent = `Al #${a.num}: ${a.pegados ? `${a.pegados} rival${a.pegados > 1 ? "es" : ""} pegado${a.pegados > 1 ? "s" : ""}` : "nadie lo marca (+2 en el salto)"} → necesitás ${a.umbral} (${pct(a.prob)}%)`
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

// ---------------------------------------------------------------- inicio
document.addEventListener("keydown", (ev) => {
  if (ev.key === "Escape" && modoDef) cambiarModo(null);
  if (ev.key === "Escape" && modoAtk) cambiarModoAtk(null);
});
$("#btn-nuevo").onclick = () => accion("/api/nuevo");
$("#btn-revancha").onclick = () => accion("/api/nuevo");
accion("/api/estado");
