/**
 * Targeta de HA amb les icones de les apps del mòbil: un toc activa o bloqueja cada app.
 * Va a /config/www/mobil/ i es carrega com a recurs (/local/mobil/mobil-apps-card.js, mòdul).
 *
 * type: custom:mobil-apps-card
 * mode: activa      # activa, nit, escola o joc → input_boolean.mobil_<mode>_<app>
 * title: Apps activades
 * text: Explicació curta
 *
 * La llista d'apps surt de /local/mobil/cataleg.json, que arriba del LXC 108 amb les icones
 * (script.mobil_baixar_icones). Una app nova encara no té interruptors: surt amb un «+» i, en
 * tocar-la, la targeta els crea (cal ser administrador de HA). Neix activada, però bloquejada de
 * nit i a l'escola fins que es digui una altra cosa.
 */
const CATALEG = "/local/mobil/cataleg.json";
const CANVI = "mobil-cataleg-nou";
// Apps que ja tenien un lloc a la graella; les altres van al darrere, en l'ordre del catàleg.
const ORDRE = ("xat camera galeria fotos musica videos audiollibres sons navegador rellotge calculadora calendari " +
  "notes fitxers dibuix temps radar mapes traductor diccionari monedes anki escacs unblockjam braincup " +
  "llanterna fons com_funciona").split(" ");

let cataleg = null;

/** Baixa la llista una sola vegada per a totes les targetes. */
function llegirCataleg(deNou = false) {
  if (!cataleg || deNou) {
    cataleg = fetch(`${CATALEG}?t=${Date.now()}`, { cache: "no-store" }).then((r) => {
      if (!r.ok) throw new Error(r.status);
      return r.json();
    }).then((apps) => {
      const lloc = (a) => (ORDRE.indexOf(a.id) + 1 || ORDRE.length + 1);
      return apps.map((a, i) => [a, i]).sort(([a, i], [b, j]) => lloc(a) - lloc(b) || i - j).map(([a]) => a);
    });
    cataleg.catch(() => (cataleg = null));
  }
  return cataleg;
}

class MobilAppsCard extends HTMLElement {
  setConfig(config) {
    if (!["activa", "nit", "escola", "joc"].includes(config.mode)) throw new Error("mode: activa, nit, escola o joc");
    this._config = config;
    const arrel = this.shadowRoot || this.attachShadow({ mode: "open" });
    arrel.innerHTML = `
      <style>
        ha-card { padding: 12px 16px 14px; }
        h2 { margin: 0; font-size: 18px; font-weight: 500; }
        p { margin: 4px 0 10px; font-size: 14px; color: var(--secondary-text-color); }
        .apps { display: grid; grid-template-columns: repeat(5, 1fr); gap: 6px; }
        button { font: inherit; color: inherit; border: 0; background: none; padding: 0; cursor: pointer; }
        .app { position: relative; border-radius: 12px; }
        .app:focus-visible { outline: 2px solid var(--primary-color); }
        .app img { display: block; width: 100%; aspect-ratio: 24 / 25; }
        .app.gris img { filter: grayscale(100%) opacity(30%); }
        .app.nova::after { content: "+"; position: absolute; top: 0; right: 4%; width: 22px; height: 22px; border-radius: 11px;
                           background: var(--primary-color); color: #fff; font-weight: 700; line-height: 22px; text-align: center; }
        .app.creant { opacity: .4; pointer-events: none; }
        .noves { margin-top: 10px; border: 1px solid var(--divider-color); border-radius: 14px; padding: 5px 12px; font-size: 13px; }
        [hidden] { display: none; }
      </style>
      <ha-card><h2></h2><p></p><div class="apps"></div>
        <button class="noves" ${config.mode === "activa" ? "" : "hidden"}>Carrega les apps noves</button></ha-card>`;
    arrel.querySelector("h2").textContent = config.title || "";
    arrel.querySelector("p").textContent = config.text || "";
    arrel.querySelector(".noves").onclick = (ev) => this._carregar(ev.currentTarget);
    this._caixa = arrel.querySelector(".apps");
    this._botons = [];
    if (this.isConnected) this._pintar();
  }

  set hass(hass) {
    this._hass = hass;
    this._actualitzar();
  }

  connectedCallback() {
    this._enCanviar = () => this._pintar();
    window.addEventListener(CANVI, this._enCanviar);
    this._pintar();
  }

  disconnectedCallback() {
    window.removeEventListener(CANVI, this._enCanviar);
  }

  getCardSize() {
    return 7;
  }

