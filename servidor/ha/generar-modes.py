#!/usr/bin/env python3
"""Genera paquet-mobil-modes.yaml, targeta-mobil-modes.yaml i les icones SVG.

Si s'afegeix una app: afegir-la a APPS, executar-ho i copiar els fitxers a HA.
Ús: python3 servidor/ha/generar-modes.py
"""
import re
from pathlib import Path

AQUI = Path(__file__).parent
DRAWABLE = AQUI.parents[1] / "llancador/app/src/main/res/drawable"

# id del catàleg → (nom, icona mdi). L'ordre és el de les graelles.
APPS = {
    "xat": ("Xat", "chat"), "camera": ("Càmera", "camera"), "galeria": ("Galeria", "image-multiple"),
    "fotos": ("Fotos", "image-album"), "musica": ("Música", "music"), "videos": ("Vídeos", "play-box-multiple"),
    "audiollibres": ("Audiollibres", "book-music"), "sons": ("Sons", "waves"),
    "navegador": ("Navegador", "web"), "rellotge": ("Rellotge", "clock-outline"),
    "calculadora": ("Calculadora", "calculator"), "calendari": ("Calendari", "calendar"),
    "notes": ("Notes", "note-text-outline"), "fitxers": ("Fitxers", "folder"), "dibuix": ("Dibuix", "draw"),
    "temps": ("El temps", "weather-partly-cloudy"), "radar": ("Radar", "radar"), "mapes": ("Mapes", "map"),
    "traductor": ("Traductor", "translate"), "diccionari": ("Diccionari", "book-alphabet"),
    "monedes": ("Monedes", "currency-eur"), "anki": ("AnkiDroid", "cards-outline"),
    "escacs": ("Escacs", "chess-knight"), "unblockjam": ("Unblock Jam", "puzzle"), "braincup": ("Braincup", "brain"),
}
JOCS = ["escacs", "unblockjam", "braincup"]
# Apps que poden comptar com a joc: totes menys les del sistema i el navegador (que té els seus minuts).
NO_JOC = ["rellotge", "calculadora", "camera", "navegador", "fitxers"]
DIES = ["dilluns", "dimarts", "dimecres", "dijous", "divendres", "dissabte", "diumenge"]
FEINERS = DIES[:5]
# Icones pròpies (SVG): drawables del Llançador, i dues de dibuixades aquí.
DEL_LLANCADOR = ["rellotge", "calculadora", "camera"]
PROPIES = {
    "navegador": ("#5AC8B8", "#0B7A75", "M12,2a10,10 0,1 0,0 20a10,10 0,1 0,0 -20zM18.9,8h-2.95c-0.32,-1.25 -0.78,-2.45 -1.38,-3.56 "
                  "1.84,0.63 3.37,1.91 4.33,3.56zM12,4.04c0.83,1.2 1.48,2.53 1.91,3.96h-3.82c0.43,-1.43 1.08,-2.76 1.91,-3.96z"
                  "M4.26,14c-0.16,-0.64 -0.26,-1.31 -0.26,-2s0.1,-1.36 0.26,-2h3.38c-0.08,0.66 -0.14,1.32 -0.14,2s0.06,1.34 0.14,2z"
                  "M5.08,16h2.95c0.32,1.25 0.78,2.45 1.38,3.56 -1.84,-0.63 -3.37,-1.9 -4.33,-3.56zM8.03,8h-2.95c0.96,-1.66 2.49,-2.93 "
                  "4.33,-3.56 -0.6,1.11 -1.06,2.31 -1.38,3.56zM12,19.96c-0.83,-1.2 -1.48,-2.53 -1.91,-3.96h3.82c-0.43,1.43 -1.08,2.76 "
                  "-1.91,3.96zM14.34,14h-4.68c-0.09,-0.66 -0.16,-1.32 -0.16,-2s0.07,-1.35 0.16,-2h4.68c0.09,0.65 0.16,1.32 0.16,2s-0.07,"
                  "1.34 -0.16,2zM14.59,19.56c0.6,-1.11 1.06,-2.31 1.38,-3.56h2.95c-0.96,1.65 -2.49,2.93 -4.33,3.56zM16.36,14c0.08,-0.66 "
                  "0.14,-1.32 0.14,-2s-0.06,-1.34 -0.14,-2h3.38c0.16,0.64 0.26,1.31 0.26,2s-0.1,1.36 -0.26,2z"),
    "fitxers": ("#FFD166", "#E09F1F", "M10,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8z"),
}


