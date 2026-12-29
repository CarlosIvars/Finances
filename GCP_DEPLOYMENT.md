# Guía Definitiva de Despliegue en Google Cloud (Always Free) 🚀

Esta guía contiene el paso a paso exacto para desplegar el proyecto **FinancIAs** en una máquina virtual gratuita de Google Cloud (GCP) utilizando tu arquitectura monolítica actual (Django + React en un solo contenedor) junto a PostgreSQL.

💰 **Objetivo:** 0.00€ al mes para siempre.

---

## 📋 Requisitos Previos
1. Una cuenta de Google.
2. Acceso a la [Consola de Google Cloud](https://console.cloud.google.com/).
3. Una tarjeta de crédito vinculada (Google la pide para verificar identidad, pero garantizamos que el coste será cero si sigues estos pasos al pie de la letra).

---

## 🖥️ Paso 1: Crear la Máquina Virtual (Compute Engine)

1. En el menú de GCP, ve a **Compute Engine > Instancias de VM** y haz clic en **Crear Instancia**.
2. Configura los siguientes parámetros exactos para que entre en el plan gratuito:
   - **Nombre:** `financias-server` (o el que prefieras).
   - **Región:** DEBES elegir una de estas tres: `us-central1` (Iowa), `us-east1` (Carolina del Sur) o `us-west1` (Oregón).
   - **Configuración de la máquina:** Familia de máquinas `E2`, tipo de máquina **`e2-micro`** (1 vCPU compartida, 1 GB de memoria).
   - **Disco de arranque:** Haz clic en *Cambiar*.
     - Sistema Operativo: **Ubuntu**
     - Versión: **Ubuntu 24.04 LTS** (o 22.04 LTS).
     - Tipo de disco: **Disco persistente estándar** (¡Muy importante! No elijas SSD balanceado).
     - Tamaño: **30 GB**.
   - **Firewall:** Marca ambas casillas ✅ *Permitir tráfico HTTP* y ✅ *Permitir tráfico HTTPS*.
3. Haz clic en **Crear**.

---

## 🛠️ Paso 2: Preparar la Máquina Virtual (Comandos Iníciales)

Una vez creada, haz clic en el botón **SSH** en la consola de Google Cloud para abrir una terminal en el navegador.

### 2.1 Crear Memoria Swap (CRÍTICO) ⚠️
Como la máquina solo tiene 1 GB de RAM, al compilar el Frontend (Vite/React) en el servidor, se quedará sin memoria y fallará. Vamos a crear 2 GB de memoria RAM virtual en el disco duro para evitarlo:

```bash
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile
# Hacerlo permanente al reiniciar:
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
```

### 2.2 Instalar Docker y Git
```bash
# Actualizar el sistema
sudo apt update && sudo apt upgrade -y

# Instalar Docker y Docker Compose
sudo apt install -y docker.io docker-compose-v2 git

# Permitir a tu usuario usar docker sin "sudo"
sudo usermod -aG docker $USER
newgrp docker
```

---

## 📂 Paso 3: Clonar tu Código y Configurar `docker-compose.yml`

Descarga tu código fuente a la máquina virtual (puedes usar GitHub, GitLab o pasarlo por SSH).

```bash
git clone https://tu-repositorio/financias.git
cd financias
```

Ahora, vamos a crear el director de orquesta. Crea un archivo llamado `docker-compose.yml` en la raíz de tu proyecto:

```bash
nano docker-compose.yml
```

Pega el siguiente contenido (este archivo usa tu fantástico `Dockerfile` y une Postgres en una red interna privada):

```yaml
version: '3.8'

services:
  database:
    image: postgres:17-alpine
    container_name: financias-db
    restart: always
    environment:
      - POSTGRES_DB=financias
      - POSTGRES_USER=financias
      - POSTGRES_PASSWORD=${DB_PASSWORD}
    volumes:
      - pgdata:/var/lib/postgresql/data
    networks:
      - financias-net

  web:
    build: .
    container_name: financias-web
    restart: always
    depends_on:
      - database
    environment:
      - DB_HOST=database
      - DB_NAME=financias
      - DB_USER=financias
      - DB_PASSWORD=${DB_PASSWORD}
      - SECRET_KEY=${SECRET_KEY}
      - BANKING_ENCRYPTION_KEY=${BANKING_ENCRYPTION_KEY}
      - ADMIN_PASSWORD=${ADMIN_PASSWORD}
      - ALLOWED_HOSTS=${DOMAIN}
      - CSRF_TRUSTED_ORIGINS=https://${DOMAIN}
      - FRONTEND_URL=https://${DOMAIN}
      - NUM_PROXIES=1
    volumes:
      - media:/app/backend/media
    networks:
      - financias-net

  caddy:
    image: caddy:2-alpine
    container_name: financias-caddy
    restart: always
    depends_on:
      - web
    command: caddy reverse-proxy --from ${DOMAIN} --to web:8000
    ports:
      - "80:80"
      - "443:443"
    volumes:
      - caddy:/data
    networks:
      - financias-net

volumes:
  pgdata:
  media:
  caddy:

networks:
  financias-net:
    driver: bridge
```
*(Guarda pulsando `Ctrl+O`, `Enter`, y sal con `Ctrl+X`)*.

### Secretos

La app **no arranca** si faltan. Crea un archivo `.env` junto a `docker-compose.yml` (no lo subas a Git):

```bash
cat > .env <<EOF
DOMAIN=mi-dominio.com
DB_PASSWORD=$(openssl rand -hex 24)
SECRET_KEY=$(openssl rand -hex 48)
BANKING_ENCRYPTION_KEY=$(openssl rand -base64 32 | tr '+/' '-_')
ADMIN_PASSWORD=$(openssl rand -hex 12)
EOF
chmod 600 .env
```

> **Si ya tenías la app desplegada:** conserva tu `DB_PASSWORD` actual. Si no habías definido
> `BANKING_ENCRYPTION_KEY`, tus tokens de Gmail y bancos están cifrados con la clave que era pública:
> tras el cambio, vuelve a conectar Gmail.

---

## 🚀 Paso 4: Desplegar la Aplicación

Con todo configurado, solo tienes que levantar tu proyecto. Esto tardará unos minutos la primera vez ya que:
1. Va a descargar Node.js y compilar tu React.
2. Va a descargar Python y empaquetar tu Django.

```bash
docker compose up -d --build
```

Cuando termine, ve a la consola de GCP, copia la **IP Externa** de tu máquina virtual y sigue el paso 5 para abrir la app en `https://tu-dominio`.

---

## 🌟 Paso 5: Dominio y HTTPS

HTTPS es obligatorio: la sesión viaja en una cookie que el navegador solo envía por conexión segura.
Apunta el registro `A` de tu dominio a la IP externa de la máquina. El contenedor `caddy` obtiene y renueva
el certificado por su cuenta.
