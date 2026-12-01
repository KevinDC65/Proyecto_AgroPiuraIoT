# Cliente IoT · AgroPiura IoT

Esta carpeta contiene los clientes y utilidades compatibles con el endpoint autenticado `POST /api/telemetria` (ver contrato completo en [`docs/12-api-de-lecturas.md`](../docs/12-api-de-lecturas.md)):

1. **`esp32_agropiura/esp32_agropiura.ino`**: sketch de Arduino para microcontrolador ESP32 real (timeout HTTP de 8 s y log serie seguro sin exponer credenciales).
2. **`simulador_nodo.py`**: simulador en Python (compatible con Python 3 y 2.7, sin dependencias externas) para probar uno o varios nodos desde PC, anomalías y deduplicación A3.
3. **`simulador-nodo.ps1`**: simulador nativo en PowerShell para Windows (sin requerir Python).
4. **`prueba_carga_nodos.py`**: generador de carga concurrente en Python 3 (sin dependencias externas) para la prueba de carga A3 (10 nodos × 1 hora o modo rápido de demostración).

---

## 1. Obtener el token del nodo en la aplicación web

1. Inicia sesión como **administrador del cultivo** (por ejemplo `admin@agropiura.com`).
2. Abre el detalle del cultivo (`/cultivos/{id}`).
3. Haz clic en **Registrar nodo nuevo** (o en **Regenerar token** sobre un nodo existente).
4. Copia el token mostrado en pantalla con formato estructurado **`ap_<idNodo>_<secreto>`**:
   - Prefijo `ap_<idNodo>_`: permite autenticación **O(1)** en el servidor buscando el nodo por clave primaria antes de verificar BCrypt (C3).
   - `<secreto>`: 32 bytes aleatorios en Base64 URL sin relleno (**43 caracteres**; el token completo cabe en el límite de 72 bytes de BCrypt).
   - **Por seguridad solo se muestra una vez**; en la base de datos se guarda únicamente su hash BCrypt y nunca se registra en logs ni en `auditoria`.

---

## 2. Probar desde PC con el simulador (PowerShell o Python)

### En Windows con PowerShell (sin instalar nada)
```powershell
.\iot\simulador-nodo.ps1 -Token "ap_1_<secreto_43_chars>" -Intervalo 5 -Ciclos 3
.\iot\simulador-nodo.ps1 -Token "ap_1_<secreto_43_chars>" -Intervalo 5 -Ciclos 3 -Anomalia
.\iot\simulador-nodo.ps1 -Token "ap_1_<secreto_43_chars>" -Ciclos 1 -ConFecha -RepetirUltimo
```

### Con Python (compatible con Python 3 y 2.7)

#### Envío continuo de lecturas normales (cada 10 segundos)
```bash
python3 iot/simulador_nodo.py --url http://localhost:8080/api/telemetria --token ap_1_<secreto_43_chars> --intervalo 10
```

#### Envío acotado de 3 rondas con valores anómalos (para disparar episodios de alerta)
```bash
python3 iot/simulador_nodo.py --url http://localhost:8080/api/telemetria --token ap_1_<secreto_43_chars> --intervalo 5 --ciclos 3 --anomalia
```

#### Demostración en vivo de deduplicación A3 (`--con-fecha` y `--repetir-ultimo`)
Envía un lote con `fechaHora` ISO local y reenvía de inmediato el mismo lote para verificar `lecturasDuplicadas: 4`:
```bash
python3 iot/simulador_nodo.py --token ap_1_<secreto_43_chars> --con-fecha --repetir-ultimo --ciclos 1
```

#### Simular varios nodos en paralelo en cada ronda
```bash
python3 iot/simulador_nodo.py --token ap_1_<secreto_A> --token ap_2_<secreto_B> --intervalo 15 --con-fecha
```

#### Prueba rápida con `curl`
```bash
curl -X POST http://localhost:8080/api/telemetria \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer ap_1_<secreto_43_chars>" \
  -d '{"fechaHora":"2026-12-01T08:30:00","lecturas":[{"tipoSensor":"humedad_suelo","valor":48.5},{"tipoSensor":"temperatura_ambiente","valor":27.2}]}'
```

---

## 3. Prueba de carga de nodos (A3 · `prueba_carga_nodos.py`)

El script `iot/prueba_carga_nodos.py` usa `ThreadPoolExecutor` y `urllib.request` (biblioteca estándar de Python 3) para enviar lotes realistas de 4 sensores con `fechaHora` ISO local desde múltiples nodos en paralelo y reportar éxitos 200, errores (4xx/5xx/conexión), latencias (`mín`, `promedio`, `p50`, `p95`, `p99`, `máx`) y throughput (`req/s`).

### Preparar archivo de tokens (opcional, recomendado para 10 nodos)
Crea un archivo temporal (no subirlo a Git) con un token por línea:
```text
# tokens_carga.txt (10 nodos de prueba)
ap_1_<secreto_nodo_1>
ap_2_<secreto_nodo_2>
...
ap_10_<secreto_nodo_10>
```

