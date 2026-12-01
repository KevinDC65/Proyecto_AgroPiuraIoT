# 01 · Instalación y ejecución

## Requisitos

| Herramienta | Versión | Comprobación |
|---|---|---|
| JDK | **25** (el proyecto no compila con 17 ni 21) | `java -version` |
| PostgreSQL | 15 o superior (probado con 18) | `psql --version` |
| Git | cualquiera reciente | `git --version` |
| Maven | no hace falta instalarlo: se usa el wrapper `mvnw` | — |

### JDK 25 cuando hay otras versiones instaladas

Maven usa el JDK al que apunta `JAVA_HOME`. Si en el equipo hay varias versiones:

- **Solo para la terminal actual** (no afecta a otros proyectos):
  ```powershell
  $env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.4.1"
  $env:Path = "$env:JAVA_HOME\bin;$env:Path"
  ```
- **De forma permanente:** Panel de control → Sistema → Variables de entorno → definir
  `JAVA_HOME` con la ruta del JDK 25 y poner `%JAVA_HOME%\bin` (o la ruta completa) antes
  de cualquier otra entrada de Java en `Path`. No desinstalar los otros JDK: un proyecto que
  necesite otra versión puede usar su propio `JAVA_HOME` o configurarla en el IDE.
- **IntelliJ IDEA:** File → Project Structure → SDK = 25.
- **VS Code:** la extensión de Java toma `JAVA_HOME` o `java.jdt.ls.java.home`.

Después de cambiar variables de entorno hay que cerrar y abrir de nuevo la terminal y el IDE.

## 1. Crear la base de datos

```powershell
createdb -h localhost -U postgres agropiura
psql -h localhost -U postgres -d agropiura -f database/esquema.sql
```

`database/esquema.sql` crea las 13 tablas con sus claves, relaciones e índices. Los
catálogos (`roles`, `tipo_sensor`) y el administrador de demostración **no** van en el
script: los crea la aplicación al arrancar (`config/DataSeeder`).

**Si ya tenías la BD creada con el DDL anterior del informe**, no la borres: ejecuta solo
los índices y restricciones nuevos (el script se puede ejecutar varias veces):

```powershell
psql -h localhost -U postgres -d agropiura -f database/indices.sql
```

Y si esa BD tiene cultivos creados antes de los permisos por cultivo (al ingresar no ves
tus cultivos, o el log avisa de cultivos sin administrador), asígnalos a tu usuario:

```powershell
psql -h localhost -U postgres -d agropiura -v correo=tu@correo.com -f database/migracion-datos-anteriores.sql
```

Si tu BD ya existía, aplica también las **migraciones** de `database/migraciones/` que aún
no tengas, en orden de fecha (todas se pueden ejecutar varias veces):

```powershell
psql -h localhost -U postgres -d agropiura -f database/migraciones/2026-11-25_A1_token_y_conexion_nodo.sql
psql -h localhost -U postgres -d agropiura -f database/migraciones/2026-11-26_A3_lecturas_sin_duplicados.sql
```

Detalle de tablas y scripts en [04-base-de-datos.md](04-base-de-datos.md).

## 2. Configuración local

```powershell
copy src\main\resources\application.properties.example src\main\resources\application.properties
```

`application.properties` está en `.gitignore` (regla `*.properties`): **nunca** se sube al
repositorio. Las credenciales se leen de variables de entorno:

| Variable | Obligatoria | Por defecto | Uso |
|---|---|---|---|
| `DB_URL` | no | `jdbc:postgresql://localhost:5432/agropiura` | Conexión JDBC |
| `DB_USER` | no | `postgres` | Usuario de PostgreSQL |
| `DB_PASSWORD` | **sí** | vacío | Clave de PostgreSQL |
| `OPENWEATHER_API_KEY` | no | vacío | Clima en el dashboard (RF-06). Sin ella el panel de clima se oculta y el resto funciona |
| `ADMIN_DEMO_CLAVE` | fuera de local, sí | `AgroAdmin2026` | Clave del administrador de demostración |

