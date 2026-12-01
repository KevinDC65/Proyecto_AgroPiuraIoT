# 08 · Registro de cambios

Historial de lo que se ha construido, ordenado del más reciente al más antiguo. Cada
entrada explica **qué** cambió y **por qué**, para que cualquier integrante pueda entender
el estado actual sin leer todo el código.

---

## 01/12/2026 · Cierre total de los 15 issues (v1.0.0): B2, D1, A3 y B3 completados

Se completaron e integraron los 4 issues que restaban parcialmente abiertos, alcanzando el **100 % (15/15)** del plan de sprints:

- **B2 · Plantillas de umbrales, recomendaciones y atención con responsable:** tabla `plantilla_umbral` y columnas `id_usuario_atencion`, `fecha_atencion` y `comentario` en `alertas` (`database/migraciones/2026-12-01_B2_plantillas_y_atencion_alertas.sql`, `esquema.sql` con 16 tablas, `indices.sql`); siembra idempotente desde `plantillas-umbral.csv` (15 rangos MIDAGRI/FAO para mango, limón, banano, arroz y papa); checkbox opcional al crear cultivo; catálogo externo `recomendaciones.properties` + aviso de lluvia vía `OpenWeatherCliente` (`/forecast` con timeouts HTTP); atención de alertas con responsable/fecha/comentario auditada en `AuditoriaService` e integrada en el cálculo de tiempo medio de `DashboardService`.
- **D1 · Histórico escalable, paginación y validación Piura:** paginación de 50 filas en histórico (`/cultivos/{id}/historico`) y alertas (`/alertas`) conservando filtros; agregación diaria nativa en PostgreSQL (`date_trunc('day', fecha_hora)`) cuando el rango supera 14 días configurables; `ValidadorCoordenadasPiura` conectado en `CultivoService` y `CultivoController` (límites `agro.cultivo.piura.*`).
- **A3 · Robustez y documentación IoT:** protección contra lecturas atrasadas en `AlertasService` (no reabren episodios cerrados ni alteran episodios posteriores) + soporte N:M para nodos compartidos; script de carga multi-hilo `iot/prueba_carga_nodos.py` (10 nodos × 1 hora con métricas p50/p95/p99 y reporte); mejoras en `esp32_agropiura.ino` (`http.setTimeout(8000)` y formato `ap_<idNodo>_<secreto>`), simuladores con `--con-fecha` / `--repetir-ultimo`, diagrama ASCII de pines ESP32 en `iot/README.md` y documentación final en `docs/12-api-de-lecturas.md`.
- **B3 · Validación agronómica:** guardia defensiva `RangoFisico` en `AlertasService`, activación de las 5 pruebas que estaban `@Disabled` en `ValidacionAgronomicaTest` (**9/9 activas, 0 `@Disabled` en todo el repositorio**) y actualización final de `docs/13-reglas-agronomicas.md`.
- **Pruebas:** suite total ampliada a **30 clases / 230 pruebas activas (0 `@Disabled`)**; las **71 pruebas unitarias sin BD** pasan en verde (`BUILD SUCCESS`).

## 01/12/2026 · Integración de cierre v1.0.0: E1, E2, C2, C3, D2, D3 y E3

Se completaron e integraron en `main` los 7 issues pendientes de los frentes C, D y E:

- **E1 · CI, producción y datos demo:** flujo `.github/workflows/ci.yml` (JDK 25 + PostgreSQL 17 + `esquema.sql` + `mvnw test` + validación idempotente de `datos-demo.sql`), perfil de producción `src/main/resources/application-prod.properties.example` y script idempotente `database/datos-demo.sql` con 4 cultivos de Piura y 30 días de lecturas.
- **E2 · Docker y despliegue:** `Dockerfile` multi-stage (JDK 25 → JRE 25, usuario no-root), `docker-compose.yml` (app + PostgreSQL 17), `.dockerignore` y guía ampliada en `docs/01-instalacion-y-ejecucion.md`.
- **C2 · Perfil, auditoría en uso y CSP:** rutas `/perfil` (editar nombre, cambiar contraseña con validación actual y política C1, desactivación bloqueada si es único administrador de algún cultivo), auditoría extendida en `AccesoService`, `UmbralService`, `CultivoService` y exportaciones, vista `/cultivos/{id}/actividad` solo para administradores y cabecera `Content-Security-Policy` + `Referrer-Policy` + `X-Frame-Options` en `SecurityConfig`.
- **C3 · Cierre de seguridad:** corrección de vulnerabilidad IDOR/BOLA en `CultivoService.asignarDispositivo` (impide vincular nodos ajenos), validación O(1) de tokens Bearer con formato estructurado `ap_<idNodo>_<secreto>` en `NodoTokenService`/`TokenNodoService` y actualización de `docs/05-seguridad-y-permisos.md` y `docs/12-api-de-lecturas.md`.
- **D2 y D3 · Indicadores, reportes y rendimiento:** KPIs en `DashboardService`/`dashboard.html` (% de lecturas en rango 7d, tiempo medio de cierre de alertas, disponibilidad de nodos), tendencia semanal en `HistoricoService`/`historico/lista.html`, reporte integral Excel de 3 hojas (`ReporteController` en `/cultivos/{id}/reporte.xlsx` + `ReporteCultivoExcelExporter`), retiro de "Pagos / Plan Productor" sin lógica en `layout.html`, eliminación de N+1 en dashboard y doble consulta en histórico, y tabla de rutas actualizada en `docs/03-funcionalidades-y-rutas.md`.
- **E3 · Entrega v1.0.0:** `pom.xml` actualizado a versión `1.0.0` con metadatos completos, plan formal de pruebas de aceptación (`CA-01` a `CA-19`) en `docs/07-pruebas-y-verificacion.md`, nuevo `docs/14-guion-presentacion.md` (con Plan B sin red/sin ESP32) e índice actualizado en `docs/README.md`.
- **Pruebas:** suite total ampliada a **28 clases / 209 pruebas** (**204 activas**, **5 `@Disabled`** en `ValidacionAgronomicaTest`); las 37 pruebas unitarias sin BD pasan en verde (`BUILD SUCCESS`).

---

## 25/11/2026 · B3 · Validación agronómica (#12)

