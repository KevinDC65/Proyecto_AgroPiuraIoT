package com.utp.AgroPiuraIoT.model.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Resumen general del dashboard y del mapa, incluidos los indicadores de gestión (D2):
 * porcentaje de lecturas dentro de rango en los últimos 7 días, tiempo medio de cierre
 * de episodios de alerta y disponibilidad de nodos activos.
 */
public record DashboardResumen(
        long cultivosActivos,
        long alertasActivas,
        BigDecimal humedadPromedio,
        BigDecimal temperaturaPromedio,
        String ultimaSincronizacion,
        long nodosEnLinea,
        long nodosTotal,
        long nodosActivos,
        BigDecimal porcentajeEnRango7d,
        BigDecimal tiempoMedioCierreMinutos,
        String tiempoMedioCierreTexto,
        BigDecimal disponibilidadNodos,
        List<CultivoEstado> cultivos) {

    /** Constructor de compatibilidad con la firma previa a D2. */
    public DashboardResumen(
            long cultivosActivos,
            long alertasActivas,
            BigDecimal humedadPromedio,
            BigDecimal temperaturaPromedio,
            String ultimaSincronizacion,
            long nodosEnLinea,
            long nodosTotal,
            List<CultivoEstado> cultivos) {
        this(cultivosActivos,
                alertasActivas,
                humedadPromedio,
                temperaturaPromedio,
                ultimaSincronizacion,
                nodosEnLinea,
                nodosTotal,
                nodosTotal,
                null,
                null,
                "Sin datos",
                calcularPorcentaje(nodosEnLinea, nodosTotal),
                cultivos);
    }

    private static BigDecimal calcularPorcentaje(long numerador, long denominador) {
        if (denominador <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerador * 100L)
                .divide(BigDecimal.valueOf(denominador), 1, RoundingMode.HALF_UP);
    }

    public record CultivoEstado(
            Integer idCultivo,
            String nombre,
            BigDecimal humedad,
            BigDecimal temperatura,
            String estado,
            BigDecimal latitud,
            BigDecimal longitud,
            String estadoConexion,
            int nodosEnLinea,
            int nodosTotal,
            int nodosActivos,
            BigDecimal porcentajeEnRango7d,
            BigDecimal disponibilidadNodos) {

        /** Constructor de compatibilidad con la firma previa a D2. */
        public CultivoEstado(
                Integer idCultivo,
                String nombre,
                BigDecimal humedad,
                BigDecimal temperatura,
                String estado,
                BigDecimal latitud,
                BigDecimal longitud,
                String estadoConexion,
                int nodosEnLinea,
                int nodosTotal) {
            this(idCultivo,
                    nombre,
                    humedad,
                    temperatura,
                    estado,
                    latitud,
                    longitud,
                    estadoConexion,
                    nodosEnLinea,
                    nodosTotal,
                    nodosTotal,
                    null,
                    calcularPorcentaje(nodosEnLinea, nodosTotal));
        }
    }
}
