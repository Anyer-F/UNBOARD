# Despliegue de UNBOARD

Pila contenerizada: **PostgreSQL + repositorio de documentos S3 (SeaweedFS) + Backend (Spring Boot) + Web (nginx con HTTPS)**.

```
                 ┌─────────────────────┐
  Navegador/App  │   nginx (web)       │  :80 → 301 https
  ──────────────▶│   :443 (TLS)        │
   /api/*        │   /  → build web    │
                 └─────────┬───────────┘
                           │ proxy /api
                 ┌─────────▼───────────┐
                 │  backend (Spring)   │  :8081  (expuesto directo
                 └─────────┬───────────┘          para la app móvil)
                     JDBC  │        │ S3 (archivos, PDF/ZIP)
                 ┌─────────▼──┐  ┌──▼──────────────────┐
                 │ postgres:16│  │ storage (SeaweedFS) │  solo red interna
                 │ :5432      │  │ :8333 API S3        │
                 │ (host:5433)│  │ volumen storage_data│
                 └────────────┘  └─────────────────────┘
```

## Levantar la pila

```bash
docker compose up -d --build
docker compose ps          # estado / healthchecks
docker compose logs -f backend
```

Variables de entorno en **`.env`** (git-ignorado). Plantilla con todas las variables:
**`.env.example`** → `cp .env.example .env` y reemplazar los valores.

Las credenciales **no tienen valor por defecto**: si falta alguna, `docker compose up`
se detiene indicando cuál.

| Variable | Requisito |
|---|---|
| `SPRING_PROFILES_ACTIVE` | `prod` (por defecto) en el servidor; `dev` en la PC de desarrollo. |
| `APP_JWT_SECRET` | ≥ 32 caracteres. Firma los JWT; si cambia, todos los tokens quedan inválidos. |
| `S3_ACCESS_KEY` / `S3_SECRET_KEY` | Credenciales del repositorio de documentos (S3). El backend y SeaweedFS las comparten. |
| `POSTGRES_PASSWORD` | Solo aplica en la **primera** inicialización del volumen. En una BD existente, cambiarla requiere `ALTER USER postgres PASSWORD ...` dentro del contenedor. |
| `APP_ADMIN_CORREO` / `APP_ADMIN_PASSWORD` | Administrador inicial (contraseña ≥ 12 caracteres). Se crea al arrancar si no existe. |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USUARIO`, `SMTP_PASSWORD`, `SMTP_REMITENTE` | Servidor de correo para enviar los códigos de recuperación de contraseña. |

### Perfiles `prod` y `dev`

| | `prod` (servidor) | `dev` (desarrollo local) |
|---|---|---|
| Datos de demostración (`admin@unbound.org / admin123`, código `CHIANTLA-26`) | **No** se crean | Se crean |
| Credenciales (BD, JWT, S3) | Obligatorias: sin ellas **no arranca** | Tienen valores de desarrollo |
| Sin ningún Administrador | **No arranca** (definir `APP_ADMIN_*`) | Usa el admin de demostración |
| `admin@unbound.org` con la contraseña `admin123` | **No arranca** | Permitido |
| Código de recuperación sin SMTP | Error en el log (nunca se escribe el código) | Se escribe en el log para probar |
| SQL en los logs (`show-sql`) | Desactivado | Activado |

**Pasar una base de datos de pruebas a producción:** las cuentas de demostración
(`admin@unbound.org`, `carlos.mendez@…`, `maria.lopez@…` con `password123`, etc.) deben
eliminarse o cambiar su contraseña. Para la cuenta `admin@unbound.org` basta con definir
`APP_ADMIN_CORREO=admin@unbound.org` y `APP_ADMIN_PASSWORD=...`: al arrancar se reemplaza
la contraseña de demostración. Lo recomendable es arrancar producción con una **base de
datos nueva**.

### Recuperación de contraseña

1. El usuario pide el código (`/api/auth/recuperar-password`); la respuesta es la misma
   exista o no el correo.
2. Se genera un código de 6 dígitos, se guarda **solo su hash** en la tabla
   `codigo_recuperacion` (migración V7) y se envía por correo.
3. El código vence a los **10 minutos**, se bloquea tras **5 intentos fallidos** y no se
   genera uno nuevo si se pidió otro hace menos de 60 segundos.

Endpoints resultantes:

| Servicio | URL |
|---|---|
| API (móvil / directo) | `http://<host>:8081` — la app móvil usa esto como *base URL* (ella agrega `/api/...`) |
| App web | `https://localhost/` (HTTPS, mismo origen para `/api`) |
| API por HTTPS | `https://localhost/api/...` (proxy nginx → backend) |
| Swagger | `http://<host>:8081/swagger-ui.html` — **solo en `dev`**; en `prod` está desactivado |
| Health check | `http://<host>:8081/actuator/health` — responde `{"status":"UP"}`, sin detalles (lo usa Docker) |

