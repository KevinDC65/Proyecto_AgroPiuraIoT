# 12 · API de lecturas (telemetría IoT)

Contrato entre un nodo ESP32 (o simulador de PC) y AgroPiura IoT para enviar lecturas de
sensores. Definido en **A1 · Base de la telemetría IoT** (#1) y habilitado con
autenticación HTTP Bearer y monitoreo de nodos en **A2 · API de lecturas y estado de nodos** (#6).

> **Estado (27/11/2026):** la ruta `POST /api/telemetria` está **habilitada** con
> autenticación `Authorization: Bearer <token>` en cadena `SecurityFilterChain` stateless
> exclusiva para `/api/**` (sin sesión web ni CSRF, sin afectar la seguridad del resto de
> la aplicación).

---

## 1. Ruta

```
POST /api/telemetria
Content-Type: application/json
Authorization: Bearer <token del nodo>
```

- Sin sesión web ni CSRF: el nodo se identifica únicamente con su token Bearer.
- Un nodo solo puede enviar lecturas de **sus** sensores. Si el JSON incluye `idNodo` /
  `idDispositivo`, debe coincidir con el nodo autenticado; si se omite, se infiere del token.

## 2. Cuerpo de la solicitud

Formato recomendado: un nodo, una lista de lecturas.

```json
{
  "idNodo": 3,
  "fechaHora": "2026-11-25T08:30:00",
  "lecturas": [
    { "tipoSensor": "humedad_suelo",        "valor": 41.5 },
    { "tipoSensor": "temperatura_ambiente", "valor": 29.8 },
    { "tipoSensor": "humedad_ambiente",     "valor": 68 },
    { "tipoSensor": "ph_suelo",             "valor": 6.4 }
  ]
}
```

| Campo | Obligatorio | Descripción |
|---|:---:|---|
| `idNodo` | no ¹ | ID del nodo (`dispositivo_iot.id_dispositivo`), el que muestra el detalle del cultivo. También se acepta `idDispositivo`. Si se omite en una petición autenticada, se infiere del token; si se envía, debe coincidir con el nodo del token. |
| `lecturas` | sí | Lista de lecturas. Debe tener al menos una. |
| `lecturas[].tipoSensor` | sí ² | `humedad_suelo`, `humedad_ambiente`, `temperatura_ambiente` o `ph_suelo` (sin distinguir mayúsculas). |
| `lecturas[].valor` | sí | Número decimal con punto (`6.4`), en la unidad de la sección 3. |
| `fechaHora` | no | Momento de la medición, hora local de Perú, formato ISO `AAAA-MM-DDTHH:MM:SS`. Si falta, se usa la hora de llegada al servidor. Puede ir en el lote o en cada lectura. |

¹ Obligatorio cuando se invoca el servicio directamente sin contexto HTTP autenticado.  
² En lugar de `tipoSensor` también se acepta `idSensor` o `idTipoSensor`.

**Formatos heredados** (siguen funcionando por compatibilidad, no usarlos en nodos
nuevos): una sola lectura con `tipoSensor` + `valor`, o los atajos `temperatura`,
`humedad` y `humedadSuelo` en la raíz del JSON.

## 3. Validación física

Antes de guardar, cada lectura se compara con lo que el sensor **puede** medir
(`model/RangoFisico.java`). Un valor fuera de este rango indica un sensor dañado o mal
conectado, no un problema del cultivo:

| Tipo de sensor | Unidad | Rango físico aceptado |
|---|---|:---:|
| `humedad_suelo` | % | 0 a 100 |
| `humedad_ambiente` | % | 0 a 100 |
| `ph_suelo` | — | 0 a 14 |
| `temperatura_ambiente` | °C | −10 a 60 |

Los límites son inclusivos (0 % y 100 % son válidos). Una lectura imposible:
- **no se guarda** ni se evalúa contra los umbrales, así que no genera alertas;
- queda en el log como `WARN ... posible falla de sensor` con el nodo, el sensor y el valor;
- se informa en la respuesta (`rechazos`), y el resto del lote se procesa igual.

No confundir con los **umbrales** del cultivo (reglas agronómicas de B1/B3): el umbral dice qué es bueno para la
planta; el rango físico dice qué es posible medir.

## 4. Respuestas

Todas las respuestas son JSON.

| Código | Cuándo | `status` |
|:---:|---|---|
| **200** | Todas las lecturas se guardaron | `ok` |
| **200** | Algunas se guardaron y otras se rechazaron por valor imposible | `parcial` |
| **200** | Todas se rechazaron por valor imposible | `rechazado` |
| **400** | JSON ilegible, sin lecturas, valor nulo, sin tipo de sensor o `idNodo` distinto al del token | `error` |
| **401** | Falta el token Bearer, no es válido o fue revocado | `error` |
| **403** | El token es válido pero el nodo fue desactivado por un administrador | `error` |
| **404** | El nodo no existe o no tiene un sensor de ese tipo | `error` |
| **409** | Dos envíos **simultáneos** de la misma lectura; el segundo choca con el índice único (A3). No reintentar | `error` |

Las lecturas **repetidas** (mismo sensor y misma `fechaHora`, por ejemplo un reenvío tras un
timeout) no son un error: se ignoran, se cuentan en `lecturasDuplicadas` y el `status` no
cambia. Ver la sección 7.

Las lecturas físicamente imposibles responden **200** a propósito: la solicitud era
correcta y reenviarla no cambiaría el resultado. El nodo no debe reintentar; el problema
está en el sensor.

**200 · todo guardado**
```json
{ "status": "ok", "lecturasProcesadas": 4, "alertasGeneradas": 1, "lecturasRechazadas": 0,
  "lecturasDuplicadas": 0, "mensaje": "Telemetría procesada exitosamente" }
```

**200 · lote parcial**
```json
{ "status": "parcial", "lecturasProcesadas": 3, "alertasGeneradas": 0, "lecturasRechazadas": 1,
  "mensaje": "1 lectura(s) rechazada(s) por valor físicamente imposible",
  "rechazos": ["ph_suelo = 20 fuera del rango físico (0 a 14): posible falla de sensor"] }
```

**400 / 401 / 403 / 404**
```json
{ "status": "error", "lecturasProcesadas": 0, "alertasGeneradas": 0, "lecturasRechazadas": 0,
  "mensaje": "No se encontró sensor de tipo 'radiacion_solar' para el dispositivo 3" }
```

Un error 400 o 404 rechaza **todo** el lote (no se guarda ninguna lectura).

## 5. Token del nodo

- Se genera al pulsar **Registrar nodo nuevo** (o **Regenerar token**) en el detalle del
  cultivo con formato estructurado `ap_<idNodo>_<secreto>` (C3): el prefijo identifica al nodo
  para validar el Bearer en **O(1)** por clave primaria (sin escaneo O(N) con BCrypt) y el
  secreto contiene 32 bytes aleatorios (`SecureRandom`) en Base64 URL sin relleno (43 caracteres;
  el token completo cabe en el límite de 72 bytes de BCrypt).
- Se muestra **una sola vez** en un aviso del detalle del cultivo (`tokenNodo`). Hay que
  copiarlo y grabarlo en el ESP32 o cliente simulado. No se puede volver a consultar.
- En la BD solo se guarda su hash BCrypt (`dispositivo_iot.token_hash`). Nunca aparece en
  los logs ni en la tabla `auditoria`.
- Si se pierde, el administrador del cultivo puede regenerarlo y el anterior queda
  invalidado de inmediato.
- Los nodos creados antes de A1/C3 sin prefijo `ap_<id>_` deben regenerar su token desde el
  detalle del cultivo antes de enviar lecturas a la API.

## 6. Última conexión y estado del nodo

Cada solicitud procesada actualiza `dispositivo_iot.ultima_conexion` de los nodos que
enviaron lecturas (y cierra episodios abiertos de `nodo_sin_conexion` en `alerta_nodo`),
**aunque alguna o todas las lecturas se hayan rechazado** por valor imposible (el nodo sí
se comunicó). Una solicitud que termina en 400, 401, 403 o 404 no la actualiza.

`NodoService` clasifica cada nodo como **En línea** (reportó en los últimos
`agro.iot.nodo.minutos-en-linea`, por defecto 30 min), **Sin conexión** o **Inactivo**.

## 7. Lecturas repetidas y atrasadas (A3)

### 7.1 Lecturas repetidas (deduplicación)

Un nodo con mala señal puede no recibir la respuesta y **reenviar el mismo lote**. Para que
eso no duplique datos ni alertas:

- Una lectura se identifica por **sensor + `fechaHora`**. Si ya existe, se ignora: no se
  guarda, no se evalúa contra los umbrales y se cuenta en `lecturasDuplicadas`.
- La BD lo garantiza con el índice único `uq_lecturas_sensor_fecha (id_sensor, fecha_hora)`
  (migración `2026-11-26_A3_lecturas_sin_duplicados.sql`). Si dos envíos iguales llegan a
  la vez, el segundo recibe **409 Conflict**.
- Por eso el nodo **debe enviar `fechaHora`** (la hora de la medición, no la del envío).
  Sin `fechaHora` la hora la pone el servidor y cada envío cuenta como una medición nueva.
- La misma fecha en **otro** sensor no es duplicado.
- Para demostrar la deduplicación en vivo desde PC, usa el simulador con `--con-fecha --repetir-ultimo`
  (`python3 iot/simulador_nodo.py --token ap_1_<secreto> --con-fecha --repetir-ultimo --ciclos 1`).

Respuesta a un reenvío:
```json
{ "status": "ok", "lecturasProcesadas": 0, "alertasGeneradas": 0, "lecturasRechazadas": 0,
  "lecturasDuplicadas": 4,
  "mensaje": "Telemetría procesada exitosamente; 4 lectura(s) ya registrada(s), ignorada(s)" }
```

### 7.2 Lecturas atrasadas (fuera de orden cronológico)

Cuando un nodo pierde conectividad temporalmente y almacena mediciones en memoria local para
enviarlas después, llegan **lecturas atrasadas** cuya `fechaHora` es anterior a otras lecturas
más recientes ya recibidas por ese sensor:

- **Persistencia histórica íntegra:** la lectura atrasada **sí se guarda** en la tabla `lecturas`
  con su `fechaHora` original, por lo que aparece en el orden cronológico correcto en el
  histórico, gráficos y reportes Excel.
- **Protección de episodios de alerta:** una lectura atrasada **no reabre episodios de alerta
  ya cerrados** ni altera, cierra o sobrescribe episodios posteriores ni la evaluación vigente
  del cultivo. El motor agronómico solo evalúa transiciones de episodio sobre el estado actual
  (lecturas cronológicamente vigentes), evitando falsas alertas o corrupción del historial de
  episodios ante reconexiones tardías.

## 8. Prueba de carga (A3)

Para validar la estabilidad y capacidad de ingestión del endpoint `POST /api/telemetria` bajo
tráfico concurrente, el repositorio incluye [`iot/prueba_carga_nodos.py`](../iot/prueba_carga_nodos.py)
(Python 3 puro, sin dependencias externas).

### Metodología y objetivos

| Parámetro | Escenario oficial A3 | Modo rápido (demo) |
|---|---|---|
| Nodos concurrentes | **10 nodos** (tokens `ap_<idNodo>_<secreto>`) | 2–10 nodos |
| Frecuencia por nodo | **1 envío cada 60 s** (`--intervalo 60`) | 1 envío cada 2 s (`--intervalo 2`) |
| Duración | **60 minutos** (`--duracion-min 60`) | 1 minuto (`--duracion-min 1`) |
| Volumen total | **600 solicitudes / 2 400 lecturas** (4 sensores por lote con `fechaHora`) | 30 ciclos × N nodos |
| Tasa de error objetivo | **0 %** (cero 4xx, 5xx o timeouts) | **0 %** |
| Latencia objetivo | **p95 < 200 ms** (habilitada por autenticación **O(1)** de C3) | **p95 < 200 ms** |

### Comandos de ejecución

```bash
# 1. Validación previa de configuración sin levantar servidor (--dry-run)
python3 iot/prueba_carga_nodos.py --dry-run --token ap_1_demo --token ap_2_demo --ciclos 2

# 2. Demostración rápida (2 s de intervalo durante 1 min)
python3 iot/prueba_carga_nodos.py \
  --url http://localhost:8080/api/telemetria \
  --token ap_1_<secreto_A> --token ap_2_<secreto_B> \
  --intervalo 2 --duracion-min 1 \
  --salida-reporte reporte_carga_demo.md

# 3. Escenario completo A3 (10 nodos × 1 min × 1 hora)
python3 iot/prueba_carga_nodos.py \
  --url http://localhost:8080/api/telemetria \
  --tokens-file tokens_carga.txt \
  --intervalo 60 --duracion-min 60 \
  --salida-reporte reporte_carga_a3.md
```

### Plantilla de registro de ejecución real

Completar con la salida generada por `--salida-reporte` tras ejecutar el escenario oficial en el entorno del equipo:

| Campo | Resultado registrado |
|---|---|
| Fecha y hora de ejecución | `_AAAA-MM-DD HH:MM – HH:MM_` |
| Entorno (CPU / RAM / OS / BD / perfil Spring) | `_Ej.: Docker Compose (prod), PostgreSQL 16, 4 vCPU, 8 GB RAM_` |
| Configuración | `10 nodos × 60 ciclos (intervalo 60 s, duración 60 min)` |
| Total de solicitudes / Éxitos HTTP 200 | `_600 / 600_` |
| Errores (4xx / 5xx / conexión) y tasa de error | `_0 / 0 / 0 (0.00 %)_` |
| Latencia mín / promedio / p50 (ms) | `_xx.xx / xx.xx / xx.xx_` |
| Latencia **p95** / p99 / máx (ms) | `_xx.xx / xx.xx / xx.xx_` (objetivo p95 < 200 ms) |
| Throughput (req/s) | `_x.xxx req/s_` |
| Veredicto A3 | `_APROBADO / CON OBSERVACIONES_` |
| Evidencia / archivo generado | `_reporte_carga_a3.md_` |

## 9. Diagrama de conexión ESP32

El cableado de referencia para el sketch [`iot/esp32_agropiura/esp32_agropiura.ino`](../iot/esp32_agropiura/esp32_agropiura.ino) utiliza:

- **Alimentación:** `3V3` y tierra común `GND`.
- **`GPIO 4`** + resistencia **pull-up de `10 kΩ`** a `3V3`: sensor digital **DHT22** (`temperatura_ambiente`, `humedad_ambiente`).
- **`GPIO 34` (ADC1_CH6):** sensor capacitivo de humedad de suelo (`humedad_suelo`).
- **`GPIO 35` (ADC1_CH7):** módulo analógico de pH (`ph_suelo`, salida limitada a `≤ 3.3 V`).

> **Nota crítica de hardware:** los sensores analógicos deben conectarse siempre a pines de **ADC1** (`GPIO 32–39`) y nunca a ADC2, porque el driver Wi-Fi del ESP32 bloquea ADC2 mientras la radio está activa.

Consulta el diagrama ASCII completo de conexiones y los pasos de carga en Arduino IDE en [`iot/README.md`](../iot/README.md#4-diagrama-de-conexión-de-sensores-al-esp32).

## 10. Ejemplo con curl y clientes de prueba

```bash
curl -X POST http://localhost:8080/api/telemetria \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer ap_3_<secreto_43_chars>" \
  -d '{"idNodo":3,"fechaHora":"2026-12-01T08:30:00","lecturas":[{"tipoSensor":"humedad_suelo","valor":41.5}]}'
```

Ver también los clientes y utilidades listos para probar en [`iot/README.md`](../iot/README.md)
(`esp32_agropiura.ino`, `simulador_nodo.py`, `simulador-nodo.ps1` y `prueba_carga_nodos.py`).

## 11. Archivos

| Archivo | Rol |
|---|---|
| `controller/TelemetriaController.java` | Ruta `POST /api/telemetria` y códigos de error |
| `security/TokenNodoAuthenticationFilter.java`, `security/TokenNodoService.java` | Autenticación Bearer stateless O(1) para `/api/**` |
| `service/TelemetriaService.java` | Valida, guarda, deduplica, protege lecturas atrasadas, evalúa alertas y registra la conexión |
| `service/NodoTokenService.java` | Genera (`ap_<idNodo>_<secreto>`), guarda (hash BCrypt) y verifica el token |
| `service/NodoService.java` | Estado En línea / Sin conexión / Inactivo, auditoría y `alerta_nodo` |
| `model/RangoFisico.java` | Rangos físicos por tipo de sensor (usado en A1, A2 y B1) |
| `model/dto/TelemetriaRequest.java`, `LecturaItemRequest.java`, `TelemetriaResponse.java` | Formato JSON |
| `database/migraciones/2026-11-25_A1_token_y_conexion_nodo.sql` | Columnas `token_hash` y `ultima_conexion` |
| `database/migraciones/2026-11-26_A3_lecturas_sin_duplicados.sql` | Índice único `uq_lecturas_sensor_fecha` |
| `database/migraciones/2026-11-24_A2_api_telemetria_y_nodos.sql` | Tabla `alerta_nodo` e índices |
| `iot/esp32_agropiura/esp32_agropiura.ino` | Firmware de referencia ESP32 (timeout 8 s, ADC1, log seguro sin token) |
| `iot/simulador_nodo.py`, `iot/simulador-nodo.ps1` | Simuladores de nodo con soporte de anomalías, `--con-fecha` y `--repetir-ultimo` |
| `iot/prueba_carga_nodos.py` | Script de prueba de carga concurrente A3 (10 nodos × 1 h, `--dry-run`, reporte MD/JSON) |
| `iot/README.md` | Guía de configuración, diagrama de conexión ESP32 y ejecución de simuladores y carga |
