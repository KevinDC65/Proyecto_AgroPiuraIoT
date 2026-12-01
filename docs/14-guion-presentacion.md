# 14 · Guion de presentación y demostración (v1.0.0)

Guía práctica para sustentar **AgroPiura IoT** en **15 a 20 minutos** (presentación + demo en
vivo + ronda de preguntas), incluyendo preparación previa, recorrido paso a paso, **Plan B**
ante fallos técnicos y respuestas a preguntas frecuentes del jurado.

---

## Agenda sugerida (18 minutos)

| Bloque | Duración | Responsable sugerido | Objetivo |
|---|:---:|---|---|
| 1. Apertura y problema en Piura | 2 min | Expositor 1 | Contextualizar el dolor real del agricultor y el valor del sistema |
| 2. Arquitectura y decisiones técnicas | 3 min | Expositor 2 | Explicar solidez técnica, seguridad y motor agronómico |
| 3. Recorrido en vivo (demo guiada) | 10 min | Expositor 3 (+ apoyo terminal) | Mostrar el ciclo completo de punta a punta sin improvisar |
| 4. Calidad, pruebas y cierre | 2 min | Expositor 4 | Evidenciar cobertura de pruebas, CI, Docker y versión `1.0.0` |
| 5. Preguntas del jurado | 3–5 min | Todo el equipo | Responder con respaldo directo en código y documentación |

---

## Preparación 10 minutos antes de presentar

1. **Levantar la aplicación** (local o con `docker compose up`) y verificar que `http://localhost:8080`
   responda antes de proyectar.
2. **Confirmar datos demo cargados** (`database/datos-demo.sql` sobre `database/esquema.sql`):
   parcelas reales en Piura con 30 días de histórico y episodios de alerta.
3. **Tener 3 pestañas/perfiles de navegador listos** (por ejemplo: ventana normal para
   `admin@agropiura.com`, ventana incógnito para `colaborador@agropiura.com` o
   `usuario@agropiura.com`).
4. **Tener una terminal abierta** en la raíz del proyecto con el comando de
   `iot/simulador_nodo.py` (o `iot/simulador-nodo.ps1`) listo para pegar el token del nodo.
5. **Confirmar un respaldo de `AgroPiuraIoT-1.0.0.jar`** compilado (`./mvnw -DskipTests package`)
   y el archivo `database/datos-demo.sql` a mano por si se requiere reiniciar la BD.

### Cuentas de prueba para la demo

| Cuenta | Contraseña | Rol en la demostración |
|---|---|---|
| `admin@agropiura.com` | `AgroAdmin2026` | Administrador de parcelas demo: flujo principal completo |
| `colaborador@agropiura.com` | `AgroColab2026` | Colaborador: visualiza y simula, pero no puede editar ni administrar |
| `usuario@agropiura.com` | `AgroUser2026` | Sin cultivos: demuestra dashboard vacío y aislamiento **403** |

---

## 1. Apertura y problema de negocio en Piura (2 min)

**Mensaje clave:**
- En Piura (valles de Tambogrande, Chulucanas, Sullana y Bajo Piura), pequeños y medianos
  productores de mango, limón, banano y arroz enfrentan **estrés hídrico**, **olas de calor**
  superiores a 35 °C y cambios bruscos de humedad o pH de suelo.
- Cuando se intenta monitorear con sensores básicos, aparecen cuatro problemas reales que
  hacen que el agricultor abandone la herramienta:
  1. **Fatiga de alertas:** si un nodo envía cada 15 minutos durante un día de sequía, un
     sistema ingenuo genera ~96 alertas repetidas.
  2. **Falsas alarmas por sensores dañados:** un cable suelto reporta `pH = 20` o `-50 °C` y
     alarma al productor por un problema que no existe en el cultivo.
  3. **Inseguridad y mezcla de parcelas:** cualquiera podría inyectar lecturas falsas o ver
     cultivos ajenos si no existe autenticación por nodo ni permisos por parcela.
  4. **Datos sin decisión:** tablas infinitas sin indicadores de gestión, tendencias ni
     reportes exportables.
- **Propuesta de valor:** AgroPiura IoT integra sensores ESP32 autenticados por token, un
  motor de alertas **por episodio y severidad**, seguridad granular por cultivo y reportes
  agronómicos listos para la toma de decisiones.

---

## 2. Arquitectura y decisiones técnicas (3 min)