### Protecciones HTTP

- **Límite de intentos:** login, registro y los tres pasos de recuperación de contraseña
  aceptan como máximo **20 peticiones por minuto por IP** (cada endpoint cuenta aparte).
  Al pasarse responde `429` con `Retry-After`. Ajustable con `APP_LIMITE_INTENTOS_MAXIMO`
  (`0` lo desactiva). El contador está en memoria: vale para una sola instancia del backend.
  La IP real se toma de `X-Forwarded-For` solo cuando la petición llega desde nginx (red
  interna); si alguien llama a `:8081` directo, esa cabecera se ignora.
- **CORS:** en `prod` está cerrado (la web va por nginx en el mismo origen y la app móvil no
  usa CORS). Para autorizar otra web: `APP_CORS_ORIGENES=https://panel.tu-dominio.org`.
  En desarrollo con Flutter web usar `APP_CORS_ORIGENES=*` en `.env`.

## HTTPS

**Ahora mismo:** certificado **self-signed** en `deploy/web/certs/` (generado con
`openssl` del contenedor postgres, CN=localhost, 365 días). El navegador avisará
que no es de confianza — aceptar el riesgo para pruebas locales.

**Producción:** reemplazar por certificados reales. Dos opciones:

1. **Let's Encrypt + certbot** (con un dominio apuntando al host):
   ```bash
   docker run -it --rm -v /etc/letsencrypt:/etc/letsencrypt -v /var/www/letsencrypt:/var/www/letsencrypt \
     certbot/certbot certonly --webroot -w /var/www/letsencrypt -d tudominio.com
   # montar los certs en el servicio web:
   #   deploy/web/certs/tls.crt -> /etc/letsencrypt/live/tudominio.com/fullchain.pem
   #   deploy/web/certs/tls.key -> /etc/letsencrypt/live/tudominio.com/privkey.pem
   ```
2. **Caddy** en lugar de nginx: HTTPS automático sin configuración manual.

Los archivos de certs están en `.gitignore` — nunca commitear claves privadas.

## Notas de operación

- **Esquema de BD:** lo gestiona **Flyway** (`backend/src/main/resources/db/migration/V1..V7`).
  El backend arranca con `spring.jpa.hibernate.ddl-auto=none` — nunca dejar que Hibernate
  modifique el esquema en producción.
- **BD ya creada** (como la actual `unbound`): Flyway la *baselinea* en V1 y aplica V2..V6
  (`spring.flyway.baseline-on-migrate=true`). BD vacía: corre V1..V6 desde cero.
- **V6 (Descripción del proyecto v2):** módulos por comunidad, actividades compartidas con
  tipo (Tarea / Anuncio / Material de apoyo), una asignación por apadrinado, entregas con
  versiones, sugerencias, observaciones, exportaciones e historial general. Convierte los
  datos anteriores sin pérdida (cada actividad previa queda con su asignación y el material
  de apoyo por comunidad pasa a ser una actividad de tipo Material de apoyo).
