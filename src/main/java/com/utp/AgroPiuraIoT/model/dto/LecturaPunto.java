package com.utp.AgroPiuraIoT.model.dto;

/**
 * Punto de serie listo para graficar una lectura individual o un promedio diario
 * agregado (D1) del histórico. En modo detallado {@code minimo}, {@code maximo} y
 * {@code cantidad} son {@code null}; en modo agregado diario exponen el rango del día.
 */
public record LecturaPunto(
        String fechaHora,
        String variable,
        double valor,
        String unidad,
        boolean fueraDeRango,
        Double minimo,
        Double maximo,
        Long cantidad) {

    /** Constructor para lecturas individuales (sin agregación diaria). */
    public LecturaPunto(String fechaHora,
                        String variable,
                        double valor,
                        String unidad,
                        boolean fueraDeRango) {
        this(fechaHora, variable, valor, unidad, fueraDeRango, null, null, null);
    }
}
