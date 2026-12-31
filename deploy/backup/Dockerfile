# Servicio de respaldos de UNBOARD:
#  - pg_dump de la base de datos (cliente de PostgreSQL 16, igual que el servidor)
#  - copia del repositorio de documentos S3 (SeaweedFS) con rclone
# Contexto de build: deploy/backup
FROM postgres:16-alpine

RUN apk add --no-cache rclone tzdata \
    && mkdir -p /root/.config/rclone && touch /root/.config/rclone/rclone.conf

COPY respaldar.sh restaurar.sh entrypoint.sh rclone-s3.sh /usr/local/bin/
# Por si los scripts llegan con saltos de línea de Windows (CRLF)
RUN sed -i 's/\r$//' /usr/local/bin/*.sh && chmod +x /usr/local/bin/*.sh

ENTRYPOINT ["/usr/local/bin/entrypoint.sh"]