- **Repositorio de documentos:** con `APP_STORAGE_TIPO=s3` (docker-compose) los archivos de
  las entregas, el material de los coordinadores y los PDF/ZIP generados se guardan en el
  servicio `storage` (API S3, volumen `storage_data`); la base de datos solo guarda la clave
  y los metadatos. Para usar otro proveedor S3 (AWS, MinIO, etc.) basta con cambiar
  `APP_STORAGE_S3_ENDPOINT` y las credenciales. Sin esa variable (desarrollo local) se usa
  la carpeta `uploads/`. Los archivos subidos antes de V6 siguen en el volumen
  `uploads_data` y se sirven desde ahí.
- **Exportaciones:** los PDF/ZIP quedan disponibles 24 h (`app.exportaciones.horas-disponible`);
  luego una tarea programada los elimina del repositorio (el registro queda en el historial).
- **Tareas programadas:** cada hora se marcan las tareas vencidas y se envía el recordatorio
  de "próxima fecha límite" (3 días antes).
- **App móvil:** en *Ajustes → API* configurar la URL base. Para el emulador Android:
  `http://10.0.2.2:8081`; para un dispositivo real en la misma red: `http://<IP-del-host>:8081`;
  si solo se expone por nginx: `https://<dominio>`.
- **Escalar:** la app móvil no comparte sesiones (JWT stateless), así que el backend podría
  replicarse detrás de un balanceador. Lo único que habría que cambiar es el límite de
  intentos, que cuenta en memoria de cada instancia (pasarlo a Redis o al balanceador).

## Respaldos

El servicio `backup` (`deploy/backup/`) hace un respaldo completo **todos los días a las
02:00** (hora de Guatemala) en la carpeta `./respaldos` del servidor (git-ignorada):

| Carpeta | Contenido |
|---|---|
| `respaldos/bd/unbound_AAAA-MM-DD_HHMM.dump` | volcado de PostgreSQL (`pg_dump -Fc`); se conservan los últimos **14 días** |
| `respaldos/archivos/` | copia del repositorio S3: entregas, material y PDF/ZIP |
| `respaldos/uploads/` | archivos subidos antes de V6 (volumen `uploads_data`) |

La copia de archivos es incremental y **nunca borra**: si un archivo se elimina del
repositorio, sigue en el respaldo. Horario y retención se cambian en `.env`
(`BACKUP_CRON`, `BACKUP_DIAS`, `BACKUP_TZ`).

```bash
# Respaldo manual (por ejemplo antes de actualizar)
docker compose exec backup respaldar.sh

# Ver el resultado de los respaldos programados
docker compose logs backup

# Restaurar (sin nombre usa el volcado más reciente)
docker compose stop backend
docker compose run --rm backup restaurar.sh unbound_2026-12-30_0200.dump
docker compose start backend
```

> **Importante:** `./respaldos` está en el mismo servidor. Si se pierde el disco, se pierden
> también los respaldos. Copiar esa carpeta **fuera del servidor** con regularidad (disco
> externo, Google Drive / OneDrive, otro servidor). Los volcados contienen datos personales
> de los apadrinados: guardarlos en un lugar con acceso restringido.

## Pruebas

```bash
# Pruebas unitarias del backend (JDK 21; sin Java local se pueden correr en Docker)
docker run --rm -v "$PWD/backend:/app" -w /app maven:3.9-eclipse-temurin-21-alpine \n  mvn -q test "-Dtest=!BackendApplicationTests" -Dsurefire.failIfNoSpecifiedTests=false

# Prueba de extremo a extremo del flujo completo (con la pila levantada)
node faseG_tests.mjs
```

## Comandos útiles

```bash
docker compose down            # detener (los volúmenes persisten)
docker compose up -d --build backend   # reconstruir solo el backend
docker compose exec backend java -jar app.jar --help   # dentro del contenedor
docker compose logs web -f
```
