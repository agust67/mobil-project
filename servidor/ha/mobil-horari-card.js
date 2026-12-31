/**
 * Targeta de HA per triar horaris amb barres: una fila per dia i dos extrems que s'arrosseguen.
 * Va a /config/www/mobil/ i es carrega com a recurs (/local/mobil/mobil-horari-card.js, mòdul).
 *
 * type: custom:mobil-horari-card
 * title: Mode nit
 * des_de: 12        # hora on comença la barra
 * hores: 24         # quantes hores ocupa
 * color: "#3f51b5"
 * files:
 *   - nom: Dl
 *     inici: input_datetime.…
 *     fi: input_datetime.…
 *     actiu: input_boolean.…   # opcional: tocar el nom del dia l'activa o el desactiva
 *     inactiu: input_boolean.… # opcional, al revés: encès vol dir que aquell dia no n'hi ha
 *
 * Els extrems van de 15 en 15 minuts. Tocar l'hora obre el quadre de HA per posar-la exacta.
 * Amb els dos extrems junts, aquell dia no n'hi ha.
 */
const PAS = 15;
const DIA = 1440;

class MobilHorariCard extends HTMLElement {
  setConfig(config) {
    if (!Array.isArray(config.files) || !config.files.length) throw new Error("Falten les files");
    this._config = { des_de: 0, hores: 24, color: "var(--primary-color)", ...config };
    this._origen = this._config.des_de * 60;
    this._llarg = this._config.hores * 60;
    this._pendents = {};
    this._pintarTot();
  }

  set hass(hass) {
    this._hass = hass;
    if (!this._arrossega) this._actualitzar();
  }

  getCardSize() {
    return 2 + Math.ceil(this._config.files.length * 0.7);
  }

  _pintarTot() {
    const c = this._config;
    const arrel = this.shadowRoot || this.attachShadow({ mode: "open" });
    const pas = c.hores > 16 ? 3 : 2;
    let marques = "";
    for (let h = 0; h <= c.hores; h += pas) {
      marques += `<span style="left:${(h / c.hores) * 100}%">${(c.des_de + h) % 24}</span>`;
    }
    arrel.innerHTML = `
      <style>
        ha-card { padding: 12px 16px 14px; }
        h2 { margin: 0 0 6px; font-size: var(--ha-card-header-font-size, 24px); font-weight: 400; }
        .fila, .eix, .peu { display: grid; grid-template-columns: ${c.files.some((f) => f.nom.length > 3) ? 58 : 38}px 1fr 92px; gap: 14px; align-items: center; }
        .fila { height: 38px; }
        .eix { height: 16px; font-size: 11px; color: var(--secondary-text-color); }
        .eix div { position: relative; height: 100%; }
        .eix span { position: absolute; transform: translateX(-50%); }
        button { font: inherit; border: 0; background: none; color: var(--primary-text-color); cursor: pointer; padding: 0; }
        .dia { height: 28px; border-radius: 14px; font-weight: 500; cursor: default; }
        .dia.tria { cursor: pointer; background: var(--divider-color); color: var(--secondary-text-color); }
        .dia.tria.ences { background: var(--color); color: #fff; }
        .barra { position: relative; height: 10px; border-radius: 5px; background: var(--divider-color); }
        .tram { position: absolute; top: 0; bottom: 0; border-radius: 5px; background: var(--color); }
        .extrem { position: absolute; top: 50%; width: 34px; height: 36px; margin: -18px 0 0 -17px;
                  touch-action: none; cursor: ew-resize; outline: none; }
        .extrem::after { content: ""; position: absolute; inset: 9px 8px; border-radius: 9px; background: #fff;
                         border: 3px solid var(--color); box-sizing: border-box; box-shadow: 0 1px 3px rgba(0,0,0,.35); }
        .extrem:focus-visible::after { box-shadow: 0 0 0 4px color-mix(in srgb, var(--color) 35%, transparent); }
        .hores { text-align: right; white-space: nowrap; font-size: 14px; font-variant-numeric: tabular-nums; }
        .apagada .barra, .apagada .hores { opacity: .35; }
        .peu { grid-template-columns: 1fr auto auto; gap: 8px; margin-top: 8px; font-size: 13px; color: var(--secondary-text-color); }
        .peu button { border: 1px solid var(--divider-color); border-radius: 14px; padding: 5px 12px; font-size: 13px; }
        .peu button.segur { background: var(--color); color: #fff; }
      </style>
      <ha-card style="--color:${c.color}">
        ${c.title ? `<h2></h2>` : ""}
        <div class="eix"><i></i><div>${marques}</div><i></i></div>
        <div class="files"></div>
        ${c.files.length > 2 ? `<div class="peu"><span></span><button data-a="feiners">Dl a Dv</button><button data-a="tots">Tots</button></div>` : ""}
      </ha-card>`;
    if (c.title) arrel.querySelector("h2").textContent = c.title;
    const files = arrel.querySelector(".files");
    this._files = c.files.map((conf) => {
      const fila = document.createElement("div");
      fila.className = "fila";
      fila.innerHTML = `
        <button class="dia"></button>
        <div class="barra"><div class="tram"></div>
          <div class="extrem" data-e="inici" role="slider" tabindex="0"></div>
          <div class="extrem" data-e="fi" role="slider" tabindex="0"></div></div>
        <div class="hores"><button data-h="inici"></button><span></span><button data-h="fi"></button></div>`;
      files.append(fila);
      const f = { conf, fila, inici: 0, fi: 0 };
      const dia = fila.querySelector(".dia");
      dia.textContent = conf.nom;
      const interruptor = conf.actiu || conf.inactiu;
      if (interruptor) {
        dia.classList.add("tria");
        dia.onclick = () => this._hass.callService("input_boolean", "toggle", { entity_id: interruptor });
      }
      fila.querySelectorAll("[data-h]").forEach((b) => {
        b.setAttribute("aria-label", `${conf.nom} ${b.dataset.h}`);
        b.onclick = () => this.dispatchEvent(new CustomEvent("hass-more-info", {
          bubbles: true, composed: true, detail: { entityId: conf[b.dataset.h] },
        }));
      });
      fila.querySelectorAll(".extrem").forEach((e) => {
        e.setAttribute("aria-label", `${conf.nom} ${e.dataset.e}`);
        e.onpointerdown = (ev) => this._agafar(ev, f, e);
        e.onkeydown = (ev) => {
          const d = { ArrowLeft: -PAS, ArrowRight: PAS }[ev.key];
          if (!d) return;
          ev.preventDefault();
          this._moure(f, e.dataset.e, f[e.dataset.e] + d);
          this._desar(f, e.dataset.e);
        };
      });
      return f;
    });
    const peu = arrel.querySelector(".peu");
    if (peu) {
      peu.querySelector("span").textContent = `Copia l'horari de ${c.files[0].nom} a:`;
      peu.querySelectorAll("button").forEach((b) => (b.onclick = () => this._copiar(b)));
    }
  }