def svg(dalt, baix, cami):
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 192 192">\n'
        f'  <linearGradient id="f" x2="0" y2="1"><stop stop-color="{dalt}"/><stop offset="1" stop-color="{baix}"/></linearGradient>\n'
        '  <rect width="192" height="192" rx="54" fill="url(#f)"/>\n'
        f'  <path transform="translate(42 42) scale(4.5)" fill="#fff" fill-rule="evenodd" d="{cami}"/>\n</svg>\n'
    )


def icones():
    for app in DEL_LLANCADOR:
        fons = (DRAWABLE / f"fons_icona_{app}.xml").read_text()
        dalt, baix = (re.search(rf'{c}Color="#FF(\w+)"', fons)[1] for c in ("start", "end"))
        cami = re.search(r'pathData="([^"]+)"', (DRAWABLE / f"ic_{app}.xml").read_text())[1]
        yield app, svg("#" + dalt, "#" + baix, cami)
    for app, (dalt, baix, cami) in PROPIES.items():
        yield app, svg(dalt, baix, cami)


CAP = """# GENERAT per servidor/ha/generar-modes.py: no editar a mà.
# Paquet de HA del mòbil: apps activades, mode nit i mode escola per dia, i temps de joc.
# Va a /config/packages/mobil_modes.yaml, al costat dels altres (HA els ajunta).
# Sense «initial» a propòsit: així HA recorda el que es posi al panell.
"""


def interruptor(nom, text, icona):
    return f"  {nom}:\n    name: {text}\n    icon: mdi:{icona}\n"