Otras propiedades útiles (en `application.properties`):

| Propiedad | Valor por defecto | Para qué |
|---|---|---|
| `agro.demo.admin.habilitado` | `true` | `false` desactiva el administrador de demostración |
| `clima.cache.minutos` | `30` | Minutos que se guarda en caché el clima de cada ubicación |
| `clima.openweather.url` | API 2.5 oficial | Cambiar el proveedor o usar un simulador |
| `spring.jpa.hibernate.ddl-auto` | `validate` | **No cambiar**: Hibernate solo comprueba el esquema, nunca lo modifica |

La clave gratuita de OpenWeatherMap se obtiene en <https://openweathermap.org/api>.

## 3. Ejecutar

```powershell
.\mvnw.cmd spring-boot:run
```

O compilar y ejecutar el JAR:

```powershell
.\mvnw.cmd -DskipTests package
java -jar target\AgroPiuraIoT-0.0.1-SNAPSHOT.jar
```

La aplicación queda en <http://localhost:8080>. Para otro puerto: `--server.port=8081`.

Al arrancar por primera vez, el log muestra:

```
Catálogo roles sembrado: administrador, colaborador
Catálogo tipo_sensor sembrado con 4 tipos
Usuario administrador de demostración sembrado: admin@agropiura.com
```

y una advertencia si el administrador demo usa la clave pública por defecto.

Los logs se guardan también en `logs/agropiura.log` (carpeta ignorada por git).

## 4. Primer recorrido

1. Ingresar con `admin@agropiura.com` / `AgroAdmin2026`.
2. **Cultivos → Nuevo cultivo.** Con latitud y longitud aparece en el mapa.
3. En el detalle del cultivo, **Registrar nodo nuevo**: el nodo nace con un sensor por cada
   tipo del catálogo.
4. **Umbrales:** definir mínimo y máximo de cada variable.
5. **Simular lectura** en el detalle del cultivo: genera una lectura por sensor, como si
   llegara de un ESP32. Alrededor del 20 % sale fuera de rango para generar alertas.
6. Revisar **Dashboard**, **Alertas**, **Histórico** (con exportación a Excel) y **Mapa**.

## 5. Pruebas

```powershell
.\mvnw.cmd test
```

Las pruebas usan la BD local configurada; cada prueba corre en una transacción que se
revierte, así que no dejan datos. Detalle en [07-pruebas-y-verificacion.md](07-pruebas-y-verificacion.md).

## 6. Javadoc

```powershell
.\mvnw.cmd javadoc:javadoc
```

Se genera en `target/site/apidocs`.

## 7. Ejecución rápida con Docker

Permite levantar la aplicación y PostgreSQL sin instalar JDK 25 ni PostgreSQL en el equipo.
Solo requiere **Docker Engine / Docker Desktop** con Docker Compose v2 (`docker compose version`).

```bash
docker compose up --build
```

Al iniciar por primera vez:

1. El contenedor `db` (`postgres:17-alpine`) crea la base de datos `agropiura` y aplica
   automáticamente `database/esquema.sql`.
2. Cuando PostgreSQL supera su `healthcheck` (`pg_isready`), se compila e inicia `app`
   (build multi-stage con JDK 25 y ejecución en JRE 25 con usuario no-root `agropiura`).
3. La aplicación queda disponible en <http://localhost:8080>.

Variables opcionales que se pueden sobrescribir antes de ejecutar `docker compose up`:

| Variable | Por defecto en Compose | Uso |
|---|---|---|
| `POSTGRES_DB` | `agropiura` | Nombre de la base de datos |
| `POSTGRES_USER` | `postgres` | Usuario de PostgreSQL |
| `POSTGRES_PASSWORD` | `agropiura_dev_2026` | Contraseña de PostgreSQL (cambiar fuera de desarrollo) |
| `APP_PORT` | `8080` | Puerto expuesto en el host para la app web |
| `DB_PORT` | `5432` | Puerto expuesto en el host para PostgreSQL |
| `OPENWEATHER_API_KEY` | vacío | Clave de OpenWeatherMap para el módulo de clima |
| `SPRING_PROFILES_ACTIVE` | vacío | Definir `prod` para activar el perfil de producción |
| `COOKIE_SECURE` | `false` | En `prod` sobre HTTPS usar `true`; en HTTP local dejar `false` |

