# Llista blanca del filtre del Pau (AdGuard, LXC 106)

El filtre bloqueja tot internet (`/.*/`) i només deixa passar les excepcions `@@||domini^`.
Les apps que van contra els servidors de casa (Xat, Avisos, Música, Fotos, configuració) **no**
passen pel filtre: hi arriben per Tailscale amb adreces IP, i només cal el permís a l'ACL.

## Què necessita cada app

| App | Internet? | Excepcions proposades | Notes |
|---|---|---|---|
| Xat (FluffyChat) | No | — | Servidor de casa (192.168.1.25). |
| Avisos (ntfy) | No | — | Servidor de casa (192.168.1.27). |
| Música (Ultrasonic) | No | — | Navidrome (192.168.1.17:4533). |
| Fotos (Immich) | No | — | Immich (192.168.1.17:2283). |
| Vídeos (VLC), Audiollibres, Dibuix, Braincup, Calculadora, Notes, Calendari | No | — | Funcionen sense connexió. |
| El temps (Breezy Weather) | Sí | `@@\|\|open-meteo.com^` | Triar Open-Meteo com a font (Ajustos de l'app). |
| Mapes (Organic Maps) | Només per baixar mapes | `@@\|\|organicmaps.app^`, `@@\|\|omaps.app^` | Es pot baixar el mapa de Catalunya un cop a casa i després treure les excepcions. |
| Traductor | Només per baixar idiomes | `@@\|\|offline-translator.davidv.dev^` | Provat al Pixel 31/12. Baixa els models d'idioma la primera vegada; després funciona sense connexió. |
| AnkiDroid | Només per sincronitzar | `@@\|\|ankiweb.net^` (opcional) | Sense compte d'AnkiWeb no cal. |
| Sons (Noice) | Sí, els sons s'escolten en línia | `@@\|\|trynoice.com^` | Provat 13/12. |
| Monedes (Currencies) | Sí, per als canvis del dia | `@@\|\|frankfurter.app^`, `@@\|\|frankfurter.dev^` | Cal triar la font «Frankfurter» (Banc Central Europeu) a Configuració; la de per defecte és www.cbr.ru. Provat 13/12. |
| Escacs (DroidFish), Unblock Jam | No | — | Funcionen sense connexió. |
| Diccionari (QuickDic) | Només per baixar diccionaris | TEMPORAL: `@@\|\|github.com^`, `@@\|\|objects.githubusercontent.com^`, `@@\|\|release-assets.githubusercontent.com^` | Treure «Wi-Fi only downloads» a Settings, baixar English–Catalan i German–Catalan, i tornar a tancar GitHub. |
| Radar (OmWeather) | Sí | `@@\|\|open-meteo.com^`, `@@\|\|tile.openstreetmap.org^`, `@@\|\|librewxr.net^` | «Rain Radar» de LibreWXR. Provat 13/12. |

## Sistema (GrapheneOS, al Pixel)

| Què | Excepcions | Notes |
|---|---|---|
| Actualitzacions, hora i serveis de GrapheneOS | `@@\|\|grapheneos.org^` | Provat 31/12. |
| Comprovació de connexió | `@@\|\|grapheneos.network^`, `@@\|\|grapheneos.online^` | |
| Components del navegador Vanadium | `@@\|\|vanadium.app^` | |

Els noms marcats «a comprovar» (i en general qualsevol app nova) es miren així:
1. AdGuard del filtre (LXC 106) → **Registre de consultes**, filtre «Bloquejades».
2. Al mòbil, obrir l'app i fer el que no funciona (p. ex. baixar un idioma).
3. Apuntar els dominis que surten bloquejats en aquell moment i afegir-los com a `@@||domini^`
   a **Filtres → Regles personalitzades**.