def paquet():
    s = CAP + "\ninput_boolean:\n"
    for prefix, titol, apps in (
        ("activa", "Mòbil · {}", APPS), ("nit", "Mòbil · nit bloqueja {}", APPS),
        ("escola", "Mòbil · escola bloqueja {}", APPS), ("joc", "Mòbil · joc {}", [a for a in APPS if a not in NO_JOC]),
    ):
        s += {"activa": "  # Apps activades al mòbil.\n", "nit": "  # Apps bloquejades al mode nit.\n",
              "escola": "  # Apps bloquejades al mode escola.\n",
              "joc": "  # Apps que gasten temps de joc.\n"}[prefix]
        for app in apps:
            s += interruptor(f"mobil_{prefix}_{app}", titol.format(APPS[app][0]), APPS[app][1])
    s += "  # Dies que hi ha escola.\n"
    for dia in DIES:
        s += interruptor(f"mobil_escola_dia_{dia}", f"Mòbil · escola {dia}", "school")
    # Al revés que l'escola a propòsit: apagat (com neixen) vol dir que el mode nit funciona.
    s += "  # Dies sense mode nit, i dies sense navegador (encès = no n'hi ha).\n"
    for dia in DIES:
        s += interruptor(f"mobil_nit_sense_{dia}", f"Mòbil · sense mode nit {dia}", "weather-night")
    for tipus, nom in (("feiners", "feiners"), ("cap_setmana", "cap de setmana")):
        s += interruptor(f"mobil_navegador_sense_{tipus}", f"Mòbil · sense navegador {nom}", "web-off")
    s += "\ninput_datetime:\n"
    for mode in ("nit", "escola"):
        for dia in DIES:
            for part, text in (("inici", "comença"), ("fi", "acaba")):
                s += (f"  mobil_{mode}_{dia}_{part}:\n    name: Mòbil · {mode} {dia} {text}\n"
                      "    has_date: false\n    has_time: true\n")
    s += """  # Festius i vacances: fins a aquest dia (inclòs) no hi ha mode escola.
  mobil_sense_escola_fins:
    name: Mòbil · sense escola fins al
    has_date: true
    has_time: false
    icon: mdi:beach

input_number:
"""
    for tipus, text, maxim in (("feiners", "feiners", 180), ("cap_setmana", "cap de setmana", 240)):
        s += (f"  mobil_joc_{tipus}_minuts:\n    name: Mòbil · temps de joc {text}, minuts al dia\n"
              f"    min: 0\n    max: {maxim}\n    step: 5\n    unit_of_measurement: min\n    mode: slider\n"
              "    icon: mdi:gamepad-variant-outline\n")
    llista = "\n".join(f"            - {a}" for a in APPS if a != "navegador")
    s += f"""
# Baixa les icones del LXC 108 (les hi prepara preparar-icones) a /config/www/mobil.
shell_command:
  mobil_icones: >-
    sh -c 'mkdir -p /config/www/mobil && curl -sf --max-time 30 http://192.168.1.26/apks/icones-ha.tar.gz -o /tmp/icones-ha.tar.gz && tar -xzf /tmp/icones-ha.tar.gz -C /config/www/mobil'

script:
  mobil_baixar_icones:
    alias: Mòbil · baixar les icones de les apps
    icon: mdi:image-sync
    mode: single
    sequence:
      - action: shell_command.mobil_icones
        response_variable: resultat
      - if:
          - condition: template
            value_template: "{{{{ resultat.returncode != 0 }}}}"
        then:
          - stop: "No s'han pogut baixar les icones: {{{{ resultat.stderr }}}}"
            error: true

  mobil_avui_no_hi_ha_escola:
    alias: Mòbil · avui no hi ha escola
    icon: mdi:beach
    mode: single
    sequence:
      # Si ja hi ha unes vacances més llargues posades, no les escurça.
      - condition: template
        value_template: "{{{{ states('input_datetime.mobil_sense_escola_fins') < now().strftime('%Y-%m-%d') }}}}"
      - action: input_datetime.set_datetime
        target:
          entity_id: input_datetime.mobil_sense_escola_fins
        data:
          date: "{{{{ now().strftime('%Y-%m-%d') }}}}"

  # Fer-lo servir UNA vegada, en instal·lar aquest paquet: passa els selectors vells
  # (Apagada / Només de dia / Sempre) i l'horari de nit als interruptors nous.
  # Els dies d'escola queden apagats fins que es posin al panell.
  mobil_passar_a_modes:
    alias: Mòbil · passar els selectors als interruptors nous (un sol cop)
    icon: mdi:swap-horizontal
    mode: single
    sequence:
      - repeat:
          for_each:
{llista}
          sequence:
            - action: "input_boolean.turn_{{{{ 'on' if states('input_select.mobil_app_' ~ repeat.item) in ['Només de dia', 'Sempre'] else 'off' }}}}"
              target:
                entity_id: "input_boolean.mobil_activa_{{{{ repeat.item }}}}"
            - action: "input_boolean.turn_{{{{ 'off' if is_state('input_select.mobil_app_' ~ repeat.item, 'Sempre') else 'on' }}}}"
              target:
                entity_id: "input_boolean.mobil_nit_{{{{ repeat.item }}}}"
      - action: "input_boolean.turn_{{{{ 'on' if is_state('input_boolean.mobil_app_navegador', 'on') else 'off' }}}}"
        target:
          entity_id: input_boolean.mobil_activa_navegador
      - action: input_boolean.turn_on
        target:
          entity_id:
            - input_boolean.mobil_nit_navegador
"""
    # A l'escola, d'entrada, tot bloquejat menys el Rellotge i la Calculadora.
    for app in APPS:
        if app not in ("rellotge", "calculadora"):
            s += f"            - input_boolean.mobil_escola_{app}\n"
    for app in JOCS:
        s += f"            - input_boolean.mobil_joc_{app}\n"
    s += "      - repeat:\n          for_each:\n" + "".join(f"            - {d}\n" for d in DIES)
    s += """          sequence:
            - action: input_datetime.set_datetime
              target:
                entity_id: "input_datetime.mobil_nit_{{ repeat.item }}_inici"
              data:
                time: "{{ states('input_datetime.mode_nit_inici') }}"
            - action: input_datetime.set_datetime
              target:
                entity_id: "input_datetime.mobil_nit_{{ repeat.item }}_fi"
              data:
                time: "{{ states('input_datetime.mode_nit_fi') }}"
            - action: input_datetime.set_datetime
              target:
                entity_id: "input_datetime.mobil_escola_{{ repeat.item }}_inici"
              data:
                time: "08:00:00"
            - action: input_datetime.set_datetime
              target:
                entity_id: "input_datetime.mobil_escola_{{ repeat.item }}_fi"
              data:
                time: "17:00:00"
      - action: input_number.set_value
        target:
          entity_id: input_number.mobil_joc_feiners_minuts
        data:
          value: 30
      - action: input_number.set_value
        target:
          entity_id: input_number.mobil_joc_cap_setmana_minuts
        data:
          value: 60
"""
    return s


