#!/bin/sh
# Programa el respaldo diario con crond y deja el contenedor en primer plano.
set -eu

# Con un comando (p. ej. "restaurar.sh"), se ejecuta ese comando y no crond.
if [ $# -gt 0 ]; then
    exec "$@"
fi

: "${BACKUP_CRON:=0 2 * * *}"   # por defecto, todos los días a las 02:00

# crond no hereda las variables del contenedor: se guardan en un archivo
# que respaldar.sh carga. Solo lo puede leer root.
export -p > /etc/respaldo.env
chmod 600 /etc/respaldo.env

echo "${BACKUP_CRON} . /etc/respaldo.env && /usr/local/bin/respaldar.sh >> /proc/1/fd/1 2>&1" \
    > /etc/crontabs/root

echo "Respaldos programados: '${BACKUP_CRON}' (zona horaria ${TZ:-UTC}). Destino: /respaldos"
exec crond -f -l 8
