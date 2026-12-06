#!/bin/bash
# Crea un compte al xat (s'executa dins el LXC de Matrix). Demana la contrasenya sense mostrar-la.
#
#   bash crear-usuari.sh <usuari>          → compte normal (nen, família, amics)
#   bash crear-usuari.sh <usuari> admin    → compte d'administrador (només l'adult)
set -euo pipefail
USUARI=${1:?Cal el nom d\'usuari, p. ex.: bash crear-usuari.sh nen}
TIPUS=--no-admin
[ "${2:-}" = admin ] && TIPUS=--admin
SECRET=$(sed -n 's/^registration_shared_secret: "\(.*\)"$/\1/p' /etc/matrix-synapse/conf.d/casa.yaml)
[ -n "$SECRET" ] || { echo "No trobo el secret a conf.d/casa.yaml" >&2; exit 1; }
register_new_matrix_user -k "$SECRET" -u "$USUARI" $TIPUS http://localhost:8008
