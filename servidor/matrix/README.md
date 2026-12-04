# Xat Matrix de casa

Servidor de xat propi (Synapse) per al mòbil del nen i la família, en un LXC propi.

- **Registre tancat:** els comptes els crea l'adult (`crear-usuari.sh`).
- **Sense federació:** només es parla amb usuaris d'aquest servidor.
- **App al mòbil del nen:** FluffyChat (`chat.fluffy.fluffychat`, de F-Droid), entrada «Xat» del catàleg.
- **Família i amics:** Element o FluffyChat (iPhone o Android), amb un compte creat per l'adult.

## Pendent de decidir abans d'instal·lar

1. **Nom del servidor** (surt a les adreces, `@nen:<nom>`, i no es pot canviar després).
2. **Com s'hi arriba des de fora de casa:**
   - Només Tailscale: senzill i privat, però cada familiar ha de tenir Tailscale.
   - Domini propi + túnel de Cloudflare (o port 443): qualsevol pot entrar amb l'app, però és exposat a internet.

## Instal·lació (quan es decideixi)

1. Crear un LXC Debian 13 nou (1 nucli, 1 GB, 8 GB), IP fixa per sota de .100.
2. Dins el LXC: `bash installar-synapse.sh <nom-del-servidor>`.
3. Crear comptes: `bash crear-usuari.sh agusti admin`, `bash crear-usuari.sh nen`, …
4. Tailscale: afegir a l'ACL que `tag:nen` pugui arribar a `<IP del LXC>:8008`.
5. HA: encendre «Xat» al panell del mòbil.

Més endavant: avisos al mòbil sense Google amb UnifiedPush (ntfy al homelab).
