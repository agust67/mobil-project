# LXC 108 «gestio» — servidor de configuració del mòbil

Còpia de referència del que hi ha instal·lat al LXC 108 (192.168.1.26, Debian 13).
Aquests fitxers no s'instal·len sols: si se'n canvia algun, cal copiar-lo a mà al LXC.

| Fitxer del repo | On és al LXC 108 |
|---|---|
| `nginx-mobil.conf` | `/etc/nginx/sites-available/mobil` (enllaçat a `sites-enabled`) |
| `generar-config-mobil` | `/usr/local/bin/generar-config-mobil` |
| `generar-config-mobil.service` / `.timer` | `/etc/systemd/system/` (cada minut) |
| `preparar-icones` | `/usr/local/bin/preparar-icones` (la crida `afegir-app`) |
| `afegir-app` | `/usr/local/bin/afegir-app` (a mà, vegeu «Afegir una app») |
| `../ha/icones/*.svg` | `/root/icones/` |
| `comprovar-actualitzacions` | `/usr/local/bin/comprovar-actualitzacions` |
| `comprovar-actualitzacions.service` / `.timer` | `/etc/systemd/system/` (cada dia a les 10:00) |
| `fons/generar-fons.py` | `/usr/local/bin/generar-fons.py` (genera els fons a `/var/www/mobil/fons`) |
| `cataleg-nou.json` | (s'afegeix una vegada a `base.json`, vegeu més avall) |

Fitxers que **no** són al repo:
- `/etc/gestio-mobil/ha.env` (permisos 600): `HA_TOKEN=…`, token de l'usuari de HA `gestio-mobil` (sense administrador). Secret.
- `/etc/gestio-mobil/base.json`: apps, `mode_nit.grups_permesos` i `peticions_url` (webhook de HA per a contactes nous; l'identificador no es desa al repo). Els contactes i l'horari se sobreescriuen amb els de HA.

Les automatitzacions de HA per autoritzar contactes nous són a `servidor/ha/automatitzacions-contactes.yaml`.

## Com funciona

1. Cada minut, l'script (Python, només biblioteca estàndard) llegeix tots els estats de HA d'un cop. Els ajudants
   són al paquet `servidor/ha/paquet-mobil-modes.yaml`, que genera `servidor/ha/generar-modes.py`:
   - Contactes: `todo.mobil_propera`, `todo.mobil_familia` i `todo.mobil_amics`. Cada línia és `Nom 600000001`;
     marcada com a feta vol dir contacte desactivat. Si un número és a dues llistes, val la més propera.
   - Modes (`modes`): horari de cada dia (`input_datetime.mobil_nit_<dia>_inici/_fi`, `mobil_escola_<dia>_…`) i apps
     bloquejades (`input_boolean.mobil_nit_<id>`, `mobil_escola_<id>`). Inici i fi iguals, o
     `input_boolean.mobil_nit_sense_<dia>` encès = aquell dia no n'hi ha.
     L'escola només compta els dies amb `input_boolean.mobil_escola_dia_<dia>` encès i després de
     `input_datetime.mobil_sense_escola_fins`, i tampoc avui si `switch.mobil_avui_es_festiu` està encès (desa la data
     a `input_datetime.mobil_festiu`, i per això l'endemà s'apaga sol). De nit es pot parlar amb família propera i família; a l'escola, només amb
     la propera.
   - Temps de joc (`joc`): apps amb `input_boolean.mobil_joc_<id>` encès, que comparteixen
     `input_number.mobil_joc_feiners_minuts` / `mobil_joc_cap_setmana_minuts` (0 = gens).
2. Escriu `/var/www/mobil/configuracio.json` només si ha canviat. Si HA falla, un valor és estrany o no torna cap
   contacte, no toca res. `generar-config-mobil --prova` ho escriu a la pantalla (sense l'adreça secreta) i no toca res.
3. Apps: cada entrada de `cataleg` té un interruptor `input_boolean.mobil_activa_<id>`. Una app funciona si està
   activada, cap mode actiu la bloqueja i li queda temps. (El Rellotge, en un mode, només perd la icona: les alarmes
   continuen sonant.)
   - Entrades `"integrada": true` (rellotge, calculadora, camera, llanterna, fons, com_funciona): s'afegeixen a `apps`.
     La llanterna del panell de dalt d'Android no depèn del Llançador: aquí només se'n treu la icona de l'inici.
   - La resta (`paquet`, `nom`, `apk`): van a `apps_extra`. Si l'APK és a `/var/www/mobil/apks/`,
     l'script hi posa l'adreça i el sha256 (desat a `/var/cache/generar-config-mobil.json`), i el mòbil la instal·la sol.
   - Les apps no permeses, el mòbil les amaga del tot (setApplicationHidden).
   - `"sempre": true`: no depèn de cap interruptor (Tailscale). `"casella": false`: s'instal·la però no surt a l'inici.
   - `vpn` de `base.json` passa tal qual: `{"paquet": "com.tailscale.ipn", "exit_node": "<ID del node filtre-nen>"}`.
     El mòbil fa de Tailscale la VPN sempre activa amb bloqueig i hi fixa aquest exit node (LXC 106, filtre del nen).
     La clau d'entrada (d'un sol ús, etiqueta `tag:nen`) NO va aquí: es passa per USB amb
     `adb shell am broadcast -n cat.casa.llancador/.ClauTailscale --es clau tskey-auth-…`.
4. El mòbil el baixa de `http://192.168.1.26/configuracio.json` cada minut mentre es veu l'inici, i cada 15 minuts si no.
5. **Navegador amb horari:** si `base.json` té `"navegador": {"paquet": "…"}`, l'script hi afegeix la franja
   i els minuts de feiners i de cap de setmana de HA (`input_datetime.mobil_navegador_*_inici/fi`,
   `input_number.mobil_navegador_*_minuts`; 0 minuts o `input_boolean.mobil_navegador_sense_*` encès = aquell dia no es pot navegar). El mòbil amaga el
   navegador fora de la franja o quan s'acaben els minuts. Per comptar els minuts, una vegada per USB:
   `adb shell appops set cat.casa.llancador GET_USAGE_STATS allow`.
   El paquet és `com.stoutner.privacybrowser.standard` (Privacy Browser) a l'emulador i `app.vanadium.browser` al Pixel (GrapheneOS).
6. **Fons de pantalla:** cada imatge `.jpg`/`.png` de `/var/www/mobil/fons` surt a la llista `fons`;
   el nen en tria una des de l'app «Fons» de l'inici, per a l'inici o per a la pantalla bloquejada.
7. **Actualitzacions:** `comprovar-actualitzacions` mira cada dia les entrades del catàleg amb
   `"fdroid": true` (o `"github": "propietari/repo"` + `"patro"`) i avisa a l'iPhone si n'hi ha de noves.
   Amb `input_boolean.mobil_actualitzacions_automatiques` encès, també baixa l'APK nou (i baixa el primer,
   si encara no hi és). El mòbil instal·la sol qualsevol APK que canviï (compara el sha256) i mai torna enrere
   de versió. Un APK només s'actualitza si està signat igual que el que ja hi ha al mòbil.
8. **Catàleg amb apps del sistema:** una entrada sense `apk` (només `paquet`) serveix per a apps que ja
   porta el mòbil (Fitxers, navegador…): amagada fins que s'encén l'interruptor de HA.

### Afegir el catàleg nou a base.json (una vegada)

Afegeix les entrades de `cataleg-nou.json` que encara no hi són (per `id`) i el navegador amb horari:

```
cp -p /etc/gestio-mobil/base.json /etc/gestio-mobil/base.json.bak-AAAAMMDD
jq --slurpfile n /root/cataleg-nou.json \
   '.cataleg as $c | .cataleg = $c + [$n[0][] | select(.id as $i | ($c | map(.id) | index($i)) == null)]
    | .navegador = {paquet: "com.stoutner.privacybrowser.standard"}' \
   /etc/gestio-mobil/base.json > /tmp/base.json && mv /tmp/base.json /etc/gestio-mobil/base.json
```

## Més peces (bloc sense Pixel, 12/2026)

9. **Connexió del mòbil:** el mòbil baixa la configuració cada 15 minuts (també des d'altres apps).
   nginx ho apunta a `/var/log/mobil/connexions.log` i `vigilar-connexio` (+ `.timer`, cada 2 minuts) passa
   l'hora a HA (`input_datetime.mobil_darrera_connexio`). HA avisa a l'iPhone si fa massa estona.
10. **Fons des de HA:** la carpeta `/var/www/mobil/fons` es comparteix per Samba (`fons/samba-fons.conf`,
    usuari `fons`, només HA). `fons/preparar-fons.py` (+ `.path`/`.service`) prepara cada imatge nova
    (gira, redueix, HEIC → JPG) i en guarda l'original a `/var/www/mobil/fons-originals`.
11. **APK per al processador bo:** `base.json` → `"abi"` (`x86_64` a l'emulador, `arm64-v8a` al Pixel).
    Si F-Droid té un APK per a cada processador (VLC…), `comprovar-actualitzacions` baixa el que toca.
    Catàleg nou: `cataleg-nou-2.json` (s'afegeix com el primer, per `id`).
    Catàleg 3 (12/2026, alternatives a apps de Play): `cataleg-nou-3.json` (Sons = Noice, Monedes = Currencies,
    Escacs = DroidFish, Unblock Jam, Diccionari = QuickDic, Radar = OmWeather). S'afegeix igual.
12. **Barra de baix de l'inici:** a HA, `input_select.mobil_barra_1` … `_4` (paquet `servidor/ha/paquet-mobil-barra.yaml`, nom de l'app o «Cap»).
    L'script hi posa `"barra": [...]` amb la clau de cada app (les integrades per id: Telèfon → `telefon`,
    Càmera → `camera`, Com funciona → `com_funciona`, Fons → `fons`…; la resta pel `nom` del catàleg,
    que van pel `paquet`). Si totes són «Cap», no hi posa `barra` i el mòbil fa servir Telèfon, Xat, Càmera i Llanterna.

## Afegir una app (sense connectar el mòbil al PC)

1. Al LXC 108: `afegir-app org.exemple.app="Nom"` (se'n poden posar unes quantes; amb `--joc` compten com a temps de joc).
   Baixa l'APK bo per al mòbil, l'apunta a `base.json` (amb còpia abans) i en prepara la icona. Només apps de F-Droid.
2. A HA, al panell: «Carrega les apps noves» i tocar les icones amb un «+». La targeta `mobil-apps-card.js` crea els
   interruptors (cal un usuari administrador). L'app neix activada, i bloquejada de nit i a l'escola.
3. El mòbil la baixa i la instal·la sol: en un minut si es veu l'inici, i si no en uns 15.

Si l'app fa servir internet, pot caldre afegir les seves adreces al filtre (LXC 106). La barra de baix no surt sola:
per posar-hi una app nova cal afegir-ne el nom a `paquet-mobil-barra.yaml`.

`cataleg-nou-4.json` són la Llanterna, Fons i Com funciona (s'afegeix a `base.json` com els altres, per `id`). Fins que
no s'activen a HA no surten al mòbil.

## Modes, temps de joc i icones (01/2027)

Ordre per posar-ho en marxa (fer còpia `.bak-AAAAMMDD` de cada fitxer abans de canviar-lo):

1. HA: crear la llista de tasques «Mòbil propera» (`todo.mobil_propera`).
2. HA: `paquet-mobil-modes.yaml` → `/config/packages/mobil_modes.yaml`, i reiniciar HA.
3. HA: executar **una vegada** `script.mobil_passar_a_modes` (passa els selectors i l'horari de nit d'abans).
4. LXC 108: `preparar-icones` i els SVG; executar-lo. Després, a HA, `script.mobil_baixar_icones`.
   Si `/config/www` no existia, cal reiniciar HA una altra vegada perquè serveixi `/local`.
5. LXC 108: `generar-config-mobil` nou. Primer `generar-config-mobil --prova`.
   Els horaris fan servir una targeta pròpia: `servidor/ha/mobil-horari-card.js` → `/config/www/mobil/`, i afegir
   `/local/mobil/mobil-horari-card.js?v=1` a Panells → Recursos com a mòdul de JavaScript. Si se'n canvia el fitxer,
   pujar el número de la `v` perquè el navegador i l'app no facin servir el vell. Igual amb `mobil-apps-card.js` (icones).
6. HA: `script-resoldre-peticio.yaml`, les dues automatitzacions de contactes i les targetes.
7. Mòbil: Llançador nou.

El Llançador antic continua funcionant amb la configuració nova (sense mode escola ni temps de joc), i el nou amb
l'antiga. Els selectors `input_select.mobil_app_*` i `mode_nit_*` es poden treure de HA quan tot estigui provat.
