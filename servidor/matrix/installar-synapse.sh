#!/bin/bash
# Instal·la el servidor de xat Matrix (Synapse) en un LXC propi (Debian 13).
#
#   bash installar-synapse.sh <nom-del-servidor>
#
# <nom-del-servidor> és el que surt a les adreces dels usuaris (@nen:<nom>). NO es pot
# canviar després sense començar de zero, per això s'ha de decidir abans (p. ex. el domini
# de casa, o un nom intern si només es farà servir per Tailscale).
#
# Queda així:
#   - registre tancat: els comptes els crea l'adult amb crear-usuari.sh;
#   - sense federació: només parlen entre ells els usuaris d'aquest servidor;
#   - escolta al port 8008 (http) de la xarxa de casa i del tailnet.
set -euo pipefail
NOM=${1:?Cal el nom del servidor, p. ex.: bash installar-synapse.sh xat.casa}

apt-get update
apt-get install -y lsb-release wget apt-transport-https curl
wget -qO /usr/share/keyrings/matrix-org-archive-keyring.gpg https://packages.matrix.org/debian/matrix-org-archive-keyring.gpg
echo "deb [signed-by=/usr/share/keyrings/matrix-org-archive-keyring.gpg] https://packages.matrix.org/debian/ $(lsb_release -cs) main" \
    > /etc/apt/sources.list.d/matrix-org.list
apt-get update
echo "matrix-synapse-py3 matrix-synapse/server-name string $NOM" | debconf-set-selections
echo "matrix-synapse-py3 matrix-synapse/report-stats boolean false" | debconf-set-selections
DEBIAN_FRONTEND=noninteractive apt-get install -y matrix-synapse-py3

# Secret per crear usuaris des d'aquest mateix LXC (no surt mai d'aquí).
SECRET=$(head -c 32 /dev/urandom | base64 | tr -d '/+=' | head -c 40)
umask 077
cat > /etc/matrix-synapse/conf.d/casa.yaml <<CONF
# Configuració de casa (installar-synapse.sh).
listeners:
  - port: 8008
    tls: false
    type: http
    x_forwarded: true
    bind_addresses: ['0.0.0.0']
    resources:
      - names: [client]
        compress: false

# Registre tancat: només l'adult crea comptes (crear-usuari.sh).
enable_registration: false
registration_shared_secret: "$SECRET"

# Sense federació: no es parla amb altres servidors Matrix.
federation_domain_whitelist: []
allow_public_rooms_over_federation: false
allow_public_rooms_without_auth: false
trusted_key_servers: []
suppress_key_server_warning: true

# Directori d'usuaris: només es veuen els que comparteixen sala.
user_directory:
  enabled: true
  search_all_users: false

# Historial: es guarda; els fitxers adjunts, com a molt 50 MB.
max_upload_size: 50M
report_stats: false
CONF
chown matrix-synapse: /etc/matrix-synapse/conf.d/casa.yaml
systemctl enable --now matrix-synapse
systemctl restart matrix-synapse
sleep 5
curl -sf http://localhost:8008/_matrix/client/versions >/dev/null && echo "Synapse funciona com a $NOM"
