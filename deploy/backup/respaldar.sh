#!/bin/sh
# Respaldo completo de UNBOARD.
#
#   /respaldos/bd/unbound_AAAA-MM-DD_HHMM.dump   volcado de PostgreSQL (formato custom)
#   /respaldos/archivos/                         copia del bucket S3 (entregas, material, PDF/ZIP)
#   /respaldos/uploads/                          archivos subidos antes de V6 (volumen uploads_data)
#
# Los volcados de la BD más viejos que BACKUP_DIAS se borran. La copia de
# archivos es incremental y NUNCA borra: si un archivo desaparece del
# repositorio, se conserva en el respaldo.
#
# Ejecución manual:  docker compose exec backup respaldar.sh
set -eu

: "${BACKUP_DIAS:=14}"
: "${S3_BUCKET:=unboard}"
DESTINO=/respaldos
FECHA=$(date +%Y-%m-%d_%H%M)

mkdir -p "$DESTINO/bd" "$DESTINO/archivos"
echo "[respaldo $FECHA] inicio"

# ---------- 1. Base de datos ----------
# Se escribe a un temporal y se renombra al final: nunca queda un .dump a medias.
TMP="$DESTINO/bd/.unbound_$FECHA.dump.tmp"
pg_dump -h "$PGHOST" -U "$PGUSER" -d "$PGDATABASE" -Fc -Z 6 -f "$TMP"
mv "$TMP" "$DESTINO/bd/unbound_$FECHA.dump"
echo "[respaldo $FECHA] base de datos: $(du -h "$DESTINO/bd/unbound_$FECHA.dump" | cut -f1)"

# ---------- 2. Archivos del repositorio S3 ----------
. /usr/local/bin/rclone-s3.sh
if rclone lsf --max-depth 1 "s3:$S3_BUCKET" >/dev/null 2>&1; then
    # "copy" (no "sync"): agrega y actualiza, nunca borra del respaldo
    rclone copy "s3:$S3_BUCKET" "$DESTINO/archivos"
    echo "[respaldo $FECHA] archivos: $(find "$DESTINO/archivos" -type f | wc -l) en total"
else
    echo "[respaldo $FECHA] el bucket '$S3_BUCKET' aún no existe: no hay archivos que copiar"
fi

# ---------- 3. Archivos anteriores a V6 (volumen uploads_data) ----------
if [ -d /uploads ] && [ -n "$(ls -A /uploads 2>/dev/null)" ]; then
    mkdir -p "$DESTINO/uploads"
    rclone copy /uploads "$DESTINO/uploads"
    echo "[respaldo $FECHA] uploads anteriores: $(find "$DESTINO/uploads" -type f | wc -l) archivos"
fi

# ---------- 4. Retención ----------
find "$DESTINO/bd" -name 'unbound_*.dump' -mtime +"$BACKUP_DIAS" -print -delete \
    | sed "s/^/[respaldo $FECHA] borrado por antigüedad: /"
find "$DESTINO/bd" -name '.*.tmp' -mmin +120 -delete

echo "[respaldo $FECHA] OK"