  /** Text «HH:MM» → minuts des del principi de la barra. */
  _aPosicio(text) {
    const [h, m] = text.split(":").map(Number);
    return (h * 60 + m - this._origen + DIA) % DIA;
  }

  _aHora(posicio) {
    const t = (posicio + this._origen) % DIA;
    return `${String(Math.floor(t / 60)).padStart(2, "0")}:${String(t % 60).padStart(2, "0")}`;
  }

  _hora(entitat) {
    const pendent = this._pendents[entitat];
    const estat = this._hass.states[entitat]?.state;
    if (pendent) {
      if (estat?.startsWith(pendent.hora) || Date.now() > pendent.fins) delete this._pendents[entitat];
      else return pendent.hora;
    }
    return /^\d\d:\d\d/.test(estat || "") ? estat.slice(0, 5) : null;
  }

  _actualitzar() {
    if (!this._hass || !this._files) return;
    for (const f of this._files) {
      const inici = this._hora(f.conf.inici);
      const fi = this._hora(f.conf.fi);
      f.valida = !!(inici && fi);
      if (f.valida) {
        f.inici = this._aPosicio(inici);
        f.fi = this._aPosicio(fi);
        // Acabar just al principi de la barra vol dir al final (12:00 → 12:00 de l'endemà).
        if (f.fi === 0 && f.inici > 0) f.fi = DIA;
      }
      const es = (entitat) => this._hass.states[entitat]?.state === "on";
      const ences = f.conf.actiu ? es(f.conf.actiu) : !es(f.conf.inactiu);
      f.fila.classList.toggle("apagada", !ences || !f.valida);
      f.fila.querySelector(".dia").classList.toggle("ences", ences);
      if (f.conf.actiu || f.conf.inactiu) f.fila.querySelector(".dia").setAttribute("aria-pressed", ences);
      this._pintar(f);
    }
  }

