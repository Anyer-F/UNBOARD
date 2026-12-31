-- Códigos de recuperación de contraseña (antes se guardaban en memoria).
-- Solo se almacena el hash SHA-256 del código.

CREATE TABLE IF NOT EXISTS codigo_recuperacion (
    id BIGSERIAL PRIMARY KEY,
    correo VARCHAR(150) NOT NULL,
    codigo_hash VARCHAR(64) NOT NULL,
    fecha_creacion TIMESTAMP NOT NULL,
    expiracion TIMESTAMP NOT NULL,
    intentos INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_codigo_recuperacion_correo
    ON codigo_recuperacion (correo);