def graella(prefix, apps):
    # A tot arreu, gris vol dir «no es pot fer servir»: als modes, l'interruptor encès la bloqueja.
    gris, color = ("on", "off") if prefix in ("nit", "escola") else ("off", "on")
    s = "      - type: grid\n        columns: 5\n        square: false\n        cards:\n"
    for app in apps:
        # La imatge ja porta el nom a sota (preparar-icones). El filtre la pinta grisa.
        s += (f"          - type: picture-entity\n            entity: input_boolean.mobil_{prefix}_{app}\n"
              f"            image: /local/mobil/{app}.svg\n"
              "            show_state: false\n            show_name: false\n"
              f"            state_filter:\n              \"{color}\": none\n              \"{gris}\": grayscale(100%) opacity(30%)\n"
              "            tap_action:\n              action: toggle\n            hold_action:\n              action: more-info\n")
    return s


def text(contingut):
    return f"      - type: markdown\n        content: >-\n          {contingut}\n"


def horari(mode, titol, des_de, hores, color, amb_dies=False):
    """Una barra per dia, amb la targeta pròpia mobil-horari-card.js."""
    s = (f"      - type: custom:mobil-horari-card\n        title: {titol}\n        des_de: {des_de}\n"
         f"        hores: {hores}\n        color: \"{color}\"\n        files:\n")
    for dia, curt in zip(DIES, ("Dl", "Dt", "Dc", "Dj", "Dv", "Ds", "Dg")):
        s += (f"          - nom: {curt}\n            inici: input_datetime.mobil_{mode}_{dia}_inici\n"
              f"            fi: input_datetime.mobil_{mode}_{dia}_fi\n")
        if amb_dies:
            s += f"            actiu: input_boolean.mobil_escola_dia_{dia}\n"
        else:
            s += f"            inactiu: input_boolean.mobil_{mode}_sense_{dia}\n"
    return s


def targeta():
    s = """# GENERAT per servidor/ha/generar-modes.py: no editar a mà.
# Targeta del panell del mòbil: apps, mode nit, mode escola i temps de joc (paquet mobil_modes.yaml).
# Substitueix «Mòbil · mode nit», «Mòbil · apps» i «Mòbil · apps noves».
type: vertical-stack
cards:
  - type: vertical-stack
    cards:
"""
    s += text("## Apps activades\n\n          Toca una icona per activar-la o desactivar-la. En gris, no surt al mòbil.")
    s += graella("activa", APPS)
    s += "  - type: vertical-stack\n    cards:\n"
    s += horari("nit", "Mode nit", 12, 24, "#5c6bc0")
    s += text("### Apps de nit\n\n          En gris, bloquejada de nit; en color, es pot fer servir. El Telèfon, la Llanterna i el 112 funcionen sempre.")
    s += graella("nit", APPS)
    s += "  - type: vertical-stack\n    cards:\n"
    s += horari("escola", "Mode escola", 7, 12, "#00897b", amb_dies=True)
    s += """      - type: entities
        show_header_toggle: false
        entities:
          - type: section
            label: "Festius i vacances: sense escola fins al dia (inclòs)"
          - entity: input_datetime.mobil_sense_escola_fins
            name: Fins al
          - entity: script.mobil_avui_no_hi_ha_escola
            name: Avui no hi ha escola
"""
    s += text("### Apps a l'escola\n\n          En gris, bloquejada a l'escola; en color, es pot fer servir. Només pot parlar amb la família propera.")
    s += graella("escola", APPS)
    s += """  - type: vertical-stack
    cards:
      - type: entities
        title: Temps de joc
        entities:
          - entity: input_number.mobil_joc_feiners_minuts
            name: Feiners, minuts en total (0 = gens)
          - entity: input_number.mobil_joc_cap_setmana_minuts
            name: Cap de setmana, minuts en total (0 = gens)
"""
    s += text("### Apps que compten com a joc\n\n          En color, gasta temps de joc. Els minuts són el total entre totes.")
    s += graella("joc", [a for a in APPS if a not in NO_JOC])
    s += """  - type: todo-list
    title: Mòbil · família propera (també a l'escola)
    entity: todo.mobil_propera
"""
    return s


if __name__ == "__main__":
    (AQUI / "paquet-mobil-modes.yaml").write_text(paquet())
    (AQUI / "targeta-mobil-modes.yaml").write_text(targeta())
    (AQUI / "icones").mkdir(exist_ok=True)
    for app, contingut in icones():
        (AQUI / "icones" / f"{app}.svg").write_text(contingut)