  _pintar(f) {
    const pc = (p) => Math.min(100, Math.max(0, (p / this._llarg) * 100));
    const [a, b] = [pc(f.inici), pc(f.fi)];
    const tram = f.fila.querySelector(".tram");
    tram.style.left = `${a}%`;
    tram.style.width = `${Math.max(0, b - a)}%`;
    f.fila.querySelector('[data-e="inici"]').style.left = `${a}%`;
    f.fila.querySelector('[data-e="fi"]').style.left = `${b}%`;
    const cap = f.inici === f.fi;
    f.fila.querySelector('[data-h="inici"]').textContent = !f.valida ? "—" : cap ? "cap" : this._aHora(f.inici);
    f.fila.querySelector(".hores span").textContent = f.valida && !cap ? "–" : "";
    f.fila.querySelector('[data-h="fi"]').textContent = f.valida && !cap ? this._aHora(f.fi) : "";
    for (const e of ["inici", "fi"]) {
      f.fila.querySelector(`[data-e="${e}"]`).setAttribute("aria-valuetext", this._aHora(f[e]));
    }
  }

  _moure(f, extrem, posicio) {
    // El màxim és l'últim quart de la barra que encara és una hora diferent de l'inici.
    const maxim = Math.min(this._llarg, DIA - (extrem === "inici" ? PAS : 0));
    let p = Math.min(maxim, Math.max(0, Math.round(posicio / PAS) * PAS));
    p = extrem === "inici" ? Math.min(p, f.fi) : Math.max(p, f.inici);
    f[extrem] = p;
    this._pintar(f);
  }

  _agafar(ev, f, element) {
    if (!f.valida || ev.button > 0) return;
    ev.preventDefault();
    element.setPointerCapture(ev.pointerId);
    this._arrossega = true;
    const amplada = f.fila.querySelector(".barra").getBoundingClientRect().width;
    const x0 = ev.clientX;
    let extrem = element.dataset.e;
    let abans = f[extrem];
    let decidit = f.inici !== f.fi;
    element.onpointermove = (e) => {
      const dx = e.clientX - x0;
      // Si els dos extrems són junts, la direcció diu quin es mou.
      if (!decidit) {
        if (Math.abs(dx) < 3) return;
        extrem = dx < 0 ? "inici" : "fi";
        abans = f[extrem];
        decidit = true;
      }
      this._moure(f, extrem, abans + (dx / amplada) * this._llarg);
    };
    const deixar = (desar) => {
      element.onpointermove = element.onpointerup = element.onpointercancel = null;
      this._arrossega = false;
      if (desar && f[extrem] !== abans) this._desar(f, extrem);
      else this._actualitzar();
    };
    element.onpointerup = () => deixar(true);
    element.onpointercancel = () => deixar(false);
  }

  _desar(f, extrem) {
    this._posar(f.conf[extrem], this._aHora(f[extrem]));
  }

  _posar(entitat, hora) {
    // Fins que HA ho confirma, es veu el valor nou; si falla, torna el d'abans.
    this._pendents[entitat] = { hora, fins: Date.now() + 5000 };
    Promise.resolve(this._hass.callService("input_datetime", "set_datetime", { entity_id: entitat, time: `${hora}:00` }))
      .catch(() => {
        delete this._pendents[entitat];
        this._actualitzar();
      });
  }

  /** Copia l'horari del primer dia. Demana un segon toc, per no fer-ho sense voler. */
  _copiar(boto) {
    const text = boto.dataset.a === "feiners" ? "Dl a Dv" : "Tots";
    if (!boto.classList.contains("segur")) {
      boto.classList.add("segur");
      boto.textContent = "Segur?";
      boto.espera = setTimeout(() => {
        boto.classList.remove("segur");
        boto.textContent = text;
      }, 3000);
      return;
    }
    clearTimeout(boto.espera);
    boto.classList.remove("segur");
    boto.textContent = text;
    const [primer, ...resta] = this._files;
    if (!primer.valida) return;
    const desti = boto.dataset.a === "feiners" ? resta.slice(0, 4) : resta;
    for (const f of desti) {
      this._posar(f.conf.inici, this._aHora(primer.inici));
      this._posar(f.conf.fi, this._aHora(primer.fi));
    }
    this._actualitzar();
  }
}

customElements.define("mobil-horari-card", MobilHorariCard);
