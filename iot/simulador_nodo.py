#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
AgroPiura IoT - Simulador de uno o varios nodos ESP32 (A2/A3).

Envía lecturas reales a POST /api/telemetria autenticándose con el token Bearer
estructurado ap_<idNodo>_<secreto> del nodo. Compatible con Python 3 y Python 2.7
sin dependencias externas.

Ejemplos:
  python3 iot/simulador_nodo.py --token ap_1_<secreto_43_chars>
  python3 iot/simulador_nodo.py --token ap_1_<secreto_43_chars> --intervalo 10 --ciclos 5
  python3 iot/simulador_nodo.py --token ap_1_<secreto_43_chars> --anomalia --ciclos 3
  python3 iot/simulador_nodo.py --token ap_1_<secreto_43_chars> --con-fecha --repetir-ultimo --ciclos 1
"""

from __future__ import print_function
import argparse
from datetime import datetime
import json
import random
import sys
import time

try:
    import urllib.request as urlreq
    import urllib.error as urlerr
except ImportError:
    import urllib2 as urlreq
    import urllib2 as urlerr


def generar_lote(forzar_anomalia, con_fecha=False):
    if forzar_anomalia:
        humedad_suelo = round(random.uniform(8.0, 18.0), 2)
        temperatura = round(random.uniform(37.5, 43.0), 2)
        humedad_amb = round(random.uniform(20.0, 35.0), 2)
        ph_suelo = round(random.uniform(4.2, 4.9), 2)
    else:
        humedad_suelo = round(random.uniform(42.0, 68.0), 2)
        temperatura = round(random.uniform(22.0, 31.0), 2)
        humedad_amb = round(random.uniform(50.0, 75.0), 2)
        ph_suelo = round(random.uniform(6.0, 7.2), 2)

    lote = {
        "lecturas": [
            {"tipoSensor": "humedad_suelo", "valor": humedad_suelo},
            {"tipoSensor": "temperatura_ambiente", "valor": temperatura},
            {"tipoSensor": "humedad_ambiente", "valor": humedad_amb},
            {"tipoSensor": "ph_suelo", "valor": ph_suelo},
        ]
    }
    if con_fecha:
        lote["fechaHora"] = datetime.now().strftime("%Y-%m-%dT%H:%M:%S")
    return lote


def etiqueta_nodo(token, idx):
    partes = token.split("_")
    if len(partes) >= 3 and partes[0] == "ap":
        return partes[1]
    return "#%d" % idx


def enviar_telemetria(url, token, payload):
    cuerpo = json.dumps(payload).encode("utf-8")
    req = urlreq.Request(
        url,
        data=cuerpo,
        headers={
            "Content-Type": "application/json",
            "Authorization": "Bearer " + token,
        },
    )
    try:
        resp = urlreq.urlopen(req, timeout=10)
        codigo = getattr(resp, "status", None) or resp.getcode()
        texto = resp.read().decode("utf-8", "replace")
        resp.close()
        return codigo, texto
    except urlerr.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")
    except urlerr.URLError as e:
        return 0, "Error de conexión: " + str(e.reason)


def reenviar_ultimos(url, ultimos_lotes):
    marca = datetime.now().strftime("%H:%M:%S")
    for idx, token, payload in ultimos_lotes:
        codigo, cuerpo = enviar_telemetria(url, token, payload)
        etiqueta = etiqueta_nodo(token, idx)
        print(
            "[%s] Reenvío duplicado (A3) - Nodo %s (fechaHora=%s) -> HTTP %d: %s"
            % (marca, etiqueta, payload.get("fechaHora", "sin fecha"), codigo, cuerpo)
        )


def main():
    parser = argparse.ArgumentParser(description="Simulador de nodos IoT para AgroPiura IoT")
    parser.add_argument(
        "--url",
        default="http://localhost:8080/api/telemetria",
        help="URL del endpoint de telemetría (default: http://localhost:8080/api/telemetria)",
    )
    parser.add_argument(
        "--token",
        action="append",
        required=True,
        help="Token Bearer ap_<idNodo>_<secreto> del nodo (repetible para varios nodos)",
    )
    parser.add_argument(
        "--intervalo",
        type=float,
        default=10.0,
        help="Segundos entre envíos (default: 10)",
    )
    parser.add_argument(
        "--ciclos",
        type=int,
        default=0,
        help="Cantidad de rondas de envío (0 = infinito hasta Ctrl+C)",
    )
    parser.add_argument(
        "--anomalia",
        action="store_true",
        help="Envía valores fuera de rango típico para ejercitar alertas por episodio",
    )
    parser.add_argument(
        "--con-fecha",
        action="store_true",
        help="Incluye fechaHora ISO local actual (AAAA-MM-DDTHH:MM:SS) en cada lote",
    )
    parser.add_argument(
        "--repetir-ultimo",
        action="store_true",
        help="Reenvía el último lote con la misma fechaHora para demostrar deduplicación A3 (activa --con-fecha automáticamente)",
    )
    args = parser.parse_args()

    incluir_fecha = args.con_fecha or args.repetir_ultimo
    ultimos_lotes = []
    ronda = 0
    try:
        while args.ciclos == 0 or ronda < args.ciclos:
            ronda += 1
            marca = datetime.now().strftime("%H:%M:%S")
            ultimos_lotes = []
            for idx, token in enumerate(args.token, 1):
                payload = generar_lote(args.anomalia, con_fecha=incluir_fecha)
                ultimos_lotes.append((idx, token, payload))
                codigo, cuerpo = enviar_telemetria(args.url, token, payload)
                etiqueta = etiqueta_nodo(token, idx)
                extra_fecha = " (fechaHora=%s)" % payload["fechaHora"] if incluir_fecha else ""
                print(
                    "[%s] Ronda %d - Nodo %s%s -> HTTP %d: %s"
                    % (marca, ronda, etiqueta, extra_fecha, codigo, cuerpo)
                )
            if args.repetir_ultimo and args.ciclos == 0:
                reenviar_ultimos(args.url, ultimos_lotes)
            if args.ciclos == 0 or ronda < args.ciclos:
                time.sleep(max(0.5, args.intervalo))

        if args.repetir_ultimo and args.ciclos > 0 and ultimos_lotes:
            reenviar_ultimos(args.url, ultimos_lotes)
    except KeyboardInterrupt:
        print("\nSimulador detenido por el usuario.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
