#!/bin/sh
# Restaura UNBOARD desde un respaldo.
#
#   docker compose stop backend
#   docker compose run --rm backup restaurar.sh unbound_2026-12-30_0200.dump
#   docker compose start backend
#
# Sin argumento usa el volcado más reciente. Reemplaza el contenido actual de
# la base de datos y vuelve a subir al repositorio S3 los archivos respaldados
# (los que ya existen se sobrescriben; los demás no se tocan).
set -eu

: "${S3_BUCKET:=unboard}"
DESTINO=/respaldos

if [ $# -ge 1 ]; then
    DUMP="$DESTINO/bd/$(basename "$1")"
else
    DUMP=$(ls -1 "$DESTINO"/bd/unbound_*.dump 2>/dev/null | sort | tail -n 1 || true)
fi
if [ -z "$DUMP" ] || [ ! -f "$DUMP" ]; then
    echo "No se encontró el volcado. Disponibles:" >&2
    ls -1 "$DESTINO/bd" >&2 || true
    exit 1
fi

echo "Se restaurará: $DUMP"
echo "Esto REEMPLAZA los datos actuales. Detén el backend antes (docker compose stop backend)."
echo "Continuando en 10 segundos (Ctrl+C para cancelar)..."
sleep 10

# --clean --if-exists: borra y recrea cada objeto del volcado.
# --no-owner: no depende de que existan los mismos roles.
pg_restore -h "$PGHOST" -U "$PGUSER" -d "$PGDATABASE" \
    --clean --if-exists --no-owner --single-transaction "$DUMP"
echo "Base de datos restaurada."

if [ -d "$DESTINO/archivos" ] && [ -n "$(ls -A "$DESTINO/archivos" 2>/dev/null)" ]; then
    . /usr/local/bin/rclone-s3.sh
    rclone mkdir "s3:$S3_BUCKET"
    rclone copy "$DESTINO/archivos" "s3:$S3_BUCKET"
    echo "Archivos restaurados en el bucket '$S3_BUCKET'."
else
    echo "No hay archivos respaldados que restaurar."
fi

if [ -d "$DESTINO/uploads" ]; then
    echo "Archivos anteriores a V6: copiarlos de vuelta al volumen uploads_data con"
    echo "  docker compose run --rm -v unboard_uploads_data:/destino backup cp -a /respaldos/uploads/. /destino/"
fi

echo "Listo. Inicia el backend: docker compose start backend"