Puntos concretos que conviene proyectar (apoyándose en [02-arquitectura.md](02-arquitectura.md)):

- **Stack moderno y sobrio:** Java 25, Spring Boot 4.1.1 (Web MVC, Data JPA, Security,
  Validation), Thymeleaf renderizado en servidor (sin complejidad de build JS), PostgreSQL 15+
  y Apache POI para reportes `.xlsx`.
- **Integridad del esquema (`ddl-auto=validate` y `open-in-view=false`):** el esquema vive
  en `database/esquema.sql` y migraciones idempotentes. Hibernate valida al arrancar y nunca
  altera tablas en silencio; las consultas cierran dentro del servicio.
- **Doble cadena de seguridad (`SecurityFilterChain`):**
  - `@Order(1)` para `/api/**`: *stateless*, sin CSRF y sin redirección al login. Solo
    `POST /api/telemetria` está expuesto, autenticado con `Authorization: Bearer <token>` por
    nodo (guardado únicamente como hash BCrypt en `dispositivo_iot.token_hash`).
  - `@Order(2)` para la aplicación web: sesión HTTP, CSRF obligatorio en todos los `POST`,
    cabecera `Content-Security-Policy`, bloqueo temporal tras 5 intentos fallidos,
    no enumeración de usuarios y autorización por recurso con
    `@PreAuthorize("@permisos.puedeVer / puedeAdministrar")`.
- **Motor agronómico por episodios e idempotencia:**
  - Antes de evaluar umbrales, `RangoFisico` descarta valores físicamente imposibles
    (humedad 0–100 %, pH 0–14, temperatura −10 a 60 °C) registrando advertencia de falla de sensor.
  - `AlertasService` agrupa lecturas consecutivas fuera de rango en un **episodio único**
    (`abierta`/`cerrada`) con severidad calculada (`leve`, `moderada`, `critica`) y cierre
    automático al retornar al rango.
  - El índice único `uq_lecturas_sensor_fecha (id_sensor, fecha_hora)` garantiza que un
    reenvío de red del ESP32 no duplique lecturas ni alertas.
- **Rendimiento con caché Guava:** caché de umbrales por nodo (5 min, invalidada al cambiar
  umbrales/nodos) y caché de clima OpenWeatherMap por ubicación (30 min, desacoplado tras el
  puerto `ClienteClima`).

---

## 3. Recorrido en vivo paso a paso (10 min)

### Paso 1 · Acceso seguro y protección de cuenta (1 min)
1. Abrir `http://localhost:8080` (portada) y hacer clic en **Ingresar** (`/login`).
2. Introducir una contraseña errónea para mostrar el **mensaje genérico** (no revela si el
   correo existe ni si está inactivo o bloqueado; mencionar que al 5.º fallo la cuenta se
   bloquea 15 minutos y queda auditada).
3. Iniciar sesión como **`admin@agropiura.com`** / **`AgroAdmin2026`**.

### Paso 2 · Dashboard, KPIs de gestión y clima (1.5 min)
1. En `/dashboard`, señalar los indicadores superiores: cultivos activos, episodios abiertos,
   promedios actuales y los **indicadores de gestión** (% de lecturas dentro de rango en los
   últimos 7 días, tiempo medio de atención de alertas y disponibilidad de nodos).
2. Mostrar las tarjetas de cultivos con su banda visual de humedad/temperatura y el **panel de
   clima** (si `OPENWEATHER_API_KEY` está activa; si no, explicar que se oculta de forma
   elegante gracias al puerto `ClienteClima`).

### Paso 3 · Cultivos y mapa en Piura (1.5 min)
1. Ir a **Cultivos** (`/cultivos`) y luego a **Mapa** (`/mapa`) para mostrar las parcelas
   georreferenciadas en Piura (Tambogrande, Chulucanas, Sullana, Bajo Piura) diferenciadas por
   estado (Normal / Alerta / Sin datos).
2. Entrar al detalle de un cultivo (`/cultivos/{id}`): mostrar sus datos, ubicación y la lista
   de nodos con su estado (**En línea**, **Sin conexión** o **Inactivo**) y última conexión.

### Paso 4 · Umbrales y validación por rango físico (1 min)
1. Abrir **Umbrales** (`/cultivos/{id}/umbrales`).
2. Intentar guardar un umbral inválido:
   - Mínimo mayor que máximo (ej. `70` a `30`) → muestra error en el formulario.
   - Valor fuera de rango físico (ej. `pH` máximo `20` o humedad `150`) → rechazado por
     `RangoFisico`.