### Escenario completo A3: 10 nodos × 1 hora (cada 60 s = 600 solicitudes / 2 400 lecturas)
```bash
python3 iot/prueba_carga_nodos.py \
  --url http://localhost:8080/api/telemetria \
  --tokens-file tokens_carga.txt \
  --intervalo 60 \
  --duracion-min 60 \
  --salida-reporte reporte_carga_a3.md
```
> Si `--salida-reporte` termina en `.json`, guarda el reporte estructurado en JSON; con cualquier otra extensión (por ejemplo `.md`), guarda un informe en Markdown.

### Modo rápido de demostración (intervalo de 2 s durante 1 min)
```bash
python3 iot/prueba_carga_nodos.py \
  --url http://localhost:8080/api/telemetria \
  --token ap_1_<secreto_A> \
  --token ap_2_<secreto_B> \
  --intervalo 2 \
  --duracion-min 1 \
  --salida-reporte reporte_demo.md
```

### Validación sin servidor (`--dry-run`)
Verifica el parseo de argumentos, el formato `ap_<idNodo>_<secreto>` y la generación de lotes de 4 sensores sin abrir conexiones HTTP ni esperar intervalos:
```bash
python3 iot/prueba_carga_nodos.py --dry-run --token ap_1_demo --token ap_2_demo --ciclos 2
```

---

## 4. Diagrama de conexión de sensores al ESP32

### Diagrama de cableado (ESP32 DevKit V1)

```text
                       +-----------------------+
                       |     ESP32 DevKit      |
                       |                       |
   +---[ 3.3 V ]-------+ 3V3           GPIO 34 +-------> [AOUT] Sensor capacitivo
   |                   |              (ADC1_6) |                humedad de suelo
   |                   |                       |                (VCC->3V3, GND->GND)
   |   +---[ 10 kΩ ]---+                       |
   |   |  (pull-up)    |               GPIO 35 +-------> [PO/AOUT] Módulo sensor pH
   |   +---------------+ GPIO 4       (ADC1_7) |                   analógico
   |   |               |                       |                   (VCC->3V3*, GND->GND)
   |   v               |                       |
   | [DATA] DHT22      |                       |
   +->[VCC] (AM2302)   |                       |
   +--[GND]------------+ GND                   |
   |                   +-----------------------+
   |
   +---[ Tierra común (GND) para DHT22, humedad de suelo y pH ]
```

> **ADVERTENCIA CRÍTICA — Usar solo canales ADC1 con Wi-Fi activo:**
> En el ESP32 existen dos conversores analógico-digitales: **ADC1** (`GPIO 32–39`) y **ADC2** (`GPIO 0, 2, 4, 12–15, 25–27`).
> **ADC2 no se puede usar mientras el radio Wi-Fi está encendido** porque el driver Wi-Fi reserva ADC2 y las lecturas fallan o devuelven valores erráticos. Por eso los sensores analógicos (`humedad_suelo` y `ph_suelo`) **deben conectarse siempre a pines de ADC1** (`GPIO 34` y `GPIO 35`, que además son de solo entrada y muy limpios para lectura analógica).

> **\*Nota de voltaje para el módulo de pH:** si tu placa acondicionadora de pH se alimenta a `5 V`, asegúrate de usar un divisor resistivo o módulo con salida limitada a `≤ 3.3 V` antes de entrar a `GPIO 35` para no dañar el pin ADC del ESP32.

### Tabla resumen de pines

| Sensor | Variable en AgroPiura | Pin ESP32 | Alimentación | Notas |
|---|---|---:|---|---|
| Sensor capacitivo de humedad de suelo | `humedad_suelo` (%) | `GPIO 34` (ADC1_CH6) | 3.3 V / GND | Calibrar `ADC_SUELO_SECO` y `ADC_SUELO_MOJADO` |
| DHT22 (AM2302) | `temperatura_ambiente` (°C) y `humedad_ambiente` (%) | `GPIO 4` | 3.3 V / GND | Resistencia pull-up de `10 kΩ` entre `DATA` y `3V3` si el módulo no la integra |
| Módulo sensor de pH analógico | `ph_suelo` (pH) | `GPIO 35` (ADC1_CH7) | 3.3 V / GND | Calibrar con soluciones tampón pH 4.0 y pH 7.0; limitar salida a `≤ 3.3 V` |

### Pasos en Arduino IDE
1. Instala el soporte de placas **ESP32 by Espressif Systems** y la librería **DHT sensor library** (Adafruit).
2. Abre `iot/esp32_agropiura/esp32_agropiura.ino`.
3. Edita las constantes `WIFI_SSID`, `WIFI_PASSWORD`, `API_URL` (usando la IP LAN del servidor, no `localhost`) y `NODO_TOKEN` con tu token `ap_<idNodo>_<secreto>`.
4. Compila y sube al ESP32; abre el Monitor Serie a `115200` baudios para verificar las respuestas `HTTP 200` (el sketch aplica timeout HTTP de `8000 ms` y nunca imprime el token en el puerto serie).
