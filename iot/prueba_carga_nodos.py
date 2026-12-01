#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AgroPiura IoT - Prueba de carga concurrente para nodos IoT (A3).

Ejecuta múltiples nodos virtuales en paralelo enviando lotes realistas de
4 sensores (con fechaHora ISO local) a POST /api/telemetria, midiendo
códigos HTTP, latencias (mín, promedio, p50, p95, p99, máx) y throughput.

Sin dependencias externas (solo biblioteca estándar de Python 3).

Ejemplos:
  # Prueba completa A3: 10 nodos cada 60 s durante 60 min (600 solicitudes)
  python3 iot/prueba_carga_nodos.py \\
      --url http://localhost:8080/api/telemetria \\
      --tokens-file iot/tokens_carga.txt \\
      --intervalo 60 --duracion-min 60 \\
      --salida-reporte reporte_carga_a3.md

  # Demostración rápida (2 s de intervalo durante 1 min)
  python3 iot/prueba_carga_nodos.py \\
      --token ap_1_SECRETO --token ap_2_SECRETO \\
      --intervalo 2 --duracion-min 1

  # Validación de configuración y lotes sin servidor activo (--dry-run)
  python3 iot/prueba_carga_nodos.py --dry-run --token ap_1_demo --token ap_2_demo --ciclos 2