3. Guardar o confirmar un umbral válido (ej. humedad de suelo `30 – 70 %`).

### Paso 5 · Telemetría autenticada con `iot/simulador_nodo.py` (2 min)
1. Volver al detalle del cultivo (`/cultivos/{id}`) y pulsar **Registrar nodo nuevo** (o
   **Regenerar token** en un nodo de demostración).
2. Destacar el aviso flash con el **token de 43 caracteres**: enfatizar que se muestra **una
   sola vez** porque en la BD solo existe su hash BCrypt. Copiarlo.
3. En la terminal preparada, enviar 3 ciclos con anomalía simulando un ESP32 en campo:
   ```bash
   python iot/simulador_nodo.py --url http://localhost:8080/api/telemetria --token PEGAR_TOKEN --intervalo 2 --ciclos 3 --anomalia
   ```
   *(En Windows sin Python: `.\iot\simulador-nodo.ps1 -Token "PEGAR_TOKEN" -Intervalo 2 -Ciclos 3 -Anomalia`.)*
4. Mostrar en consola las respuestas `HTTP 200` en JSON y recargar `/cultivos/{id}` para ver
   el nodo marcado **En línea** con `ultima_conexion` actualizada.
5. *(Opcional, 20 s)* Enviar una lectura físicamente imposible con `curl` (`ph_suelo = 20`) para
   mostrar `status: "rechazado"` sin generar alerta agronómica.

### Paso 6 · Alertas por episodio y severidad (1 min)
1. Hacer clic en **Alertas** (`/alertas`), señalando el contador del menú lateral.
2. Demostrar que las **3 rondas anómalas** generaron **un único episodio abierto** por
   variable (en lugar de 3 alertas duplicadas), mostrando su **severidad** (texto + indicador
   visual), valor extremo y cantidad de lecturas.
3. Marcar la alerta como **atendida** y la notificación como **leída**; señalar cómo actualiza
   el contador.

### Paso 7 · Histórico con tendencia y reporte Excel multi-hoja (1 min)
1. Entrar a **Histórico** (`/cultivos/{id}/historico`).
2. Mostrar la gráfica interactiva (Chart.js local), el resumen mín/máx/promedio y el indicador
   de **tendencia** por variable respecto a la semana anterior.
3. Aplicar un filtro de fechas y descargar el **reporte Excel** (`.xlsx`); abrirlo brevemente
   para mostrar las hojas organizadas (resumen e indicadores, lecturas y alertas).

### Paso 8 · Perfil, auditoría y aislamiento por roles (1 min)
1. Abrir **Mi perfil** (`/perfil`) y la vista de **Actividad / Auditoría** del cultivo para
   mostrar el registro trazable de eventos (`LOGIN_EXITOSO`, `NODO_TOKEN_REGENERADO`, cambios
   de umbrales/accesos).
2. Cambiar a la ventana incógnito:
   - Ingresar con **`colaborador@agropiura.com`** / **`AgroColab2026`**: mostrar que ve la
     parcela y puede simular lecturas, pero no ve botones de edición, umbrales, nodos ni
     actividad.
   - *(Opcional)* Ingresar con **`usuario@agropiura.com`** / **`AgroUser2026`** e intentar
     abrir la URL `/cultivos/{id}` del admin → pantalla **403** sin revelar si el ID existe.

---

## 4. Plan B ante contingencias

### Contingencia A · Sin conexión a internet en el aula

AgroPiura IoT fue diseñado para seguir operando localmente sin internet. Así degrada cada
dependencia externa y así debe conducirse la demo:

| Componente externo | Comportamiento real sin internet | Qué hacer y qué explicar al jurado |
|---|---|---|
| **OpenStreetMap / Leaflet** (`/mapa`) | El contenedor `#mapa` detecta que `L` no cargó y muestra *"No se pudo cargar el mapa. Revisa tu conexión..."*; **el panel lateral derecho con todos los cultivos, últimas lecturas, estados y enlaces sigue 100 % funcional**. | Mostrar el panel lateral del mapa y explicar la degradación controlada; pasar directo a `/dashboard` y `/cultivos/{id}`. |
| **Google Fonts** | El navegador usa la familia tipográfica de respaldo del sistema definida en `app.css`; el layout y contraste se mantienen intactos. | Continuar con normalidad sin mencionar incidentes. |
| **OpenWeatherMap** (RF-06) | `OpenWeatherCliente` captura el fallo de red y devuelve `Optional.empty()`. El panel de clima simplemente no se renderiza; **cero errores 500 ni excepciones en pantalla**. | Usar esto como evidencia positiva de resiliencia (patrón Puerto/Adaptador con `ClienteClima`). |
| **Chart.js** (`/historico`) | **No depende de internet:** se sirve localmente desde `static/js/chart.umd.min.js`. | Mostrar `/dashboard`, `/cultivos`, `/alertas`, `/historico` (gráficas completas), exportación Excel, `/perfil`, actividad y telemetría local con total normalidad. |

### Contingencia B · Sin ESP32 físico o sin Wi-Fi de red local

Si el ESP32 físico no logra conectarse al Wi-Fi de la universidad (portal cautivo, aislamiento
de clientes AP o falta de energía):

1. Ejecutar inmediatamente el cliente simulado en **localhost** contra la misma API real
   `POST /api/telemetria`:
   ```bash
   # Opción 1: Python (Windows / Linux / macOS, cero librerías externas)
   python iot/simulador_nodo.py --url http://localhost:8080/api/telemetria --token TU_TOKEN --intervalo 3 --ciclos 3 --anomalia

   # Opción 2: PowerShell nativo en Windows (sin instalar Python)
   .\iot\simulador-nodo.ps1 -Token "TU_TOKEN" -Intervalo 3 -Ciclos 3 -Anomalia
   ```
2. Mostrar también el código de `iot/esp32_agropiura/esp32_agropiura.ino` y la tabla de
   conexión de pines de `iot/README.md` (GPIO 34 suelo, GPIO 4 DHT22, GPIO 35 pH).
3. Aclarar al jurado que el endpoint HTTP, la autenticación Bearer con BCrypt, la validación
   física (`RangoFisico`), la deduplicación y el motor de episodios ejecutados son **100 %
   idénticos** a los que consume el ESP32 real.

### Contingencia C · Recuperación rápida con Docker Compose + datos demo

Si el PostgreSQL local falla, la BD quedó con datos sucios o la app no arranca:

```bash
# 1. Reinicio limpio completo (BD nueva con esquema.sql + app compilada)
docker compose down -v
docker compose up -d --build

# 2. Esperar ~15 segundos a que la app inicialice catálogos y cargar datos demo
docker compose exec -T db psql -U postgres -d agropiura < database/datos-demo.sql
```

*(Si el contenedor se llama distinto en `docker-compose.yml`, consultar el nombre del servicio
con `docker compose ps`.)*

En entorno local sin Docker (PostgreSQL instalado):

```bash
dropdb --if-exists -h localhost -U postgres agropiura
createdb -h localhost -U postgres agropiura
psql -h localhost -U postgres -d agropiura -f database/esquema.sql
psql -h localhost -U postgres -d agropiura -f database/datos-demo.sql
java -jar target/AgroPiuraIoT-1.0.0.jar
```

---

## 5. Preguntas frecuentes del jurado (con respuestas técnicas)

1. **¿Por qué eligieron una arquitectura monolítica MVC con Thymeleaf en lugar de microservicios o una SPA en React/Angular?**
   - Para el alcance de pequeños y medianos agricultores y un equipo de 5 personas, un
     monolito modular por capas reduce la superficie de fallos, evita duplicar validaciones y
     permite renderizar rápido incluso en conexiones móviles limitadas de zonas rurales,
     manteniendo además una API JSON stateless dedicada exclusivamente a los nodos IoT
     (`/api/telemetria`).

2. **¿Cómo evitan que un nodo ESP32 envíe datos falsos o se haga pasar por otro cultivo?**
   - Al registrar un nodo se genera un token aleatorio criptográfico (`SecureRandom`, 32 bytes
     en Base64 URL) que se muestra una sola vez y se almacena solo como hash **BCrypt** en
     `dispositivo_iot.token_hash`. `TokenNodoAuthenticationFilter` valida el `Authorization:
     Bearer <token>`, restringe el envío exclusivamente a los sensores de ese nodo (si envía un
     `idNodo` distinto responde `400`) y permite revocarlo regenerando el token o desactivando
     el nodo (`403`).

