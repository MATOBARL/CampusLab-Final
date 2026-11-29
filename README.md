# CampusLab — Plataforma de Gestión y Analítica de Laboratorios (Monorepo)

Sistema distribuido orientado a eventos para la reserva, catálogo y monitoreo en tiempo real de laboratorios universitarios, desarrollado con **Angular 22**, **Spring Boot 3 (Java 17)**, **Apache Kafka**, **RabbitMQ** y **Microsoft Entra ID (Azure AD)**.

---

## Arquitectura del Sistema

Todo el ecosistema está orquestado mediante un único `docker-compose.yml` en la raíz del repositorio bajo la red aislada `campuslab-network`:

* **Proxy Inverso & SSL (`caddy`):** Punto de entrada único (puertos `80` y `443`). Gestiona certificados HTTPS automáticos mediante Let's Encrypt y `sslip.io` (requisito obligatorio de Azure AD/MSAL en producción).
* **Frontend (`campuslab-frontend`):** SPA en Angular servida sobre Nginx (`1.27-alpine`), que además enruta internamente `/api/*` hacia el BFF sin exponer microservicios internos ni requerir configuración de CORS.
* **Backend for Frontend (`ms-campuslab-bff`):** Gateway REST y validación JWT contra Microsoft Entra ID (puerto interno `8080`).
* **Microservicios de Dominio:**
  * `ms-campuslab-bookings`: Gestión de reservas y productor de eventos hacia RabbitMQ y Kafka.
  * `ms-campuslab-catalog`: Gestión de recursos de laboratorio y consumidor de streams de reservas.
  * `ms-campuslab-reports`: Agregación de métricas analíticas en tiempo real desde Kafka.
* **Infraestructura de Mensajería:**
  * **Apache Kafka + Zookeeper (`7.6.0`):** Streaming de eventos en tiempo real (`campuslab.bookings.stream`, `campuslab.analytics.metrics`).
  * **RabbitMQ (`3-management-alpine`):** Colas de mensajería asíncrona (panel web en puerto `15672`).
  * **Kafka UI:** Monitor visual del clúster Kafka (puerto `8090`).

---

## Requisitos Previos en AWS (EC2)

Para evitar fallos por falta de memoria RAM durante la compilación paralela de Maven/Angular y la ejecución simultánea de las máquinas virtuales Java (JVM) y Kafka, se deben respetar las siguientes especificaciones al crear la instancia EC2:

1. **Sistema Operativo (AMI):** Ubuntu Server `24.04 LTS` (64-bit x86).
2. **Tipo de Instancia:** **`t3.large`** (2 vCPU, 8 GB RAM) o **`t3.xlarge`** (4 vCPU, 16 GB RAM). *(No utilizar `t2.micro` ni `t3.small`).*
3. **Almacenamiento (EBS):** Mínimo **`30 GB`** tipo `gp3`.
4. **Security Group (Reglas de Entrada / Inbound):**

| Tipo | Protocolo | Puerto | Origen | Propósito |
| :--- | :--- | :--- | :--- | :--- |
| SSH | TCP | `22` | Tu IP / `0.0.0.0/0` | Administración por terminal |
| HTTP | TCP | `80` | `0.0.0.0/0` | Redirección automática a HTTPS y validación ACME |
| HTTPS | TCP | `443` | `0.0.0.0/0` | Acceso principal a la aplicación CampusLab |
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

### Paso 2: Clonar el repositorio y configurar el dominio HTTPS

Clona este repositorio en la instancia EC2 y genera el archivo `.env` con la IP pública asignada por AWS usando el servicio gratuito `sslip.io`:

```bash
git clone <URL_DE_ESTE_REPOSITORIO>
cd CampusLab

# Detecta la IP pública de EC2 y configura el dominio para HTTPS automático
PUBLIC_IP=$(curl -s http://checkip.amazonaws.com)
echo "DOMAIN_NAME=${PUBLIC_IP}.sslip.io" > .env
echo "URL de acceso HTTPS: https://${PUBLIC_IP}.sslip.io"
```

### Paso 3: Compilar y levantar todos los servicios

Ejecuta Docker Compose desde la raíz `CampusLab/`. La primera ejecución tardará entre 4 y 7 minutos mientras compila los 4 microservicios Java y el bundle de Angular:

```bash
docker compose up -d --build
```

Verifica que los contenedores estén corriendo y saludables (`healthy` / `Up`):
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
* **Módulo de Auditoría y Streaming Kafka:** Inicia sesión con un usuario con rol `ADMIN` o `TECNICO` y navega a `/audit` para inspeccionar tópicos, particiones, métricas en tiempo real cada 5 segundos y publicar eventos JSON de prueba.
* **Kafka UI:** `http://<IP-PUBLICA-EC2>:8090`
* **RabbitMQ Management:** `http://<IP-PUBLICA-EC2>:15672` (Credenciales: `guest` / `guest`)

---

## Solución de Problemas Frecuentes en EC2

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