Comandos útiles:

```bash
# Detener contenedores conservando los datos de PostgreSQL
docker compose down

# Detener y eliminar también volúmenes (reinicio limpio desde esquema.sql)
docker compose down -v
```

## 8. Carga de datos de demostración (`database/datos-demo.sql`)

Para demostraciones, pruebas visuales o presentaciones, el script `database/datos-demo.sql`
puebla una base de datos creada con `database/esquema.sql` con:

- Catálogos (`roles`, `tipo_sensor`) y cuentas demo documentadas en
  [10-usuarios-de-prueba.md](10-usuarios-de-prueba.md).
- **4 cultivos reales de Piura** con coordenadas válidas: Mango en Tambogrande, Limón en
  Chulucanas, Banano en Sullana y Arroz en Catacaos (Bajo Piura).
- **4 nodos IoT** (3 en línea y 1 sin conexión para demostrar estados y `alerta_nodo`),
  16 sensores y umbrales agronómicos basados en fuentes MIDAGRI/FAO.
- **30 días de lecturas** (cada 2 horas) más episodios de alerta abiertos y cerrados con sus
  notificaciones.

El script es **idempotente**: se puede ejecutar más de una vez (antes o después de arrancar la
aplicación) sin duplicar registros ni violar restricciones únicas.

**Con PostgreSQL local:**

```bash
psql -h localhost -U postgres -d agropiura -v ON_ERROR_STOP=1 -f database/datos-demo.sql
```

**Con Docker Compose en ejecución:**

```bash
docker compose exec -T db psql -U postgres -d agropiura -v ON_ERROR_STOP=1 < database/datos-demo.sql
```

También puede descomentar el montaje `02-datos-demo.sql` en `docker-compose.yml` para que los
datos de demostración se carguen automáticamente al inicializar un volumen vacío.

## 9. Configuración con perfil de producción (`prod`)

Para desplegar fuera de un equipo local se provee la plantilla
`src/main/resources/application-prod.properties.example`, que:

- Desactiva las cuentas de demostración (`agro.demo.admin.habilitado=false`).
- Mantiene `spring.jpa.hibernate.ddl-auto=validate`, `open-in-view=false` y `show-sql=false`.
- Oculta trazas y mensajes internos de error (`server.error.include-stacktrace=never`,
  `server.error.include-message=never`).
- Configura cookies de sesión seguras (`HttpOnly`, `Secure` configurable con `COOKIE_SECURE`,
  `SameSite=Lax`).
- Escribe logs en archivo (`logging.file.name=${LOG_FILE:logs/agropiura.log}`).
- Exige todas las credenciales desde variables de entorno (`DB_URL`, `DB_USER`, `DB_PASSWORD`,
  `OPENWEATHER_API_KEY`), sin valores secretos en el repositorio.

**Ejecución local/servidor con JAR:**

```bash
cp src/main/resources/application-prod.properties.example src/main/resources/application-prod.properties

export DB_URL="jdbc:postgresql://localhost:5432/agropiura"
export DB_USER="agropiura_app"
export DB_PASSWORD="tu-clave-segura-aqui"
export OPENWEATHER_API_KEY="tu-api-key-opcional"
export SPRING_PROFILES_ACTIVE="prod"
# Si no hay HTTPS delante en una prueba local: export COOKIE_SECURE="false"

java -jar target/AgroPiuraIoT-1.0.0.jar
```

**Ejecución con Docker en perfil `prod`:**

```bash
SPRING_PROFILES_ACTIVE=prod POSTGRES_PASSWORD=tu-clave-segura COOKIE_SECURE=false docker compose up --build
```