3. **¿Cómo convive la API sin sesión/CSRF para el ESP32 con la seguridad CSRF de la web?**
   - Mediante **dos `SecurityFilterChain`** ordenadas en `SecurityConfig`: la cadena `@Order(1)`
     aplica `securityMatcher("/api/**")` con política `STATELESS`, sin CSRF y respuestas JSON
     (`401`/`403`); la cadena `@Order(2)` cubre todas las rutas web con sesión HTTP, formulario
     de login y protección CSRF obligatoria en cada `POST`. Está verificado automáticamente en
     `TelemetriaControllerTest.apiSinCsrfNoRompeLoginNiCsrfEnRutasWeb`.

4. **¿Qué pasa si un sensor se daña o el ESP32 pierde señal y reenvía lecturas duplicadas?**
   - Dos capas de protección: primero, `RangoFisico` descarta lecturas imposibles (ej. `pH = 20`
     o `-50 °C`) antes de guardar o alertar, dejando un `WARN` en el log como falla de sensor;
     segundo, la combinación `(id_sensor, fecha_hora)` tiene un índice único en PostgreSQL
     (`uq_lecturas_sensor_fecha`) y validación en `TelemetriaService`, de modo que los reenvíos
     se ignoran sin duplicar datos ni alertas.

5. **¿Cómo resolvieron el problema de las alertas repetitivas durante una sequía o ola de calor?**
   - `AlertasService` modela **episodios** (`estado = abierta | cerrada`). Si ya existe un
     episodio abierto para el mismo cultivo, variable y dirección (`bajo`/`alto`), actualiza
     `valor_extremo`, `cantidad_lecturas` y recalcula la `severidad` (`leve`/`moderada`/`critica`)
     según porcentaje de desviación y duración, **sin volver a notificar**. Cuando la lectura
     regresa al umbral, el episodio se cierra automáticamente con `fecha_cierre`.

6. **¿Por qué usan `spring.jpa.hibernate.ddl-auto=validate` en vez de `update`?**
   - Porque en producción `update` puede alterar columnas o crear inconsistencias silenciosas.
     Con `validate`, `database/esquema.sql` y las migraciones SQL idempotentes son la fuente de
     verdad; si una entidad Java diverge de la base de datos, la aplicación falla rápido al
     arrancar en desarrollo o en CI.

7. **¿Cómo garantizan que un usuario no vea ni modifique cultivos de otro agricultor?**
   - Los permisos son **por cultivo** en la tabla `usuario_cultivo` (`administrador` /
     `colaborador`) y se verifican en el servidor mediante `@PreAuthorize("@permisos...")` en
     cada controlador, no ocultando botones únicamente en HTML. Además, tanto un cultivo ajeno
     como un ID inexistente responden **403** para evitar enumeración de recursos, y el sistema
     impide quitar o degradar al último administrador de un cultivo.

8. **¿Cómo manejan el rendimiento cuando un cultivo acumula meses de lecturas?**
   - Se combinan índices específicos en PostgreSQL (`database/indices.sql`), consulta `LIMIT 1`
     para la última lectura del dashboard, caché Guava de umbrales (5 min) y clima (30 min),
     paginación de tablas y agregación diaria en base de datos para rangos largos, manteniendo
     cargas de dashboard e histórico por debajo de 1 segundo con 30 días de datos.

9. **¿Qué respaldo agronómico tienen los umbrales y recomendaciones?**
   - Las plantillas por cultivo (mango, limón, banano, arroz y papa) citan fuentes oficiales de
     **MIDAGRI** (Fichas Técnicas) y **FAO Ecocrop**, documentadas en
     [13-reglas-agronomicas.md](13-reglas-agronomicas.md). La humedad de suelo se configura por
     parcela según textura, y las recomendaciones orientativas viven en catálogo externo y no
     cableadas en lógica Java.

10. **¿Qué tan fácil es desplegar el sistema en un servidor o en el equipo de otro evaluador?**
    - Hay dos rutas documentadas en [01-instalacion-y-ejecucion.md](01-instalacion-y-ejecucion.md):
      instalación manual (JDK 25 + PostgreSQL + `esquema.sql`) o despliegue en un solo comando
      con `docker compose up --build`. Además, cuenta con perfil `prod` que desactiva el
      administrador demo y exige credenciales vía variables de entorno, junto con integración
      continua en GitHub Actions y suite de pruebas automatizadas.
