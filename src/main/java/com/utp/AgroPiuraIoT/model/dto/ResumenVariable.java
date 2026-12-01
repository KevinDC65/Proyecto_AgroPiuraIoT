package com.utp.AgroPiuraIoT.model.dto;

import java.math.BigDecimal;

/**
 * Estadísticas agregadas de una variable en el histórico, incluida su tendencia
 * respecto a los 7 días inmediatamente anteriores (D2).
 */
public record ResumenVariable(
        String variable,
        String unidad,
        BigDecimal minimo,
        BigDecimal maximo,
        BigDecimal promedio,
        long total,
        long fueraDeRango,
        String tendencia,
        BigDecimal deltaPorcentaje) {

    public static final String TENDENCIA_SUBE = "SUBE";
    public static final String TENDENCIA_BAJA = "BAJA";
    public static final String TENDENCIA_ESTABLE = "ESTABLE";
    public static final String TENDENCIA_SIN_REFERENCIA = "SIN_REFERENCIA";

    /** Constructor de compatibilidad con la firma previa a D2. */
    public ResumenVariable(
            String variable,
            String unidad,
            BigDecimal minimo,
            BigDecimal maximo,
            BigDecimal promedio,
            long total,
            long fueraDeRango) {
        this(variable, unidad, minimo, maximo, promedio, total, fueraDeRango,
                TENDENCIA_SIN_REFERENCIA, null);
    }

    /** Etiqueta legible con símbolo de dirección para vistas y reportes (accesible sin depender de color). */
    public String etiquetaTendencia() {
        if (TENDENCIA_SUBE.equals(tendencia)) {
            return "↑ Sube";
        }
        if (TENDENCIA_BAJA.equals(tendencia)) {
            return "↓ Baja";
        }
        if (TENDENCIA_ESTABLE.equals(tendencia)) {
            return "→ Estable";
        }
        return "— Sin referencia";
    }
}
