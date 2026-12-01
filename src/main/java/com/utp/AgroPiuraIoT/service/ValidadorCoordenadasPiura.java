package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Valida que las coordenadas geográficas de un cultivo se ubiquen dentro de la
 * región de Piura (D1). Los límites son configurables vía {@code agro.cultivo.piura.*}.
 */
@Component
public class ValidadorCoordenadasPiura {

    public static final BigDecimal LAT_MIN_DEFECTO = new BigDecimal("-6.35");
    public static final BigDecimal LAT_MAX_DEFECTO = new BigDecimal("-4.05");
    public static final BigDecimal LON_MIN_DEFECTO = new BigDecimal("-81.35");
    public static final BigDecimal LON_MAX_DEFECTO = new BigDecimal("-79.20");

    public static final String MENSAJE_PAR_INCOMPLETO = "Indica tanto la latitud como la longitud";

    private final BigDecimal latMin;
    private final BigDecimal latMax;
    private final BigDecimal lonMin;
    private final BigDecimal lonMax;

    @Autowired
    public ValidadorCoordenadasPiura(
            @Value("${agro.cultivo.piura.lat-min:-6.35}") BigDecimal latMin,
            @Value("${agro.cultivo.piura.lat-max:-4.05}") BigDecimal latMax,
            @Value("${agro.cultivo.piura.lon-min:-81.35}") BigDecimal lonMin,
            @Value("${agro.cultivo.piura.lon-max:-79.20}") BigDecimal lonMax) {
        this.latMin = latMin != null ? latMin : LAT_MIN_DEFECTO;
        this.latMax = latMax != null ? latMax : LAT_MAX_DEFECTO;
        this.lonMin = lonMin != null ? lonMin : LON_MIN_DEFECTO;
        this.lonMax = lonMax != null ? lonMax : LON_MAX_DEFECTO;
    }

    /** Constructor por defecto con los límites de la región Piura (útil en pruebas unitarias). */
    public ValidadorCoordenadasPiura() {
        this(LAT_MIN_DEFECTO, LAT_MAX_DEFECTO, LON_MIN_DEFECTO, LON_MAX_DEFECTO);
    }

    /**
     * Valida que las coordenadas sean nulas (opcionales) o formen un par completo
     * dentro de los límites geográficos de la región Piura.
     *
     * @throws ReglaNegocioException si solo se indica una coordenada o si cae fuera de Piura
     */
    public void validar(BigDecimal latitud, BigDecimal longitud) {
        if (latitud == null && longitud == null) {
            return;
        }
        if (latitud == null || longitud == null) {
            throw new ReglaNegocioException(MENSAJE_PAR_INCOMPLETO);
        }
        Map<String, String> errores = erroresPorCampo(latitud, longitud);
        if (!errores.isEmpty()) {
            throw new ReglaNegocioException(String.join(". ", errores.values()));
        }
    }

    /**
     * Devuelve los errores de validación indexados por nombre de campo ({@code "latitud"} y/o
     * {@code "longitud"}), útil para resaltar mensajes bajo cada campo en formularios web.
     */
    public Map<String, String> erroresPorCampo(BigDecimal latitud, BigDecimal longitud) {
        Map<String, String> errores = new LinkedHashMap<>();
        if (latitud == null && longitud == null) {
            return errores;
        }
        if (latitud == null) {
            errores.put("latitud", MENSAJE_PAR_INCOMPLETO);
        } else if (latitud.compareTo(latMin) < 0 || latitud.compareTo(latMax) > 0) {
            errores.put("latitud", "La latitud debe estar dentro de la región de Piura (entre "
                    + latMin.toPlainString() + " y " + latMax.toPlainString() + ")");
        }
        if (longitud == null) {
            errores.put("longitud", MENSAJE_PAR_INCOMPLETO);
        } else if (longitud.compareTo(lonMin) < 0 || longitud.compareTo(lonMax) > 0) {
            errores.put("longitud", "La longitud debe estar dentro de la región de Piura (entre "
                    + lonMin.toPlainString() + " y " + lonMax.toPlainString() + ")");
        }
        return errores;
    }

    public BigDecimal getLatMin() {
        return latMin;
    }

    public BigDecimal getLatMax() {
        return latMax;
    }

    public BigDecimal getLonMin() {
        return lonMin;
    }

    public BigDecimal getLonMax() {
        return lonMax;
    }
}
