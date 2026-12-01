# 13 · Reglas agronómicas

Reglas con las que AgroPiura IoT decide cuándo una lectura es un problema para el cultivo,
qué tan grave es y qué se le recomienda al agricultor. Este documento es el resultado del
issue **B3 · Validación agronómica** (#12) y se apoya en lo construido en B1 (#2,
episodios y severidad) y B2 (#7, plantillas y recomendaciones).

> **Estado (01/12/2026 · v1.0.0):** todas las reglas descritas en este documento (plantillas
> de umbrales B2, rangos físicos A1/B1/B3, severidad y episodios B1, recomendaciones y aviso
> de lluvia B2, lecturas atrasadas A3 y los 5 escenarios de B3) están **integradas en `main`**
> y cubiertas con las 9 pruebas activas de `ValidacionAgronomicaTest` y 24 pruebas unitarias
> en `MotorAgronomicoB2A3UnitTest`.

---

## 1. Umbrales por cultivo (plantillas de B2)

Al crear un cultivo se puede aplicar la plantilla de su tipo; el administrador la ajusta
después en **Umbrales**. Los valores viven en `src/main/resources/plantillas-umbral.csv`
(rama `feat/B2-plantillas-recomendaciones`), se siembran en la tabla `plantilla_umbral` y
cada fila guarda su fuente.

| Cultivo | Temperatura (°C) | Humedad ambiente (%) | pH de suelo | Fuente |
|---|:---:|:---:|:---:|---|
| Mango | 16 – 32 | 65 – 100 ¹ | 5,5 – 7,5 | MIDAGRI, Ficha Técnica N° 08 (2019) |
| Limón | 23 – 30 | 65 – 70 | 6,0 – 7,0 | MIDAGRI, Ficha Técnica N° 14 (2019) |
| Banano / plátano | 25 – 30 | 80 – 100 ¹ | 5,0 – 7,0 | MIDAGRI, Ficha Técnica N° 16 (2015); pH: FAO Ecocrop, *Musa* sp. (ficha 2483) |
| Arroz | 20 – 35 | 65 – 100 ¹ | 5,5 – 7,0 | MIDAGRI, Ficha Técnica N° 04 (2019); pH: FAO Ecocrop, *Oryza sativa* (ficha 1574) |
| Papa | 14 – 25 | 60 – 80 | 5,5 – 6,5 | MIDAGRI, Ficha Técnica N° 01 (2019) |

¹ La fuente solo da un mínimo (por ejemplo "> 65 %"); se usa 100 % como máximo porque es el
límite físico del sensor.

**Notas de criterio:**
- **Temperatura:** las fichas dan óptimos por etapa fenológica; la plantilla usa la
  *envolvente* (del menor mínimo al mayor máximo). Es un rango deliberadamente amplio: evita
  alertas en una etapa normal, a cambio de no detectar desvíos propios de una sola etapa.
- **Humedad de suelo:** no tiene plantilla porque el valor correcto depende de la textura
  del suelo (capacidad de campo y punto de marchitez). El administrador la configura a mano.
  En la validación se usó **30 – 70 %** como referencia de suelo franco.
- **Fuentes por verificar:** los valores y enlaces vienen de B2. Antes de la entrega,
  revisar cada uno contra el PDF original (columna `url_fuente` del CSV) y anotar aquí la
  página o tabla:

| Fuente | Enlace | Revisado (página / tabla) |
|---|---|---|
| MIDAGRI Ficha N° 08 · Mango | <https://repositorio.midagri.gob.pe/handle/20.500.13036/453> | ☐ |
| MIDAGRI Ficha N° 14 · Limonero | <https://repositorio.midagri.gob.pe/handle/20.500.13036/610> | ☐ |
| MIDAGRI Ficha N° 16 · Plátano | <https://www.midagri.gob.pe/portal/download/pdf/ais-2015/ficha16-platano.pdf> | ☐ |
| MIDAGRI Ficha N° 04 · Arroz | <https://repositorio.midagri.gob.pe/handle/20.500.13036/230> | ☐ |
| MIDAGRI Ficha N° 01 · Papa | <https://repositorio.midagri.gob.pe/handle/20.500.13036/228> | ☐ |
| FAO Ecocrop · *Musa* sp. | <https://ecocrop.apps.fao.org/ecocrop/srv/en/dataSheet?id=2483> | ☐ |
| FAO Ecocrop · *Oryza sativa* | <https://ecocrop.apps.fao.org/ecocrop/srv/en/dataSheet?id=1574> | ☐ |

## 2. Lecturas imposibles (sensor dañado)

Antes de comparar con el umbral del cultivo, la lectura se compara con el **rango físico**
del sensor (`model/RangoFisico.java`). Fuera de ese rango no es un problema del cultivo sino
del sensor:

| Variable | Rango físico aceptado |
|---|:---:|
| Humedad de suelo | 0 – 100 % |
| Humedad ambiente | 0 – 100 % |
| pH de suelo | 0 – 14 |
| Temperatura ambiente | −10 – 60 °C |

Regla implementada en `TelemetriaService` **y** como guardia defensiva en `AlertasService.evaluar`:
la lectura imposible **no genera alerta agronómica** ni notifica al agricultor como si su
cultivo tuviera un problema; queda en log como falla de sensor.

## 3. Severidad

La severidad mide qué tan lejos del rango está la lectura, como porcentaje del ancho del
rango del umbral (`agro.alertas.severidad.*`):

```
desvío = (mínimo − valor) / (máximo − mínimo)   si está bajo el mínimo
desvío = (valor − máximo) / (máximo − mínimo)   si está sobre el máximo
```

| Severidad | Desvío (configuración vigente en `application.properties`) | Ejemplo (humedad de suelo 30 – 70 %, ancho 40) |
|---|:---:|---|
| Leve | menor a 10 % | 27 – 29 % o 71 – 73 % |
| Moderada | desde 10 % hasta 25 % | 20 – 26 % o 74 – 80 % |
| Crítica | mayor a 25 % | menos de 20 % o más de 80 % |

Además, si un episodio permanece abierto durante al menos `agro.alertas.severidad.minutos-escalamiento`
(por defecto **60 minutos**), su severidad escala un nivel automáticamente (`leve` → `moderada` → `critica`).

## 4. Episodios

Un **episodio** agrupa lecturas consecutivas fuera de rango de la misma variable y dirección
(`bajo`/`alto`), para no enviar una alerta por cada lectura:

- **Se abre** con la primera lectura fuera de rango (una sola notificación por usuario).
- **Se actualiza** con cada lectura fuera de rango siguiente (`valor_extremo`, `cantidad_lecturas`,
  y severidad máxima alcanzada).
- **Se cierra** con la primera lectura que vuelve al rango, guardando `fecha_cierre`.
- **Nodos compartidos (N:M):** si un nodo pertenece a más de un cultivo, `AlertasService` evalúa
  todos los umbrales coincidentes.
- **Lecturas atrasadas (A3):** una lectura con `fechaHora` anterior a un episodio cerrado o
  anterior al inicio de uno abierto se guarda en `lecturas`, pero no reabre episodios cerrados
  ni altera episodios posteriores.

## 5. Recomendaciones (B2)

Cada alerta muestra una recomendación según la **variable** y la **dirección** (bajo el
mínimo / sobre el máximo). El catálogo vive en `src/main/resources/recomendaciones.properties`
(B2), no en el código. Contenido orientativo esperado:

| Variable | Bajo el mínimo | Sobre el máximo |
|---|---|---|
| Humedad de suelo | Regar; revisar que el sistema de riego funcione | Suspender el riego; revisar drenaje y encharcamiento |
| Temperatura | Proteger de frío (riego ligero, cobertura) | Regar en horas frescas; sombreo o mulch; evitar labores al mediodía |
| Humedad ambiente | Aumentar frecuencia de riego; vigilar estrés hídrico | Vigilar hongos; mejorar ventilación (poda) |
| pH de suelo | Análisis de suelo; evaluar encalado | Análisis de suelo; evaluar enmienda acidificante o materia orgánica |

Si OpenWeatherMap pronostica lluvia (probabilidad ≥ 50 %), la recomendación de riego lo
advierte. Sin clave de API la recomendación se muestra igual, sin el aviso.

Las recomendaciones son orientativas: no reemplazan la visita de un técnico agrónomo.

## 6. Validación con escenarios

Prueba automática: `src/test/java/com/utp/AgroPiuraIoT/ValidacionAgronomicaTest.java`.
Cultivo de mango (plantilla de la sección 1) con humedad de suelo 30 – 70 %, una lectura
por hora desde el 02/11/2026 06:00.

```powershell
.\mvnw.cmd test -Dtest=ValidacionAgronomicaTest
```

| # | Escenario | Lecturas | Esperado | Resultado en v1.0.0 |
|---|---|---|---|---|
| 1 | Sequía | Humedad de suelo 45 → 38 → 32 → 28 → 22 → 18 % | Sin alerta hasta 32 %; 1 episodio desde 28 %; notificación única; recomendación de regar; severidad leve → moderada → crítica | ✔ Cumplido y cubierto en `ValidacionAgronomicaTest` |
| 2 | Exceso de riego | Humedad de suelo 60 → 68 → 72 → 85 → 95 → 99 % | Episodio desde 72 %; recomendación de suspender riego y revisar drenaje; severidad hasta crítica | ✔ Cumplido y cubierto en `ValidacionAgronomicaTest` |
| 3 | Ola de calor | Temperatura 28 → 31 → 33 → 36 → 38 → 34 → 30 → 27 °C (y humedad del aire 45 %) | Un episodio abierto en 33 °C (4 lecturas, extremo 38 °C) y cerrado en 30 °C; alerta aparte por aire seco | ✔ Cumplido y cubierto en `ValidacionAgronomicaTest` |
| 4 | Sensor dañado | pH 20,00 y temperatura −50 °C | Sin alerta agronómica; descartado por `RangoFisico` y registrado en log | ✔ Cumplido y cubierto en `ValidacionAgronomicaTest` y `MotorAgronomicoB2A3UnitTest` |
| 5 | Nodo caído | 3 lecturas y luego silencio > 6 h | Nodo pasa a `SIN_CONEXION` y `NodoService` abre `alerta_nodo` | ✔ Cumplido y cubierto en `ValidacionAgronomicaTest` y `NodoServiceTest` |

Todas las pruebas de `ValidacionAgronomicaTest` (9/9) se encuentran activas (0 `@Disabled`).