Primera parte del issue B3, adelantada mientras B1 (#2), B2 (#7) y A2 (#6) se integran.

- **`ValidacionAgronomicaTest`**: los 5 escenarios del issue (sequía, exceso de riego, ola
  de calor, sensor dañado y nodo caído) con datos fijos sobre un cultivo de mango con los
  umbrales de la plantilla de B2. 4 pruebas activas validan el motor actual; 5 están
  desactivadas con el comportamiento esperado de B1, B2 y A2 (episodios, severidad,
  recomendaciones, sensor dañado y nodo caído).
- **`docs/13-reglas-agronomicas.md`**: umbrales por cultivo con fuentes, rango físico de
  los sensores, propuesta de severidad (10 % / 30 % del ancho del rango), reglas de
  episodio, catálogo de recomendaciones y resultado de cada escenario. Enlazado desde
  `docs/README.md`.
- **Hallazgo:** un valor imposible (pH 20) genera hoy una alerta agronómica normal. Debe
  resolverse en B1 con los rangos físicos de A1.

**Pendiente para cerrar B3:** activar las pruebas desactivadas al integrarse B1, B2 y A2,
ajustar la severidad con los resultados y verificar las fuentes contra los PDF originales.
## 26/11/2026 · A3 · Lecturas sin duplicados (#11, primera parte)

Primera parte de A3, sobre A1. Si un nodo reenvía el mismo lote (por ejemplo tras un
timeout), las lecturas no se duplican ni vuelven a generar alertas.

- **BD:** índice único `uq_lecturas_sensor_fecha (id_sensor, fecha_hora)`, que reemplaza a
  `idx_lecturas_sensor_fecha`. Migración `database/migraciones/2026-11-26_A3_lecturas_sin_duplicados.sql`
  (avisa si ya hay lecturas repetidas en vez de borrarlas). **Una BD existente debe ejecutarla.**
- **Servicio:** `TelemetriaService` ignora la lectura si ya existe una del mismo sensor y
  `fechaHora`, la cuenta en `lecturasDuplicadas` y no evalúa alertas. Sin `fechaHora` la
  hora la pone el servidor y nunca es duplicada.
- **API:** nuevo campo `lecturasDuplicadas` en la respuesta y código **409** para dos envíos
  simultáneos de la misma lectura. Contrato actualizado en `docs/12-api-de-lecturas.md` (sección 7).
- **Pruebas:** `LecturasDuplicadasTest` (5). Total: 143 (131 activas).

**Pendiente para cerrar A3:** prueba de carga (10 nodos, 1 hora) y documentación final con
diagrama del ESP32, cuando A2 abra la API; lectura atrasada que no reabra episodios, cuando
B1 los implemente.

---
## 27/11/2026 · Integración de A1 con A2, B1 y C1

- **Unificación con A1 (#1):** `RangoFisico` (enum), `NodoTokenService` (tokens Base64 URL de 43 caracteres en BCrypt), `CultivoService.registrarNodo`, aviso flash `tokenNodo` y contrato `TelemetriaResponse` (`ok` / `parcial` / `rechazado`, `rechazos`) integrados con la autenticación HTTP Bearer de A2 (`TokenNodoService` + `TokenNodoAuthenticationFilter`), la gestión/monitoreo de nodos (`NodoService`) y las validaciones de B1 (`UmbralService`, `SimuladorService`).

## 25/11/2026 · A1 · Base de la telemetría IoT (#1)

Prepara todo lo necesario para que un nodo ESP32 real envíe lecturas de forma segura y con
datos válidos.

- **Contrato de la API** en `docs/12-api-de-lecturas.md`: JSON con `idNodo` y lista de
  `{tipoSensor, valor}`, `fechaHora` opcional, respuestas `ok` / `parcial` / `rechazado`
  y códigos 200, 400, 401 y 404. `idNodo` se acepta como alias de `idDispositivo`.
- **Token por nodo:** al registrar un nodo se genera un token aleatorio (`SecureRandom`,
  256 bits), se guarda solo su hash BCrypt y se muestra **una vez** en el detalle del
  cultivo. `NodoTokenService.verificar(idNodo, token)` y `asignarToken(nodo)` proveen el
  núcleo de autenticación sin escribir nunca el token en logs.
- **Validación física** (`model/RangoFisico`): humedad 0–100 %, pH 0–14, temperatura −10 a
  60 °C. Una lectura imposible no se guarda ni genera alertas, queda en el log como posible
  falla de sensor y se informa en la respuesta. Disponible para B1.
- **Última conexión:** `dispositivo_iot.ultima_conexion` se actualiza cada vez que el nodo
  envía lecturas.
- **BD:** migración `database/migraciones/2026-11-25_A1_token_y_conexion_nodo.sql`
  (columnas `token_hash` y `ultima_conexion`), aplicada también en `esquema.sql` y en
  `DispositivoIoT`. **Una BD existente debe ejecutar la migración** o la app no arranca.
- **Pruebas:** `NodoTokenServiceTest`, `TelemetriaServiceTest` y `RangoFisicoTest` (18 nuevas);
  `CultivoControllerTest` comprueba que el token llega en el aviso.

## 24/11/2026 · API de lecturas, estado de nodos y cliente IoT (A2)

- **API autenticada (`POST /api/telemetria`):** cadena `SecurityFilterChain` separada (`@Order(1)`) exclusiva para `/api/**` (stateless, sin CSRF ni redirección al login, respuestas JSON `401`/`403`) con autenticación por `Authorization: Bearer <token>` (`TokenNodoService` + `TokenNodoAuthenticationFilter`), sin afectar sesión ni CSRF del resto de rutas web.
- **Alertas de desconexión y última conexión:** migración `database/migraciones/2026-11-24_A2_api_telemetria_y_nodos.sql` (tabla `alerta_nodo` e índices). Al recibir lecturas, `TelemetriaService` actualiza `ultima_conexion` y cierra alertas abiertas de `nodo_sin_conexion`.
- **Estado de nodos:** `NodoService` clasifica nodos en **En línea** (últimos 30 min configurables), **Sin conexión** o **Inactivo**, mostrados con forma + texto en `cultivos/detalle.html` y `dashboard.html`, y abre alertas `nodo_sin_conexion` tras superar las horas configuradas.
- **Gestión administrativa auditada:** activar/desactivar nodo y regenerar token solo para administradores del cultivo (`@PreAuthorize`), con registro en `AuditoriaService` (`NODO_REGISTRADO`, `NODO_ACTIVADO`, `NODO_DESACTIVADO`, `NODO_TOKEN_REGENERADO`).
- **Cliente IoT y pruebas:** carpeta `iot/` (`esp32_agropiura.ino`, `simulador_nodo.py`, `simulador-nodo.ps1`, `iot/README.md`). Reactivado `TelemetriaControllerTest` y añadida `NodoServiceTest`.

## 24/11/2026 · Reglas de cuenta, auditoría (C1) y alertas por episodio y severidad (B1)

### C1 · Reglas de cuenta y auditoría
- **Estado y bloqueo temporal:** `AppUserDetailsService` valida `estado = 'activo'` y `bloqueado_hasta`. Nuevo `EventosAutenticacionListener` (y bean `AuthenticationEventPublisher` en `SecurityConfig`) que cuenta intentos fallidos, bloquea 15 minutos tras 5 fallos (configurables en `agro.seguridad.*`) y reinicia el contador al entrar con éxito o vencer el bloqueo.
- **No enumeración de cuentas:** mensaje genérico único en `login.html` para cualquier fallo de autenticación.
- **Política de contraseñas:** mínimo 8 caracteres con letras y números validados en `RegistroRequest` y `UsuarioService.validarPoliticaContrasena`.
- **Auditoría:** nueva tabla `auditoria`, entidad `Auditoria`, repositorio y servicio `AuditoriaService` documentado en `docs/02-arquitectura.md` para A2, B2, C2 y D2. Registra `LOGIN_EXITOSO`, `LOGIN_FALLIDO` y `CUENTA_BLOQUEADA`.
- **Migración:** `database/migraciones/2026-11-24_C1_reglas_cuenta_auditoria.sql` y actualización de `database/esquema.sql`.

### B1 · Alertas por episodio y severidad
- **Episodios:** nuevas columnas `estado` (`abierta`/`cerrada`), `severidad` (`leve`/`moderada`/`critica`), `direccion` (`bajo`/`alto`), `valor_extremo`, `cantidad_lecturas` y `fecha_cierre` en `alertas`. `AlertasService.evaluar(...)` agrupa lecturas consecutivas fuera de rango sin duplicar alertas ni notificaciones, cierra el episodio al volver al rango y abre uno nuevo en la siguiente salida.
- **Severidad:** cálculo por desviación respecto al ancho del rango y escalamiento por duración configurable vía `agro.alertas.severidad.*`.
- **Rangos físicos compartidos con A1:** `model/RangoFisico` usado en `UmbralService.guardar` (rechaza umbrales fuera de rango físico, como pH 20 o humedad 150) y en `SimuladorService`.
- **Contador del menú e interfaz:** `NotificacionesAdvice` y `DashboardService` cuentan episodios abiertos; `alertas/lista.html` y `app.css` muestran severidad con forma geométrica y texto (sin depender solo del color) junto con el estado del episodio.
- **Migración:** `database/migraciones/2026-11-24_B1_alertas_episodios_severidad.sql` y actualización de `database/esquema.sql`.

---

## 17/11/2026 · Integración de los cambios del 12/11/2026

Se integraron los commits `71e0ef2` (ajustes de interfaz) y `e555019` (API de telemetría y
pruebas) sobre la revisión integral descrita más abajo. Donde ambos cambiaban lo mismo se
conservó la versión revisada; lo compatible se incorporó.

**Incorporado:**
- API de telemetría: `TelemetriaController` (`/api/telemetria`), `TelemetriaService`, DTOs
  `TelemetriaRequest`, `LecturaItemRequest`, `TelemetriaResponse` y consultas nuevas en
  `SensorRepository`. Queda **cerrada** (`denyAll` en `SecurityConfig`) hasta autenticar cada
  nodo con su token: abierta, cualquiera podía escribir lecturas en cultivos ajenos. Es el
  punto de partida de los issues A1 y A2.
- Usuarios demo `colaborador@agropiura.com` y `usuario@agropiura.com`, creados solo en modo
  demo (ver [10-usuarios-de-prueba.md](10-usuarios-de-prueba.md)).
- Validaciones de entrada en `UsuarioService` y `AppUserDetailsService`; `Rol.esColaborador`.
- Pruebas nuevas: `ViewControllerTest`, `CultivoControllerTest`, `SecurityControllerTest`,
  `UmbralControllerTest`, `AppUserDetailsServiceTest`, `TelemetriaControllerTest` y casos
  nuevos en `UsuarioServiceTest` y `DataSeederTest`. Se adaptaron al modelo de permisos por
  cultivo (los cultivos de prueba se crean con administrador). Total: 120 pruebas, 108
  activas y 12 de telemetría desactivadas hasta el issue A2.
- Mensaje "Cultivo registrado" al crear un cultivo (las demás acciones ya lo tenían).

**No incorporado (se mantuvo la versión revisada):**
- `ddl-auto=update`: el esquema lo sigue gobernando `database/esquema.sql` (`validate`).
- Pruebas sobre H2 en memoria: siguen contra PostgreSQL con el esquema real, porque los
  borrados en cascada y las restricciones viven en la BD.
- CSRF desactivado en `/api/**` y rutas `/api/**` públicas.
- Borrado manual de datos hijos al eliminar un cultivo (lo hace la BD con `ON DELETE CASCADE`).
- Validaciones de cultivo con `IllegalArgumentException` en el servicio (terminaban en error
  500; las cubre la validación del formulario).
- "Desasignar nodo" y el contador de nodos activos del dashboard: dependían de partes de su
  versión no integradas. Pueden retomarse dentro del issue A2.
- Ajustes de estilos sobre el diseño anterior: los reemplaza el rediseño.

## 17/11/2026 · Revisión integral, seguridad, rediseño de interfaz y documentación

### Seguridad y permisos (backend)

**Problema:** bastaba con registrarse para ver, editar o borrar cualquier cultivo, cambiar
umbrales, atender alertas y exportar los datos de todos.

**Cambios:**
- Nuevo `security/PermisosCultivo` (bean `@permisos`) con `puedeVer`, `puedeAdministrar` y
  `puedeVerAlerta`, aplicado con `@PreAuthorize` en todos los controladores.
- El rol pasa a depender de cada cultivo (`usuario_cultivo`): el colaborador consulta,
  simula y atiende alertas; solo el administrador del cultivo edita, borra, gestiona nodos,
  umbrales y accesos.
- Quien crea un cultivo queda como su administrador (antes quedaba sin dueño).
- Las listas (cultivos, dashboard, mapa, alertas, exportaciones) muestran solo los
  cultivos del usuario.
- Un cultivo ajeno o inexistente responde 403 sin revelar si existe.
- No se puede quitar ni degradar al último administrador de un cultivo.
- La clave del administrador demo se puede cambiar con `ADMIN_DEMO_CLAVE` o desactivar con
  `agro.demo.admin.habilitado=false`; el arranque advierte si se usa la clave pública.
- Las vistas ocultan los botones que el usuario no puede usar.

### Manejo de errores (backend)

**Problema:** un id inexistente, un umbral con mínimo mayor que máximo o un nodo inválido
terminaban en error 500.

**Cambios:**
- Excepciones de dominio `RecursoNoEncontradoException` (404) y `ReglaNegocioException`
  (400). Los formularios muestran el mensaje en lugar de fallar.
- Páginas `error/403.html`, `error/4xx.html` y `error/5xx.html`; nunca se muestran trazas.

### Funcionalidad corregida (backend)

- **Simular lectura** no generaba nada en cultivos creados desde la web porque los nodos
  nacían sin sensores. Ahora cada nodo nuevo tiene un sensor por cada tipo del catálogo; el
  simulador usa rangos plausibles cuando no hay umbral y avisa si no hay nodos.
- **Histórico:** se ignoraba el filtro si solo se indicaba "desde" o solo "hasta", y la
  exportación a Excel perdía el filtro. Corregido; un rango invertido muestra un mensaje.
- **Caché del motor de alertas:** ahora se invalida al asignar un nodo o eliminar un
  cultivo; antes podía usar umbrales desactualizados hasta 5 minutos.
- **Eliminar un cultivo dejaba nodos huérfanos** con sus sensores y lecturas. Ahora se
  eliminan los nodos que solo pertenecían a ese cultivo (consulta nativa
  `DispositivoIoTRepository.eliminarExclusivosDeCultivo`) y se conservan los compartidos
  con otros cultivos. Prueba: `eliminarBorraLosNodosQueQuedanSinCultivoYConservaLosCompartidos`.

### Rendimiento (backend y base de datos)

- El dashboard cargaba todas las lecturas de cada sensor tres veces por cultivo; ahora
  pide solo la última lectura de cada sensor (`LIMIT 1`).
- El histórico ya no hace una consulta extra por cada sensor.
- `database/indices.sql`: 17 índices y restricciones de unicidad; ninguna clave foránea
  tenía índice.

### Base de datos

- Nuevo `database/esquema.sql`: esquema completo para crear la BD desde cero. Antes el
  repositorio remitía a un `query.sql` del informe que no estaba versionado, así que no se
  podía instalar el proyecto solo con el repositorio. Verificado creando una BD vacía,
  arrancando la app sobre ella y comparando tablas e índices con la BD de desarrollo.
- **Datos anteriores a los permisos por cultivo:** los cultivos creados antes no tenían
  administrador en `usuario_cultivo`, así que con los permisos nuevos nadie los veía (por
  ejemplo, `k@gmail.com` entraba y no veía nada). Además, sus nodos no tenían sensores.
  Nuevo `database/migracion-datos-anteriores.sql`: asigna esos cultivos como administrador
  al correo indicado y crea los sensores que faltan; es idempotente y no aplica nada si el
  correo no existe. Aplicado en la BD de desarrollo con `k@gmail.com` (Mango - Parcela A y
  Papa).
- La app avisa en el log al arrancar si hay cultivos sin administrador
  (`CultivoRepository.findSinAdministrador`).
- Nuevo [10-usuarios-de-prueba.md](10-usuarios-de-prueba.md) con las cuentas de prueba
  y sus contraseñas.

### Interfaz (frontend)

Rediseño completo con un sistema visual propio ("Chulucanas", ver
[06-diseno-de-interfaz.md](06-diseno-de-interfaz.md)):

- **General:** menú lateral con iconos SVG (en lugar de emojis), contador de alertas sin
  leer, usuario y botón de salir; en celular, barra superior con menú desplegable. Migas de
  pan y enlace "Saltar al contenido".
- **Dashboard:** indicadores en una franja (la de alertas se pone roja si hay pendientes),
  lista de cultivos con su banda de humedad, panel de clima.
- **Cultivos, formulario y detalle:** tablas que pasan a tarjetas en celular, errores bajo
  cada campo, confirmación antes de eliminar, enlace al histórico desde el detalle.
- **Umbrales, alertas, accesos e histórico:** nombres de variable legibles ("Humedad
  suelo" en lugar de `humedad_suelo`), números con formato, estados vacíos que explican qué
  hacer.
- **Histórico:** la gráfica iba de la lectura más reciente a la más antigua; ahora va en
  orden cronológico. Encabezados de variable corregidos para no saltar niveles.
- **Mapa:** marcadores y leyenda con los colores de estado; aviso si Leaflet no carga.
- **Portada, login, registro y 404:** portada con vista de ejemplo de la app; login y
  registro a dos columnas en escritorio; `autocomplete` en los campos; aviso al cerrar sesión.
- **Celular:** campos a 16px para evitar el zoom automático, sin destello al tocar, hover
  solo con mouse.
- **Accesibilidad:** jerarquía tipográfica reforzada (título de página 36px, título de
  panel 21px), contraste AA en los textos de ejemplo de los campos, estados con forma y
  texto además de color.
- Nuevos recursos: `static/js/app.js`, `static/img/favicon.svg`,
  `templates/components/icons.html`.

### Pruebas

- De 34 a **56 pruebas**. Nueva `AutorizacionWebTest` (13 pruebas con las plantillas
  reales) y casos nuevos en servicios.
- Dependencia de pruebas `spring-boot-starter-security-test`.

### Limpieza

- Eliminados 6 métodos de repositorio sin uso: `AlertaRepository.findAllByOrderByFechaAlertaDesc`,
  `AlertaRepository.countByAtendidaFalse`, `CultivoRepository.findByNombreContainingIgnoreCase`,
  `DispositivoIoTRepository.findByEstadoIgnoreCase`,
  `LecturaRepository.findBySensorIdSensorOrderByFechaHoraDesc`,
  `NotificacionUsuarioRepository.findByUsuarioIdUsuarioAndLeidoFalse`.
- Eliminados archivos locales sobrantes (`HELP.md` de la plantilla de Spring Initializr y
  carpetas temporales de herramientas de prueba). `.gitignore` excluye ahora las carpetas
  de configuración local de editores y herramientas.
- Documentación reorganizada en `docs/` (antes había un único README en la raíz).

### Entorno

- El proyecto requiere **JDK 25** (`JAVA_HOME`); ver
  [01-instalacion-y-ejecucion.md](01-instalacion-y-ejecucion.md).

---

## 27/10/2026 · Mapa, simulador y resumen histórico

- Mapa de cultivos con Leaflet y OpenStreetMap (latitud y longitud en el cultivo).
- Simulador de lecturas para demostración.
- Alertas marcables como atendidas.
- Resumen por variable en el histórico (mínimo, máximo, promedio).

## 25/10/2026 · Requerimientos RF-03 a RF-08

- **RF-03:** umbrales por cultivo y variable, sin duplicar (TDD).
- **RF-05:** motor de alertas con notificaciones a los usuarios del cultivo y vista de
  alertas con "marcar como leída".
- **RF-08:** histórico por cultivo y rango de fechas, gráfica temporal y exportación a Excel.
- **RF-06:** clima de OpenWeatherMap con caché Guava; si falla o no hay clave, el panel se
  oculta sin errores. Clave por variable de entorno `OPENWEATHER_API_KEY`.
- **RF-07:** accesos por cultivo con roles administrador y colaborador.
- Librerías Guava (caché de umbrales), Commons Lang3 y configuración de Logback.
- Administrador y cultivo de demostración sembrados al arrancar.
- Correcciones: fragmentos de layout mal referenciados, enlace de exportación del
  histórico, carga de Chart.js local, ruta `/weather` del cliente de clima.

## 22/10/2026 · Organización y configuración segura

- Layout aislado en `templates/components/`.
- `application.properties.example` para no subir configuraciones; datos sensibles
  retirados del repositorio.
- Página 404 personalizada.

## 13–15/10/2026 · Base del proyecto

- Proyecto Spring Boot creado desde Initializr; conexión a PostgreSQL con `ddl-auto=validate`.
- Entidades JPA de todas las tablas del modelo.
- Registro e inicio de sesión (RF-01), CRUD de cultivos con exportación a Excel (RF-02),
  dashboard con el resumen del día (RF-04).
- Primer diseño basado en los mockups del equipo.
