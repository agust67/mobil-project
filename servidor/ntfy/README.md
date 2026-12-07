# Avisos (ntfy, LXC 109)

Servidor ntfy de casa perquè el mòbil del Pau rebi avisos dels missatges del xat sense Google.

Com funciona (UnifiedPush):
1. Al mòbil hi ha l'app **ntfy** (`io.heckel.ntfy`, entrada «Avisos» del catàleg, sempre instal·lada i sense
   icona a l'inici). Està configurada amb el servidor `http://192.168.1.27` i queda connectada.
2. FluffyChat la troba sola (és el «distribuïdor» d'UnifiedPush) i li demana una adreça d'avisos.
3. FluffyChat dona aquesta adreça al xat (Synapse, LXC 107), que hi envia un avís a cada missatge nou.
   Synapse arriba a ntfy per `http://192.168.1.27/_matrix/push/v1/notify` (cal `avisos.yaml` de `servidor/matrix/`).
4. ntfy passa l'avís a l'app ntfy, i aquesta desperta FluffyChat.

LXC: Debian 13, 1 nucli, 512 MB, 2 GB, 192.168.1.27, sense privilegis. Instal·lació: `installar-ntfy.sh`.
Tailscale: `tag:nen` → `192.168.1.27:80`.

Més endavant, HA també pot enviar avisos al mòbil del Pau per ntfy (p. ex. «a sopar!»).