"""

import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timedelta
import json
import math
import os
import random
import statistics
import sys
import time
import urllib.error
import urllib.request


OBJETIVO_P95_MS = 200.0
SENSORES_POR_LOTE = 4


def validar_formato_token(token):
    """Valida si el token sigue el formato estructurado O(1) ap_<idNodo>_<secreto>."""
    partes = token.split("_", 2)
    if len(partes) != 3 or partes[0] != "ap":
        return False, "sin prefijo estructurado ap_<idNodo>_<secreto>"
    if not partes[1].isdigit() or int(partes[1]) <= 0:
        return False, "idNodo no numérico en prefijo ap_<idNodo>_"
    if not partes[2]:
        return False, "secreto vacío"
    return True, None


def etiqueta_nodo(token, indice):
    """Genera una etiqueta segura para logs/reportes sin exponer jamás el secreto."""
    partes = token.split("_", 2)
    if len(partes) >= 3 and partes[0] == "ap" and partes[1].isdigit():
        return "nodo-{}".format(partes[1])
    return "nodo-#{}".format(indice)


def cargar_tokens(tokens_cli, ruta_archivo, dry_run):
    """Combina tokens de --token y --tokens-file (ignorando líneas vacías y #)."""
    tokens = []
    for t in tokens_cli or []:
        limpio = t.strip()
        if limpio:
            tokens.append(limpio)

    if ruta_archivo:
        with open(ruta_archivo, "r", encoding="utf-8-sig") as fh:
            for linea in fh:
                limpio = linea.strip()
                if not limpio or limpio.startswith("#"):
                    continue
                tokens.append(limpio)

    if not tokens and dry_run:
        tokens = ["ap_{}_dryrun_demo_token_solo_simulacion".format(i) for i in range(1, 11)]

    return tokens


def generar_lote(fecha_iso, forzar_anomalia=False, rng=None):
    """Genera un lote realista de 4 sensores con marca temporal fechaHora ISO local."""
    r = rng if rng is not None else random
    if forzar_anomalia:
        humedad_suelo = round(r.uniform(8.0, 18.0), 2)
        temperatura = round(r.uniform(37.5, 43.0), 2)
        humedad_amb = round(r.uniform(20.0, 35.0), 2)
        ph_suelo = round(r.uniform(4.2, 4.9), 2)
    else:
        humedad_suelo = round(r.uniform(42.0, 68.0), 2)
        temperatura = round(r.uniform(22.0, 31.0), 2)
        humedad_amb = round(r.uniform(50.0, 75.0), 2)
        ph_suelo = round(r.uniform(6.0, 7.2), 2)

    return {
        "fechaHora": fecha_iso,
        "lecturas": [
            {"tipoSensor": "humedad_suelo", "valor": humedad_suelo},
            {"tipoSensor": "temperatura_ambiente", "valor": temperatura},
            {"tipoSensor": "humedad_ambiente", "valor": humedad_amb},
            {"tipoSensor": "ph_suelo", "valor": ph_suelo},
        ],
    }


def enviar_solicitud(url, token, etiqueta, payload, timeout_s, dry_run):
    """Envía un lote al endpoint (o simula el envío en --dry-run) y mide la latencia en ms."""
    cuerpo = json.dumps(payload).encode("utf-8")
    inicio = time.perf_counter()

    if dry_run:
        # Valida serialización JSON y simula una latencia mínima sintética sin red
        _ = json.loads(cuerpo.decode("utf-8"))
        latencia_ms = (time.perf_counter() - inicio) * 1000.0
        return {
            "nodo": etiqueta,
            "codigo": 200,
            "latencia_ms": latencia_ms,
            "lecturas_procesadas": len(payload["lecturas"]),
            "lecturas_duplicadas": 0,
            "lecturas_rechazadas": 0,
            "error": None,
        }

    req = urllib.request.Request(
        url,
        data=cuerpo,
        method="POST",
        headers={
            "Content-Type": "application/json",
            "Authorization": "Bearer " + token,
        },
    )
    codigo = 0
    error_msg = None
    procesadas = 0
    duplicadas = 0
    rechazadas = 0

    try:
        with urllib.request.urlopen(req, timeout=timeout_s) as resp:
            codigo = getattr(resp, "status", None) or resp.getcode()
            texto = resp.read().decode("utf-8", "replace")
            try:
                datos = json.loads(texto)
                procesadas = int(datos.get("lecturasProcesadas", 0) or 0)
                duplicadas = int(datos.get("lecturasDuplicadas", 0) or 0)
                rechazadas = int(datos.get("lecturasRechazadas", 0) or 0)
            except (ValueError, TypeError):
                pass
    except urllib.error.HTTPError as e:
        codigo = e.code
        detalle = e.read().decode("utf-8", "replace").strip()
        error_msg = "HTTP {}: {}".format(codigo, detalle[:180])
    except urllib.error.URLError as e:
        codigo = 0
        error_msg = "Conexión: {}".format(e.reason)
    except Exception as e:
        codigo = 0
        error_msg = "Error inesperado: {}".format(e)

    latencia_ms = (time.perf_counter() - inicio) * 1000.0
    return {
        "nodo": etiqueta,
        "codigo": codigo,
        "latencia_ms": latencia_ms,
        "lecturas_procesadas": procesadas,
        "lecturas_duplicadas": duplicadas,
        "lecturas_rechazadas": rechazadas,
        "error": error_msg,
    }


def calcular_percentil(valores_ordenados, percentil):
    """Calcula un percentil (0..100) usando interpolación lineal sobre datos ordenados."""
    if not valores_ordenados:
        return 0.0
    n = len(valores_ordenados)
    if n == 1:
        return valores_ordenados[0]
    pos = (percentil / 100.0) * (n - 1)
    bajo = int(math.floor(pos))
    alto = int(math.ceil(pos))
    if bajo == alto:
        return valores_ordenados[bajo]
    frac = pos - bajo
    return valores_ordenados[bajo] * (1.0 - frac) + valores_ordenados[alto] * frac


def construir_resumen(resultados, config, inicio_iso, fin_iso, duracion_real_s, ciclos_ejecutados):
    """Agrega las métricas finales de la prueba de carga."""
    total = len(resultados)
    exitos_200 = sum(1 for r in resultados if r["codigo"] == 200)
    errores_4xx = sum(1 for r in resultados if 400 <= r["codigo"] < 500)
    errores_5xx = sum(1 for r in resultados if 500 <= r["codigo"] < 600)
    errores_conexion = sum(1 for r in resultados if r["codigo"] == 0)
    otros_codigos = total - exitos_200 - errores_4xx - errores_5xx - errores_conexion
    total_errores = total - exitos_200

    conteo_codigos = Counter(r["codigo"] for r in resultados)
    latencias = sorted(r["latencia_ms"] for r in resultados)

    if latencias:
        lat_min = latencias[0]
        lat_prom = statistics.mean(latencias)
        lat_p50 = calcular_percentil(latencias, 50)
        lat_p95 = calcular_percentil(latencias, 95)
        lat_p99 = calcular_percentil(latencias, 99)
        lat_max = latencias[-1]
    else:
        lat_min = lat_prom = lat_p50 = lat_p95 = lat_p99 = lat_max = 0.0

    duracion_seg = max(duracion_real_s, 1e-6)
    throughput_req_s = total / duracion_seg
    lecturas_enviadas = total * SENSORES_POR_LOTE
    lecturas_procesadas = sum(r["lecturas_procesadas"] for r in resultados)
    lecturas_duplicadas = sum(r["lecturas_duplicadas"] for r in resultados)
    lecturas_rechazadas = sum(r["lecturas_rechazadas"] for r in resultados)
    tasa_error_pct = (100.0 * total_errores / total) if total > 0 else 0.0

    muestra_errores = [
        {"nodo": r["nodo"], "codigo": r["codigo"], "detalle": r["error"]}
        for r in resultados
        if r["error"]
    ][:10]

    cumple_errores = total > 0 and total_errores == 0
    cumple_p95 = total > 0 and lat_p95 < OBJETIVO_P95_MS

    return {
        "modo": "dry-run" if config["dry_run"] else "real",
        "url": config["url"],
        "inicio": inicio_iso,
        "fin": fin_iso,
        "duracion_real_s": round(duracion_real_s, 3),
        "nodos": config["nodos"],
        "ciclos_objetivo": config["ciclos_objetivo"],
        "ciclos_ejecutados": ciclos_ejecutados,
        "intervalo_s": config["intervalo_s"],
        "total_solicitudes": total,
        "exitos_200": exitos_200,
        "errores_4xx": errores_4xx,
        "errores_5xx": errores_5xx,
        "errores_conexion": errores_conexion,
        "otros_codigos": otros_codigos,
        "total_errores": total_errores,
        "tasa_error_pct": round(tasa_error_pct, 2),
        "codigos_http": {str(k): v for k, v in sorted(conteo_codigos.items())},
        "lecturas": {
            "enviadas": lecturas_enviadas,
            "procesadas": lecturas_procesadas,
            "duplicadas": lecturas_duplicadas,
            "rechazadas": lecturas_rechazadas,
        },
        "latencia_ms": {
            "min": round(lat_min, 2),
            "promedio": round(lat_prom, 2),
            "p50": round(lat_p50, 2),
            "p95": round(lat_p95, 2),
            "p99": round(lat_p99, 2),
            "max": round(lat_max, 2),
        },
        "throughput_req_s": round(throughput_req_s, 3),
        "objetivo_a3": {
            "sin_errores": cumple_errores,
            "p95_menor_200ms": cumple_p95,
            "cumplido": cumple_errores and cumple_p95,
        },
        "muestra_errores": muestra_errores,
    }


def formatear_markdown(resumen):
    """Genera un reporte legible en Markdown con los resultados de la prueba."""
    lat = resumen["latencia_ms"]
    lec = resumen["lecturas"]
    obj = resumen["objetivo_a3"]
    estado_a3 = "APROBADO" if obj["cumplido"] else "CON OBSERVACIONES"
    if resumen["modo"] == "dry-run":
        estado_a3 = "SIMULACIÓN DRY-RUN (sin tráfico de red)"

    lineas = [
        "# Reporte de Prueba de Carga IoT (A3)",
        "",
        "- **Modo:** `{}`".format(resumen["modo"]),
        "- **Endpoint:** `{}`".format(resumen["url"]),
        "- **Inicio:** `{}` · **Fin:** `{}`".format(resumen["inicio"], resumen["fin"]),
        "- **Configuración:** {} nodo(s), {} ciclo(s) ejecutado(s) de {}, intervalo {} s".format(
            resumen["nodos"],
            resumen["ciclos_ejecutados"],
            resumen["ciclos_objetivo"],
            resumen["intervalo_s"],
        ),
        "- **Duración real:** {:.3f} s".format(resumen["duracion_real_s"]),
        "- **Estado objetivo A3 (0 % errores y p95 < 200 ms):** **{}**".format(estado_a3),
        "",
        "## Resumen de solicitudes",
        "",
        "| Métrica | Valor |",
        "|---|---:|",
        "| Total de solicitudes | {} |".format(resumen["total_solicitudes"]),
        "| Éxitos HTTP 200 | {} |".format(resumen["exitos_200"]),
        "| Errores 4xx | {} |".format(resumen["errores_4xx"]),
        "| Errores 5xx | {} |".format(resumen["errores_5xx"]),
        "| Errores de conexión / timeout | {} |".format(resumen["errores_conexion"]),
        "| Tasa de error | {:.2f} % |".format(resumen["tasa_error_pct"]),
        "| Lecturas enviadas (4 por lote) | {} |".format(lec["enviadas"]),
        "| Lecturas procesadas | {} |".format(lec["procesadas"]),
        "| Lecturas duplicadas | {} |".format(lec["duplicadas"]),
        "| Lecturas rechazadas | {} |".format(lec["rechazadas"]),
        "| Throughput | {:.3f} req/s |".format(resumen["throughput_req_s"]),
        "",
        "## Latencia (ms)",
        "",
        "| Mín | Promedio | p50 | p95 | p99 | Máx |",
        "|---:|---:|---:|---:|---:|---:|",
        "| {:.2f} | {:.2f} | {:.2f} | {:.2f} | {:.2f} | {:.2f} |".format(
            lat["min"], lat["promedio"], lat["p50"], lat["p95"], lat["p99"], lat["max"]
        ),
    ]

    if resumen["muestra_errores"]:
        lineas.extend(["", "## Muestra de errores (máx. 10)", ""])
        for err in resumen["muestra_errores"]:
            lineas.append("- `{}` (HTTP {}): {}".format(err["nodo"], err["codigo"], err["detalle"]))

    return "\n".join(lineas) + "\n"


def imprimir_resumen(resumen):
    """Imprime el resumen estructurado en consola."""
    lat = resumen["latencia_ms"]
    lec = resumen["lecturas"]
    print("\n" + "=" * 68)
    print("RESUMEN PRUEBA DE CARGA IoT (A3) [modo: {}]".format(resumen["modo"]))
    print("=" * 68)
    print("Endpoint          : {}".format(resumen["url"]))
    print("Nodos / Ciclos    : {} nodo(s) x {}/{} ciclo(s) (intervalo {} s)".format(
        resumen["nodos"],
        resumen["ciclos_ejecutados"],
        resumen["ciclos_objetivo"],
        resumen["intervalo_s"],
    ))
    print("Duración real     : {:.3f} s".format(resumen["duracion_real_s"]))
    print("Total solicitudes : {}".format(resumen["total_solicitudes"]))
    print("  Éxitos (200)    : {}".format(resumen["exitos_200"]))
    print("  Errores 4xx     : {}".format(resumen["errores_4xx"]))
    print("  Errores 5xx     : {}".format(resumen["errores_5xx"]))
    print("  Errores conex.  : {}".format(resumen["errores_conexion"]))
    print("Tasa de error     : {:.2f} %".format(resumen["tasa_error_pct"]))
    print("Lecturas          : {} enviadas | {} procesadas | {} duplicadas | {} rechazadas".format(
        lec["enviadas"], lec["procesadas"], lec["duplicadas"], lec["rechazadas"]
    ))
    print("Latencia (ms)     : min={:.2f} | prom={:.2f} | p50={:.2f} | p95={:.2f} | p99={:.2f} | max={:.2f}".format(
        lat["min"], lat["promedio"], lat["p50"], lat["p95"], lat["p99"], lat["max"]
    ))
    print("Throughput        : {:.3f} req/s".format(resumen["throughput_req_s"]))
    if resumen["modo"] == "dry-run":
        print("Validación A3     : DRY-RUN OK (configuración y generación de lotes validadas)")
    else:
        cumple = "CUMPLE" if resumen["objetivo_a3"]["cumplido"] else "NO CUMPLE"
        print("Objetivo A3       : {} (0 % errores y p95 < {:.0f} ms)".format(cumple, OBJETIVO_P95_MS))
    print("=" * 68)


def guardar_reporte(ruta, resumen):
    """Guarda el resumen en formato JSON (.json) o Markdown (cualquier otra extensión)."""
    directorio = os.path.dirname(os.path.abspath(ruta))
    if directorio and not os.path.exists(directorio):
        os.makedirs(directorio, exist_ok=True)

    if ruta.lower().endswith(".json"):
        contenido = json.dumps(resumen, indent=2, ensure_ascii=False) + "\n"
    else:
        contenido = formatear_markdown(resumen)

    with open(ruta, "w", encoding="utf-8") as fh:
        fh.write(contenido)


def parsear_argumentos(argv=None):
    parser = argparse.ArgumentParser(
        description="Prueba de carga concurrente para nodos IoT de AgroPiura (A3)."
    )
    parser.add_argument(
        "--url",
        default="http://localhost:8080/api/telemetria",
        help="URL del endpoint de telemetría (default: http://localhost:8080/api/telemetria)",
    )
    parser.add_argument(
        "--token",
        action="append",
        default=[],
        help="Token Bearer ap_<idNodo>_<secreto> (repetible para múltiples nodos)",
    )
    parser.add_argument(
        "--tokens-file",
        default=None,
        help="Archivo de texto con un token Bearer por línea (ignora líneas vacías y #)",
    )
    parser.add_argument(
        "--intervalo",
        type=float,
        default=60.0,
        help="Segundos entre ciclos de envío por nodo (default: 60)",
    )
    parser.add_argument(
        "--duracion-min",
        type=float,
        default=60.0,
        help="Duración objetivo de la prueba en minutos (default: 60). Se ignora si se indica --ciclos",
    )
    parser.add_argument(
        "--ciclos",
        type=int,
        default=0,
        help="Cantidad exacta de ciclos a ejecutar (si es > 0 sobrescribe --duracion-min)",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=10.0,
        help="Timeout HTTP en segundos por solicitud (default: 10)",
    )
    parser.add_argument(
        "--max-workers",
        type=int,
        default=0,
        help="Hilos concurrentes máximos (default: cantidad de nodos, tope 32)",
    )
    parser.add_argument(
        "--anomalia",
        action="store_true",
        help="Envía valores fuera de rango agronómico para ejercitar alertas bajo carga",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Valida configuración y generación de lotes sin conectar al servidor ni esperar intervalos",
    )
    parser.add_argument(
        "--salida-reporte",
        default=None,
        help="Ruta opcional para guardar el resumen en Markdown (.md) o JSON (.json)",
    )
    return parser.parse_args(argv)


def main(argv=None):
    args = parsear_argumentos(argv)

    if args.intervalo <= 0:
        print("Error: --intervalo debe ser mayor que 0.", file=sys.stderr)
        return 2
    if args.ciclos < 0:
        print("Error: --ciclos no puede ser negativo.", file=sys.stderr)
        return 2
    if args.ciclos == 0 and args.duracion_min <= 0:
        print("Error: --duracion-min debe ser mayor que 0.", file=sys.stderr)
        return 2

    try:
        tokens = cargar_tokens(args.token, args.tokens_file, args.dry_run)
    except OSError as e:
        print("Error al leer --tokens-file: {}".format(e), file=sys.stderr)
        return 2

    if not tokens:
        print(
            "Error: debes especificar al menos un token con --token o --tokens-file "
            "(o usar --dry-run para validar la configuración).",
            file=sys.stderr,
        )
        return 2

    etiquetas = []
    for idx, token in enumerate(tokens, 1):
        etq = etiqueta_nodo(token, idx)
        etiquetas.append(etq)
        valido, motivo = validar_formato_token(token)
        if not valido:
            print(
                "[AVISO] {} no cumple formato O(1) esperado ({}).".format(etq, motivo),
                file=sys.stderr,
            )

    if args.ciclos > 0:
        ciclos_objetivo = args.ciclos
    else:
        ciclos_objetivo = max(1, int(round((args.duracion_min * 60.0) / args.intervalo)))

    max_workers = args.max_workers if args.max_workers > 0 else min(32, len(tokens))

    print(
        "Iniciando prueba de carga A3 [modo={}]: {} nodo(s), {} ciclo(s), intervalo={} s, workers={}".format(
            "dry-run" if args.dry_run else "real",
            len(tokens),
            ciclos_objetivo,
            args.intervalo,
            max_workers,
        )
    )
    if args.dry_run:
        print("Modo --dry-run activo: no se realizarán peticiones de red ni esperas entre ciclos.")

    resultados = []
    ciclos_ejecutados = 0
    inicio_dt = datetime.now().replace(microsecond=0)
    inicio_iso = inicio_dt.isoformat()
    t_inicio_global = time.perf_counter()

    try:
        with ThreadPoolExecutor(max_workers=max_workers) as executor:
            for ciclo in range(1, ciclos_objetivo + 1):
                t_inicio_ciclo = time.perf_counter()
                if args.dry_run:
                    marca_lote = (
                        inicio_dt + timedelta(seconds=int(round((ciclo - 1) * args.intervalo)))
                    ).isoformat()
                else:
                    marca_lote = datetime.now().replace(microsecond=0).isoformat()

                futuros = []
                for idx, (token, etq) in enumerate(zip(tokens, etiquetas)):
                    rng = random.Random()
                    payload = generar_lote(marca_lote, forzar_anomalia=args.anomalia, rng=rng)
                    futuros.append(
                        executor.submit(
                            enviar_solicitud,
                            args.url,
                            token,
                            etq,
                            payload,
                            args.timeout,
                            args.dry_run,
                        )
                    )

                resultados_ciclo = [f.result() for f in as_completed(futuros)]
                resultados.extend(resultados_ciclo)
                ciclos_ejecutados = ciclo

                ok_ciclo = sum(1 for r in resultados_ciclo if r["codigo"] == 200)
                err_ciclo = len(resultados_ciclo) - ok_ciclo
                p95_ciclo = calcular_percentil(
                    sorted(r["latencia_ms"] for r in resultados_ciclo), 95
                )
                print(
                    "[Ciclo {}/{}] fechaHora={} | OK={} | Err={} | p95={:.2f} ms".format(
                        ciclo, ciclos_objetivo, marca_lote, ok_ciclo, err_ciclo, p95_ciclo
                    )
                )

                if not args.dry_run and ciclo < ciclos_objetivo:
                    transcurrido = time.perf_counter() - t_inicio_ciclo
                    espera = args.intervalo - transcurrido
                    if espera > 0:
                        time.sleep(espera)
    except KeyboardInterrupt:
        print("\nPrueba interrumpida por el usuario; generando resumen parcial...")

    duracion_real_s = time.perf_counter() - t_inicio_global
    fin_iso = datetime.now().replace(microsecond=0).isoformat()

    config = {
        "dry_run": args.dry_run,
        "url": args.url,
        "nodos": len(tokens),
        "ciclos_objetivo": ciclos_objetivo,
        "intervalo_s": args.intervalo,
    }
    resumen = construir_resumen(
        resultados, config, inicio_iso, fin_iso, duracion_real_s, ciclos_ejecutados
    )
    imprimir_resumen(resumen)

    if args.salida_reporte:
        guardar_reporte(args.salida_reporte, resumen)
        print("Reporte guardado en: {}".format(args.salida_reporte))

    if not args.dry_run and resumen["total_errores"] > 0:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
