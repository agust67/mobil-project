#!/bin/bash
# Instal·la ntfy al LXC 109 «avisos» (Debian 13). Executar dins del LXC (pct enter 109):
#   bash installar-ntfy.sh
# Abans, copia server.yml a /root/server.yml.
set -euo pipefail
[ -f /root/server.yml ] || { echo "Falta /root/server.yml"; exit 1; }

apt-get update
apt-get install -y curl ca-certificates
mkdir -p /etc/apt/keyrings
curl -fsSL -o /etc/apt/keyrings/ntfy.gpg https://archive.ntfy.sh/apt/keyring.gpg
echo "deb [arch=amd64 signed-by=/etc/apt/keyrings/ntfy.gpg] https://archive.ntfy.sh/apt stable main" \
    > /etc/apt/sources.list.d/ntfy.list
apt-get update
apt-get install -y ntfy

[ -f /etc/ntfy/server.yml ] && cp -p /etc/ntfy/server.yml "/etc/ntfy/server.yml.bak-$(date +%Y%m%d)"
cp /root/server.yml /etc/ntfy/server.yml
mkdir -p /var/cache/ntfy
chown ntfy:ntfy /var/cache/ntfy 2>/dev/null || true

# El servei corre com a usuari ntfy: li deixem obrir el port 80.
mkdir -p /etc/systemd/system/ntfy.service.d
cat > /etc/systemd/system/ntfy.service.d/port80.conf <<'CONF'
[Service]
AmbientCapabilities=CAP_NET_BIND_SERVICE
CONF
systemctl daemon-reload
systemctl enable ntfy
systemctl restart ntfy
sleep 2
systemctl is-active ntfy
curl -s http://127.0.0.1/v1/health
echo
