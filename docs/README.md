# AgroPiura IoT · v1.0.0

Plataforma web e IoT para monitorear cultivos de pequeños y medianos agricultores de Piura.
Nodos sensores ESP32 autenticados por token miden humedad de suelo, humedad ambiente,
temperatura y pH; la aplicación valida rangos físicos, evalúa cada lectura contra los
umbrales del cultivo, agrupa alertas por episodio y severidad, notifica a los usuarios con
acceso y presenta indicadores de gestión, histórico y reportes Excel.

Proyecto académico (UTP) · **Versión `1.0.0`** · Java 25, Spring Boot 4.1.1 y PostgreSQL.

## Inicio rápido

```powershell
# 1. Base de datos (una sola vez)
createdb -h localhost -U postgres agropiura
psql -h localhost -U postgres -d agropiura -f database/esquema.sql

# 2. Configuración local (una sola vez)
copy src\main\resources\application.properties.example src\main\resources\application.properties
$env:DB_PASSWORD = "tu_clave_de_postgres"

# 3. Ejecutar
.\mvnw.cmd spring-boot:run
```

Abrir <http://localhost:8080> e ingresar con `admin@agropiura.com` / `AgroAdmin2026`
(administrador de demostración, solo para entorno local). Las demás cuentas de prueba
están en [10-usuarios-de-prueba.md](10-usuarios-de-prueba.md).

La guía completa —con requisitos, variables de entorno, ejecución del JAR
`AgroPiuraIoT-1.0.0.jar`, Docker Compose y solución de problemas— está en
[01-instalacion-y-ejecucion.md](01-instalacion-y-ejecucion.md).

## Documentación

| Documento | Contenido |
|---|---|
| [01 · Instalación y ejecución](01-instalacion-y-ejecucion.md) | Requisitos, base de datos, variables de entorno, ejecución, Docker y problemas frecuentes |
| [02 · Arquitectura](02-arquitectura.md) | Capas, paquetes, flujo de una lectura, auditoría y decisiones técnicas |
| [03 · Funcionalidades y rutas](03-funcionalidades-y-rutas.md) | Requerimientos RF-01 a RF-08, pantallas y tabla de rutas |
| [04 · Base de datos](04-base-de-datos.md) | Tablas, relaciones, borrados en cascada, índices, migraciones y scripts |
| [05 · Seguridad y permisos](05-seguridad-y-permisos.md) | Login, bloqueo por intentos, roles por cultivo, API Bearer stateless, CSRF, CSP y manejo de errores |
| [06 · Diseño de interfaz](06-diseno-de-interfaz.md) | Sistema visual, componentes, accesibilidad y uso en celular |
| [07 · Pruebas y verificación](07-pruebas-y-verificacion.md) | Suite automática, plan formal de pruebas de aceptación (`CA-01`–`CA-19`) y checklist de instalación limpia |
| [08 · Registro de cambios](08-registro-de-cambios.md) | Historial detallado de entregas y cambios del proyecto |
| [09 · Reglas del proyecto](09-reglas-del-proyecto.md) | Reglas obligatorias para colaborar y zonas protegidas |
| [10 · Usuarios de prueba](10-usuarios-de-prueba.md) | Cuentas de prueba de la BD local, contraseñas y rol de cada una |
| [11 · Plan de sprints](11-plan-de-sprints.md) | Frentes de trabajo (A–E), tareas por sprint y criterios de cierre |
| [12 · API de lecturas](12-api-de-lecturas.md) | Contrato JSON de `POST /api/telemetria`, token por nodo, validación física, deduplicación y estado de nodos |
| [13 · Reglas agronómicas](13-reglas-agronomicas.md) | Umbrales por cultivo con fuentes MIDAGRI/FAO, sensor dañado, severidad, episodios, recomendaciones y escenarios |
| [14 · Guion de presentación](14-guion-presentacion.md) | Guion de sustentación y demo en vivo (15–20 min), Plan B sin internet/ESP32 y preguntas frecuentes del jurado |

## Stack

- **Backend:** Java 25, Spring Boot 4.1.1 (Web MVC, Data JPA, Security, Validation), Hibernate
- **Vistas:** Thymeleaf renderizado en servidor, CSS y JavaScript planos (sin build de frontend)
- **Base de datos:** PostgreSQL 15 o superior (probado con 18)
- **Librerías:** Apache POI (Excel), Guava (caché), Apache Commons Lang3, Logback
- **Frontend:** Chart.js 4 (local), Leaflet 1.9 + OpenStreetMap (mapa), Google Fonts
- **IoT:** ESP32 (`iot/esp32_agropiura`) + simuladores de nodo en Python y PowerShell (`iot/`)
- **Integración externa:** OpenWeatherMap (clima, opcional y con caché)
- **Build y pruebas:** Maven Wrapper, JUnit 5, MockMvc

## Estructura del repositorio

```
Proyecto_AgroPiuraIoT/
├── .github/workflows/ci.yml        # Integración continua (JDK 25 + PostgreSQL 17)
├── Dockerfile                      # Imagen multi-stage (JDK 25 → JRE 25)
├── docker-compose.yml              # Despliegue local app + PostgreSQL 17
├── database/
│   ├── esquema.sql                 # Esquema completo para una BD nueva
│   ├── datos-demo.sql              # Datos demo de Piura (4 cultivos, 30 días de lecturas)
│   ├── indices.sql                 # Índices y restricciones para BD ya existentes
│   ├── migracion-datos-anteriores.sql
│   └── migraciones/                # Migraciones SQL idempotentes por sprint
├── docs/                           # Documentación técnica y operativa (01 a 14)
├── iot/                            # Sketch ESP32 y simuladores Python / PowerShell
├── src/main/java/com/utp/AgroPiuraIoT/
│   ├── config/                     # Seguridad (doble cadena + CSP), datos iniciales, avisos globales
│   ├── controller/                 # Controladores web, perfil, actividad, reportes y API de telemetría
│   ├── exception/                  # Errores de dominio (404 y 400)
│   ├── integration/clima/          # Cliente de OpenWeatherMap
│   ├── model/                      # RangoFisico, dto/ y entity/ (14 entidades JPA)
│   ├── port/                       # Interfaces hacia servicios externos
│   ├── repository/                 # Acceso a datos (Spring Data JPA)
│   ├── security/                   # Login, bloqueo, tokens Bearer O(1) de nodos y permisos por cultivo
│   ├── service/                    # Lógica de negocio (alertas, plantillas, recomendaciones, telemetría, auditoría, KPIs, histórico, reportes)
│   └── util/excel/                 # Exportadores a Excel (Apache POI, incluido reporte de 3 hojas)
├── src/main/resources/
│   ├── static/                     # css/app.css, js/app.js, js/chart.umd.min.js, img/favicon.svg
│   ├── templates/                  # Vistas Thymeleaf (components/ tiene layout e iconos)
│   ├── plantillas-umbral.csv       # Plantillas agronómicas MIDAGRI/FAO (B2)
│   ├── recomendaciones.properties  # Catálogo externo de recomendaciones por variable/dirección (B2)
│   ├── application.properties.example
│   ├── application-prod.properties.example
│   └── logback-spring.xml
└── src/test/java/...               # Suite automática (230 pruebas activas en 30 clases, 0 @Disabled)
```

## Equipo

Repositorio: <https://github.com/KevinDC65/Proyecto_AgroPiuraIoT>
