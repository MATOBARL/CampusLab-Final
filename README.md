# CampusLab — Plataforma de Gestión y Analítica de Laboratorios (Monorepo)

Sistema distribuido orientado a eventos en alta disponibilidad para la reserva, catálogo y monitoreo en tiempo real de laboratorios universitarios, desarrollado con **Angular 22**, **Spring Boot 3 (Java 17)**, **Spring Data JPA (PostgreSQL Cloud)**, **Apache Kafka (Clúster 3 Brokers)**, **RabbitMQ (Clúster 2 Nodos)** y **Microsoft Entra ID (Azure AD)**.

---

## Arquitectura del Sistema

Todo el ecosistema está orquestado mediante un único `docker-compose.yml` en la raíz del repositorio bajo la red aislada `campuslab-network`:

- **Proxy Inverso & SSL (`caddy`):** Punto de entrada único (puertos `80` y `443`). Gestiona certificados HTTPS automáticos mediante Let's Encrypt y `sslip.io` (requisito obligatorio de Azure AD/MSAL en producción).
- **Frontend (`campuslab-frontend`):** SPA en Angular servida sobre Nginx (`1.27-alpine`), que enruta internamente `/api/*` hacia el BFF sin exponer microservicios internos ni requerir configuración de CORS.
- **Backend for Frontend (`ms-campuslab-bff`):** Gateway REST, validación JWT contra Microsoft Entra ID (puerto `8080`) y endpoints administrativos de clúster para Kafka (`/api/bff/kafka/*`) y RabbitMQ (`/api/bff/rabbit/*`).
- **Microservicios de Dominio y Persistencia Cloud:**
  - `ms-campuslab-bookings`: Gestión de reservas persistidas en **PostgreSQL Cloud (JPA)** y productor dual de eventos hacia RabbitMQ y Kafka.
  - `ms-campuslab-catalog`: Gestión de recursos de laboratorio persistidos en **PostgreSQL Cloud (JPA)** y consumidor de streams de reservas.
  - `ms-campuslab-reports`: Agregación de métricas analíticas en tiempo real desde Kafka y consumidor de errores en Dead Letter Queue (`campuslab.bookings.dlq`).
- **Infraestructura de Mensajería en Alta Disponibilidad:**
  - **Clúster Zookeeper (3 Nodos):** `zookeeper-1`, `zookeeper-2`, `zookeeper-3` con quórum distribuido.
  - **Clúster Apache Kafka (3 Brokers):** `kafka-1`, `kafka-2`, `kafka-3` con factor de replicación 3 (`campuslab.bookings.stream`, `campuslab.analytics.metrics`).
  - **Clúster RabbitMQ (2 Nodos):** `rabbitmq-1` y `rabbitmq-2` unidos mediante Erlang Cookie (`CAMPUSLAB_SECRET_CLUSTER_COOKIE`), intercambio `campuslab.exchange` y cola de respaldo `campuslab.bookings.dlq`.
  - **Kafka UI:** Monitor visual del clúster Kafka de 3 brokers (puerto `8090`).

---

## Requisitos Previos en AWS (EC2) y Base de Datos Cloud

1. **Base de Datos PostgreSQL en la Nube:** Contar con una instancia PostgreSQL activa (ej. **AWS RDS**, **Neon** o **Supabase**) y su cadena de conexión JDBC (`jdbc:postgresql://...`). Las tablas `bookings` y `resources` se crean y pueblan automáticamente al iniciar los microservicios (`ddl-auto: update`).
2. **Sistema Operativo (AMI):** Ubuntu Server `24.04 LTS` (64-bit x86).
3. **Tipo de Instancia:** **`t3.xlarge`** (4 vCPU, 16 GB RAM) recomendada para levantar los 14 contenedores simultáneamente, o **`t3.large`** (2 vCPU, 8 GB RAM) con Swap activo. *(No utilizar `t2.micro` ni `t3.small`).*
4. **Almacenamiento (EBS):** Mínimo **`30 GB`** tipo `gp3`.
5. **Security Group (Reglas de Entrada / Inbound):**

| Tipo | Protocolo | Puerto | Origen | Propósito |
| :--- | :--- | :--- | :--- | :--- |
| SSH | TCP | `22` | Tu IP / `0.0.0.0/0` | Administración por terminal |
| HTTP | TCP | `80` | `0.0.0.0/0` | Redirección automática a HTTPS y validación ACME |
| HTTPS | TCP | `443` | `0.0.0.0/0` | Acceso principal a la aplicación CampusLab |
| Custom TCP | TCP | `8080` | `0.0.0.0/0` | *(Opcional)* Acceso directo API BFF / Swagger / Admin |
| Custom TCP | TCP | `8090` | `0.0.0.0/0` | *(Opcional)* Panel visual Kafka UI |
| Custom TCP | TCP | `15672` | `0.0.0.0/0` | *(Opcional)* Panel RabbitMQ Management (`guest` / `guest`) |

---

## Guía de Despliegue Paso a Paso en AWS EC2

### Paso 1: Conectar a la instancia EC2 e instalar Docker

