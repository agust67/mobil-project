# LXC 108 «gestio» — servidor de configuració del mòbil

Còpia de referència del que hi ha instal·lat al LXC 108 (192.168.1.26, Debian 13).
Aquests fitxers no s'instal·len sols: si se'n canvia algun, cal copiar-lo a mà al LXC.

| Fitxer del repo | On és al LXC 108 |
|---|---|
| `nginx-mobil.conf` | `/etc/nginx/sites-available/mobil` (enllaçat a `sites-enabled`) |
| `generar-config-mobil` | `/usr/local/bin/generar-config-mobil` |
| `generar-config-mobil.service` / `.timer` | `/etc/systemd/system/` (cada minut) |

Fitxers que **no** són al repo:
- `/etc/gestio-mobil/ha.env` (permisos 600): `HA_TOKEN=…`, token de l'usuari de HA `gestio-mobil` (sense administrador). Secret.
- `/etc/gestio-mobil/base.json`: apps, `mode_nit.grups_permesos` i `peticions_url` (webhook de HA per a contactes nous; l'identificador no es desa al repo). Els contactes i l'horari se sobreescriuen amb els de HA.

Les automatitzacions de HA per autoritzar contactes nous són a `servidor/ha/automatitzacions-contactes.yaml`.

## Com funciona

1. Cada minut, l'script llegeix de HA:
   - `input_datetime.mode_nit_inici` i `input_datetime.mode_nit_fi` (horari del mode nit).
   - Llistes de tasques `todo.mobil_familia` i `todo.mobil_amics`: cada línia és `Nom 600000001`.
     Una línia marcada com a feta vol dir contacte desactivat.
   - Llista `todo.mobil_denegats`: números que els pares han denegat. Al mòbil, la petició surt com a
     «no autoritzat» 24 hores i no es pot tornar a demanar. Esborrar-ne la línia permet tornar-ho a demanar.
2. Escriu `/var/www/mobil/configuracio.json` només si ha canviat. Si HA falla o no torna cap contacte, no toca res.
3. El mòbil el baixa de `http://192.168.1.26/configuracio.json` en obrir l'inici i cada 15 minuts.
