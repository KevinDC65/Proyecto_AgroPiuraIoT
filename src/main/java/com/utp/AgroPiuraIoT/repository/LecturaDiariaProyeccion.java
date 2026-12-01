package com.utp.AgroPiuraIoT.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Proyección Spring Data para lecturas agregadas por día y tipo de sensor
 * mediante {@code date_trunc('day', l.fecha_hora)} en PostgreSQL (D1).
 */
public interface LecturaDiariaProyeccion {

    LocalDate getDia();

    Integer getIdTipoSensor();

    String getNombreTipo();

    String getUnidadMedida();

    BigDecimal getPromedio();

    BigDecimal getMinimo();

    BigDecimal getMaximo();

    Long getCantidad();
}