Conéctate por SSH usando tu llave `.pem`:
```bash
ssh -i "tu-llave.pem" ubuntu@<IP-PUBLICA-EC2>
```

Instala Docker, Docker Compose v2 y Git:
```bash
sudo apt-get update
sudo apt-get install -y docker.io docker-compose-v2 git
sudo systemctl enable --now docker
sudo usermod -aG docker $USER
newgrp docker
```

### Paso 2: Clonar el repositorio y configurar `.env`(PostgreSQL Cloud + HTTPS)

Clona este repositorio en la instancia EC2, copia la plantilla `.env.example` a `.env` y configura tanto la base de datos cloud como el dominio automático `sslip.io`:

```bash
git clone <URL_DE_ESTE_REPOSITORIO>
cd CampusLab
cp .env.example .env

# Detecta la IP pública de EC2 y actualiza DOMAIN_NAME automáticamente
PUBLIC_IP=$(curl -s [http://checkip.amazonaws.com](http://checkip.amazonaws.com))
sed -i "s|DOMAIN_NAME=localhost|DOMAIN_NAME=${PUBLIC_IP}.sslip.io|g" .env

# Edita .env para pegar tus credenciales reales de PostgreSQL Cloud (SPRING_DATASOURCE_*)
nano .env

echo "URL de acceso HTTPS: https://${PUBLIC_IP}.sslip.io"
```

### Paso 3: Compilar y levantar todos los servicios

Ejecuta Docker Compose desde la raíz `CampusLab/`. La primera ejecución tardará entre 5 y 8 minutos mientras compila los 4 microservicios Java y el bundle de Angular:

```bash
docker compose up -d --build
```

Verifica que los clústeres de Zookeeper, Kafka y RabbitMQ estén saludables (`healthy`) y los microservicios en ejecución (`Up`):
```bash
docker compose ps
```

### Paso 4: Registrar la URL HTTPS en Microsoft Entra ID (Azure AD)

Microsoft Entra ID bloquea el inicio de sesión si la URL de retorno no está autorizada explícitamente y no usa HTTPS:

1. Copia la URL generada en el Paso 2 (`https://<IP-PUBLICA-EC2>.sslip.io`).
2. Ingresa al **Portal de Azure** $\rightarrow$ **Microsoft Entra ID** $\rightarrow$ **App registrations** $\rightarrow$ selecciona la aplicación **CampusLab**.
3. Ve a **Authentication** $\rightarrow$ sección **Single-page application (SPA)** $\rightarrow$ **Add URI**.
4. Pega `https://<IP-PUBLICA-EC2>.sslip.io` y haz clic en **Save**.

---

## Verificación y Pruebas en Vivo

* **Aplicación Principal:** `https://<IP-PUBLICA-EC2>.sslip.io`
* **Verificar Clúster RabbitMQ (2 nodos activos):**
```bash
docker exec campuslab-rabbitmq-1 rabbitmqctl cluster_status
```
* * *(Debe mostrar `rabbit@rabbitmq-1` y `rabbit@rabbitmq-2` en `Running Nodes`).*
* **Verificar Clúster Kafka (3 brokers) y Tópicos:** Accede a `http://<IP-PUBLICA-EC2>:8090` (Kafka UI) o consulta `/audit` en la aplicación web (con usuario rol `ADMIN` o `TECNICO`).
* **Panel RabbitMQ Management:** `http://<IP-PUBLICA-EC2>:15672` (Credenciales: `guest` / `guest`)
* **Endpoints Administrativos del BFF:**
* * Kafka CRUD de Tópicos: `GET /api/bff/kafka/cluster`, `POST /api/bff/kafka/topics`, `PUT /api/bff/kafka/topics/{name}`, `DELETE /api/bff/kafka/topics/{name}`
* * RabbitMQ Admin & Colas/DLQ: `GET /api/bff/rabbit/overview`, `GET /api/bff/rabbit/queues`, `POST /api/bff/rabbit/publish`

---

## Solución de Problemas Frecuentes en EC2

* **Error `SPRING_DATASOURCE_URL` / fallo al iniciar `bookings` o `catalog`:** Asegúrate de haber copiado `.env.example` a `.env` y rellenado `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME` y `SPRING_DATASOURCE_PASSWORD` antes de ejecutar `docker compose up`.
* **Error `AADSTS50011` al iniciar sesión:** La URL de redirección no coincide con las registradas en Azure AD. Asegúrate de entrar usando `https://<IP-PUBLICA-EC2>.sslip.io` (con `https://` y el sufijo `.sslip.io`, no con la IP numérica directa) y verifica que esté guardada en **Single-page application** en Azure.
* **El servidor se congela durante `docker compose up --build`:** Ocurre si se eligió una instancia con poca RAM (`t2.micro` o `t3.small`). Cambia el tipo de instancia a `t3.large` o añade memoria Swap temporalmente en Ubuntu:
  ```bash
  sudo fallocate -l 4G /swapfile && sudo chmod 600 /swapfile && sudo mkswap /swapfile && sudo swapon /swapfile
  ```
* **Revisar logs de un servicio específico:**
  ```bash
  docker compose logs -f ms-campuslab-bff
  docker compose logs -f caddy
  ```