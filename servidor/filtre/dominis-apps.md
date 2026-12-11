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
| Traductor | Només per baixar idiomes | (a comprovar) | Baixa els models d'idioma la primera vegada; després funciona sense connexió. |
| AnkiDroid | Només per sincronitzar | `@@\|\|ankiweb.net^` (opcional) | Sense compte d'AnkiWeb no cal. |

Els noms marcats «a comprovar» (i en general qualsevol app nova) es miren així:
1. AdGuard del filtre (LXC 106) → **Registre de consultes**, filtre «Bloquejades».
2. Al mòbil, obrir l'app i fer el que no funciona (p. ex. baixar un idioma).
3. Apuntar els dominis que surten bloquejats en aquell moment i afegir-los com a `@@||domini^`
   a **Filtres → Regles personalitzades**.