Al arrancar con `SPRING_PROFILES_ACTIVE=prod`, `DataSeeder` siembra únicamente los catálogos
(`roles`, `tipo_sensor`, `plantilla_umbral`) y **no** crea los usuarios de demostración.

## 10. Despliegue en Heroku (Container Stack)

El repositorio incluye `heroku.yml`, `Dockerfile` y `docker-entrypoint.sh` listos para
desplegar en Heroku con Java 25:

- `docker-entrypoint.sh` lee el puerto dinámico `$PORT`, limita la RAM (`-XX:MaxRAMPercentage=75.0`)
  y convierte automáticamente `DATABASE_URL` de Heroku Postgres (`postgres://...`) en `DB_URL`
  (`jdbc:postgresql://...?sslmode=require`), `DB_USER` y `DB_PASSWORD`.

```bash
# 1. Crear app en Heroku con stack container y PostgreSQL
heroku create agropiura-iot
heroku stack:set container -a agropiura-iot
heroku addons:create heroku-postgresql:essential-0 -a agropiura-iot

# 2. Cargar el esquema inicial (obligatorio por ddl-auto=validate)
heroku pg:psql -a agropiura-iot < database/esquema.sql
# Opcional: cargar datos de demostración de Piura
# heroku pg:psql -a agropiura-iot < database/datos-demo.sql

# 3. Configurar perfil de producción (y clave de clima opcional)
heroku config:set SPRING_PROFILES_ACTIVE=prod COOKIE_SECURE=true -a agropiura-iot
# Opcional: heroku config:set OPENWEATHER_API_KEY=tu_clave -a agropiura-iot

# 4. Desplegar
git push heroku main
heroku logs --tail -a agropiura-iot
```

> **Nota para ESP32-C6 en Heroku:** Heroku sirve todas las aplicaciones por **HTTPS**
> (`https://<tu-app>.herokuapp.com/api/telemetria`). Asegúrate de que el firmware use
> `WiFiClientSecure` al apuntar a una URL `https://`.

## Problemas frecuentes

| Síntoma | Causa | Solución |
|---|---|---|
| `release version 25 not supported` o `invalid target release: 25` | Maven está usando un JDK anterior | Apuntar `JAVA_HOME` al JDK 25 (ver arriba) |
| `password authentication failed for user "postgres"` | Falta `DB_PASSWORD` o es incorrecta | Definir la variable de entorno y reiniciar la terminal |
| `Schema-validation: missing table [...]` | La BD no tiene el esquema | Ejecutar `database/esquema.sql` |
| `Schema-validation: missing column [...]` | La BD es anterior a una migración | Ejecutar los scripts pendientes de `database/migraciones/` (ver arriba) |
| `Schema-validation: wrong column type` | El esquema de la BD no coincide con las entidades | Comparar con `database/esquema.sql`; no cambiar `ddl-auto` |
| `Port 8080 was already in use` | Otra instancia corriendo | Cerrarla o usar `--server.port=8081` |
| El panel de clima no aparece | Sin `OPENWEATHER_API_KEY` o el cultivo no tiene ubicación | Es el comportamiento esperado |
| El mapa muestra un aviso en lugar del mapa | Sin internet: Leaflet y los mapas se cargan de internet | Conectarse a internet |
| Un cultivo no aparece en el mapa | No tiene latitud y longitud | Editar el cultivo y completarlas |
| "Simular lectura" avisa que no hay nodos | El cultivo no tiene nodos con sensores | Registrar un nodo en el detalle del cultivo, o ejecutar `migracion-datos-anteriores.sql` si son nodos antiguos |
| Al ingresar no aparece ningún cultivo, aunque la BD tiene datos | Los cultivos no tienen administrador (datos anteriores a los permisos por cultivo) | `database/migracion-datos-anteriores.sql` con tu correo |
| No sé con qué cuenta entrar | — | Ver [10-usuarios-de-prueba.md](10-usuarios-de-prueba.md) |