  async _pintar() {
    if (!this._caixa) return;
    let apps;
    try {
      apps = await llegirCataleg();
    } catch (e) {
      this._botons = [];
      this._caixa.textContent = "";
      this.shadowRoot.querySelector("p").textContent =
        "Encara no hi ha la llista d'apps. Prem «Carrega les apps noves» a la targeta «Apps activades».";
      return;
    }
    this.shadowRoot.querySelector("p").textContent = this._config.text || "";
    this._botons = apps.map((app) => {
      const boto = document.createElement("button");
      boto.className = "app";
      boto.setAttribute("aria-label", app.nom);
      const imatge = document.createElement("img");
      imatge.alt = app.nom;
      imatge.src = `/local/mobil/${encodeURIComponent(app.id)}.svg?v=${app.v}`;
      boto.append(imatge);
      boto.onclick = () => this._tocar(app, boto);
      return { app, boto };
    });
    this._caixa.replaceChildren(...this._botons.map((b) => b.boto));
    this._actualitzar();
  }

  _estat(mode, app) {
    return this._hass?.states[`input_boolean.mobil_${mode}_${app.id}`]?.state;
  }

  _actualitzar() {
    if (!this._hass || !this._botons) return;
    const { mode } = this._config;
    // Als modes, l'interruptor encès bloqueja; en gris sempre vol dir «no es pot fer servir».
    const color = mode === "nit" || mode === "escola" ? "off" : "on";
    for (const { app, boto } of this._botons) {
      const estat = this._estat(mode, app);
      const nova = mode === "activa" && estat === undefined;
      boto.hidden = estat === undefined && !nova;
      boto.classList.toggle("nova", nova);
      boto.classList.toggle("gris", estat !== color);
      boto.setAttribute("aria-pressed", String(estat === color));
    }
  }

  async _tocar(app, boto) {
    if (this._estat(this._config.mode, app) !== undefined) {
      this._hass.callService("input_boolean", "toggle", { entity_id: `input_boolean.mobil_${this._config.mode}_${app.id}` });
      return;
    }
    boto.classList.add("creant");
    try {
      // «activa» va l'última: si alguna cosa falla, l'app continua sortint amb el «+».
      await this._crear("nit", app, `Mòbil · nit bloqueja ${app.nom}`, true);
      await this._crear("escola", app, `Mòbil · escola bloqueja ${app.nom}`, true);
      // Les apps pròpies del Llançador i les del sistema no poden comptar com a joc (joc: null).
      if (app.joc !== null) await this._crear("joc", app, `Mòbil · joc ${app.nom}`, app.joc);
      await this._crear("activa", app, `Mòbil · ${app.nom}`, true);
    } catch (e) {
      this._avisar(`No s'ha pogut afegir ${app.nom}: ${e.message || e.code || e}`);
    }
    boto.classList.remove("creant");
  }

  /** Crea un interruptor si no hi és. L'identificador surt del nom, i per això després se'n canvia el nom. */
  async _crear(mode, app, nom, ences) {
    const id = `mobil_${mode}_${app.id}`;
    const entitat = `input_boolean.${id}`;
    if (!this._hass.states[entitat]) {
      const creat = await this._hass.callWS({ type: "input_boolean/create", name: id });
      if (creat.id !== id) {
        await this._hass.callWS({ type: "input_boolean/delete", input_boolean_id: creat.id });
        throw new Error(`l'identificador ${id} ja està ocupat`);
      }
      for (let i = 0; !this._hass.states[entitat]; i++) {
        if (i === 50) throw new Error(`HA no ha creat ${entitat}`);
        await new Promise((fet) => setTimeout(fet, 100));
      }
      await this._hass.callWS({ type: "input_boolean/update", input_boolean_id: id, name: nom });
    }
    if (ences) await this._hass.callService("input_boolean", "turn_on", { entity_id: entitat });
  }

  async _carregar(boto) {
    boto.disabled = true;
    try {
      await this._hass.callService("script", "mobil_baixar_icones", {});
      const apps = await llegirCataleg(true);
      window.dispatchEvent(new Event(CANVI));
      const noves = apps.filter((a) => this._estat("activa", a) === undefined).length;
      this._avisar(noves ? `Apps noves: ${noves}. Toca les que tenen un «+».` : "No hi ha cap app nova.");
    } catch (e) {
      this._avisar(`No s'ha pogut carregar la llista: ${e.message || e.code || e}`);
    }
    boto.disabled = false;
  }

  _avisar(message) {
    this.dispatchEvent(new CustomEvent("hass-notification", { bubbles: true, composed: true, detail: { message } }));
  }
}

customElements.define("mobil-apps-card", MobilAppsCard);
window.customCards = window.customCards || [];
window.customCards.push({ type: "mobil-apps-card", name: "Mòbil · apps", description: "Apps del mòbil amb icones" });
