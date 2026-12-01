package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.LecturaPunto;
import com.utp.AgroPiuraIoT.model.dto.ResumenVariable;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.util.excel.HistoricoExcelExporter;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Histórico de lecturas por cultivo y rango de fechas, con cálculo de tendencias
 * semanales (D2), carga unificada sin doble consulta (D3) y exportación a Excel (RF-08).
 */
@Service
public class HistoricoService {

    /** Límites usados cuando solo se indica un extremo del rango (seguros para PostgreSQL). */
    private static final LocalDateTime INICIO_SIN_LIMITE = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final LocalDateTime FIN_SIN_LIMITE = LocalDateTime.of(9999, 12, 31, 23, 59, 59);

    /** Variación porcentual mínima para clasificar una tendencia como SUBE o BAJA (±2 %). */
    public static final BigDecimal UMBRAL_TENDENCIA_PORCENTAJE = new BigDecimal("2.0");
    private static final BigDecimal CIEN = new BigDecimal("100");

    private final LecturaRepository lecturas;
    private final UmbralRepository umbrales;

    public HistoricoService(LecturaRepository lecturas, UmbralRepository umbrales) {
        this.lecturas = lecturas;
        this.umbrales = umbrales;
    }

    /**
     * Devuelve las lecturas del cultivo dentro del rango indicado. Cada extremo
     * es opcional: sin ninguno se devuelve todo el histórico registrado.
     *
     * @throws ReglaNegocioException si {@code desde} es posterior a {@code hasta}
     */
    @Transactional(readOnly = true)
    public List<Lectura> consultar(Integer idCultivo, LocalDate desde, LocalDate hasta) {
        if (desde == null && hasta == null) {
            return lecturas.buscarPorCultivo(idCultivo);
        }
        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new ReglaNegocioException("La fecha 'desde' no puede ser posterior a 'hasta'");
        }
        return lecturas.buscarPorCultivoYRango(
                idCultivo,
                desde == null ? INICIO_SIN_LIMITE : desde.atStartOfDay(),
                hasta == null ? FIN_SIN_LIMITE : hasta.atTime(LocalTime.MAX));
    }

    @Transactional(readOnly = true)
    public List<Umbral> umbralesDelCultivo(Integer idCultivo) {
        return umbrales.findByCultivoIdCultivo(idCultivo);
    }

    @Transactional(readOnly = true)
    public byte[] exportarExcel(Integer idCultivo, LocalDate desde, LocalDate hasta)
            throws IOException {
        List<Lectura> datos = consultar(idCultivo, desde, hasta);
        return HistoricoExcelExporter.exportar(datos, umbralesDelCultivo(idCultivo));
    }

    /**
     * Carga en una sola consulta de lecturas y umbrales tanto los puntos de la serie
     * como el resumen estadístico con tendencia semanal por variable (D2/D3).
     */
    @Transactional(readOnly = true)
    public VistaHistorico cargarVista(Integer idCultivo, LocalDate desde, LocalDate hasta) {
        return cargarVista(idCultivo, desde, hasta, LocalDateTime.now());
    }

    /** Sobrecarga con instante explícito para pruebas unitarias deterministas. */
    @Transactional(readOnly = true)
    public VistaHistorico cargarVista(Integer idCultivo, LocalDate desde, LocalDate hasta,
                                      LocalDateTime ahora) {
        List<Lectura> datos = consultar(idCultivo, desde, hasta);
        List<Umbral> umbralesCultivo = umbralesDelCultivo(idCultivo);
        Map<Integer, Umbral> umbralesPorTipo = mapearUmbrales(umbralesCultivo);

        List<LecturaPunto> puntos = datos.stream()
                .map(l -> toPunto(l, umbralesPorTipo))
                .toList();
        List<ResumenVariable> resumen = construirResumen(
                idCultivo, desde, hasta, datos, umbralesPorTipo, ahora);

        return new VistaHistorico(puntos, resumen, datos, umbralesCultivo);
    }

    /** Puntos listos para el gráfico del dashboard histórico. */
    @Transactional(readOnly = true)
    public List<LecturaPunto> puntos(Integer idCultivo, LocalDate desde, LocalDate hasta) {
        Map<Integer, Umbral> umbralesPorTipo = mapearUmbrales(umbralesDelCultivo(idCultivo));
        return consultar(idCultivo, desde, hasta).stream()
                .map(l -> toPunto(l, umbralesPorTipo))
                .toList();
    }

    /** Resumen estadístico por variable con tendencia respecto a los 7 días anteriores (D2). */
    @Transactional(readOnly = true)
    public List<ResumenVariable> resumen(Integer idCultivo, LocalDate desde, LocalDate hasta) {
        return resumen(idCultivo, desde, hasta, LocalDateTime.now());
    }

    /** Sobrecarga con instante explícito para pruebas unitarias deterministas. */
    @Transactional(readOnly = true)
    public List<ResumenVariable> resumen(Integer idCultivo, LocalDate desde, LocalDate hasta,
                                         LocalDateTime ahora) {
        List<Lectura> datos = consultar(idCultivo, desde, hasta);
        Map<Integer, Umbral> umbralesPorTipo = mapearUmbrales(umbralesDelCultivo(idCultivo));
        return construirResumen(idCultivo, desde, hasta, datos, umbralesPorTipo, ahora);
    }

    /**
     * Clasifica la variación porcentual del promedio actual frente al promedio de referencia
     * de los 7 días previos en {@code SUBE} (> +2 %), {@code BAJA} (< -2 %), {@code ESTABLE}
     * o {@code SIN_REFERENCIA}.
     */
    public static ResultadoTendencia calcularTendencia(BigDecimal promedioActual,
                                                       BigDecimal promedioAnterior) {
        if (promedioActual == null || promedioAnterior == null) {
            return new ResultadoTendencia(ResumenVariable.TENDENCIA_SIN_REFERENCIA, null);
        }
        if (promedioAnterior.compareTo(BigDecimal.ZERO) == 0) {
            int cmp = promedioActual.compareTo(BigDecimal.ZERO);
            if (cmp > 0) {
                return new ResultadoTendencia(ResumenVariable.TENDENCIA_SUBE, null);
            }
            if (cmp < 0) {
                return new ResultadoTendencia(ResumenVariable.TENDENCIA_BAJA, null);
            }
            return new ResultadoTendencia(ResumenVariable.TENDENCIA_ESTABLE,
                    BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP));
        }
        BigDecimal delta = promedioActual.subtract(promedioAnterior)
                .multiply(CIEN)
                .divide(promedioAnterior.abs(), 1, RoundingMode.HALF_UP);
        if (delta.compareTo(UMBRAL_TENDENCIA_PORCENTAJE) > 0) {
            return new ResultadoTendencia(ResumenVariable.TENDENCIA_SUBE, delta);
        }
        if (delta.compareTo(UMBRAL_TENDENCIA_PORCENTAJE.negate()) < 0) {
            return new ResultadoTendencia(ResumenVariable.TENDENCIA_BAJA, delta);
        }
        return new ResultadoTendencia(ResumenVariable.TENDENCIA_ESTABLE, delta);
    }

    private List<ResumenVariable> construirResumen(Integer idCultivo,
                                                   LocalDate desde,
                                                   LocalDate hasta,
                                                   List<Lectura> datos,
                                                   Map<Integer, Umbral> umbralesPorTipo,
                                                   LocalDateTime ahora) {
        if (datos.isEmpty()) {
            return List.of();
        }

        // Si se indicó fecha 'desde', consultamos una sola vez la ventana de 7 días previa a 'desde'.
        // Si 'desde' es nula, 'datos' ya contiene todo el histórico hasta 'hasta'/ahora y se
        // particiona en memoria en últimos 7 días vs los 7 días inmediatamente anteriores.
        Map<Integer, BigDecimal> promediosPreviosDesde = null;
        if (desde != null) {
            LocalDateTime refInicio = desde.minusDays(7).atStartOfDay();
            LocalDateTime refFin = desde.minusDays(1).atTime(LocalTime.MAX);
            List<Lectura> previas = lecturas.buscarPorCultivoYRango(idCultivo, refInicio, refFin);
            promediosPreviosDesde = promediosPorTipo(previas);
        }

        final Map<Integer, BigDecimal> mapaPrevios = promediosPreviosDesde;
        final LocalDateTime finVentanaActual = hasta != null ? hasta.atTime(LocalTime.MAX) : ahora;
        final LocalDateTime inicioVentanaActual = hasta != null
                ? hasta.minusDays(6).atStartOfDay()
                : ahora.minusDays(7);
        final LocalDateTime inicioVentanaPrevia = hasta != null
                ? hasta.minusDays(13).atStartOfDay()
                : ahora.minusDays(14);
        final LocalDateTime finVentanaPrevia = hasta != null
                ? hasta.minusDays(7).atTime(LocalTime.MAX)
                : ahora.minusDays(7).minusNanos(1);

        return datos.stream()
                .collect(Collectors.groupingBy(
                        l -> l.getSensor().getTipoSensor().getIdTipoSensor()))
                .values().stream()
                .map(lecturasTipo -> {
                    TipoSensor tipo = lecturasTipo.get(0).getSensor().getTipoSensor();

                    List<BigDecimal> valores = lecturasTipo.stream()
                            .map(Lectura::getValor)
                            .filter(Objects::nonNull)
                            .toList();

                    BigDecimal minimo = valores.stream()
                            .min(Comparator.naturalOrder())
                            .orElse(null);

                    BigDecimal maximo = valores.stream()
                            .max(Comparator.naturalOrder())
                            .orElse(null);

                    BigDecimal promedio = calcularPromedio(valores);

                    Umbral umbral = umbralesPorTipo.get(tipo.getIdTipoSensor());
                    long fuera = lecturasTipo.stream()
                            .filter(l -> l.estaFueraDeRango(umbral))
                            .count();

                    ResultadoTendencia resultadoTendencia;
                    if (mapaPrevios != null) {
                        BigDecimal promedioAnterior = mapaPrevios.get(tipo.getIdTipoSensor());
                        resultadoTendencia = calcularTendencia(promedio, promedioAnterior);
                    } else {
                        BigDecimal promedioVentanaActual = promedioEnRango(
                                lecturasTipo, inicioVentanaActual, finVentanaActual);
                        BigDecimal promedioVentanaPrevia = promedioEnRango(
                                lecturasTipo, inicioVentanaPrevia, finVentanaPrevia);
                        resultadoTendencia = calcularTendencia(promedioVentanaActual, promedioVentanaPrevia);
                    }

                    return new ResumenVariable(
                            tipo.getNombreTipo(),
                            tipo.getUnidadMedida(),
                            minimo,
                            maximo,
                            promedio,
                            valores.size(),
                            fuera,
                            resultadoTendencia.tendencia(),
                            resultadoTendencia.deltaPorcentaje());
                })
                .sorted(Comparator.comparing(ResumenVariable::variable))
                .toList();
    }

    private static Map<Integer, BigDecimal> promediosPorTipo(List<Lectura> lista) {
        Map<Integer, BigDecimal> resultado = new HashMap<>();
        if (lista == null || lista.isEmpty()) {
            return resultado;
        }
        Map<Integer, List<BigDecimal>> valoresPorTipo = lista.stream()
                .filter(l -> l.getValor() != null
                        && l.getSensor() != null
                        && l.getSensor().getTipoSensor() != null
                        && l.getSensor().getTipoSensor().getIdTipoSensor() != null)
                .collect(Collectors.groupingBy(
                        l -> l.getSensor().getTipoSensor().getIdTipoSensor(),
                        Collectors.mapping(Lectura::getValor, Collectors.toList())));
        valoresPorTipo.forEach((idTipo, valores) -> resultado.put(idTipo, calcularPromedio(valores)));
        return resultado;
    }

    private static BigDecimal promedioEnRango(List<Lectura> lecturasTipo,
                                              LocalDateTime inicio,
                                              LocalDateTime fin) {
        List<BigDecimal> valores = lecturasTipo.stream()
                .filter(l -> l.getValor() != null && l.getFechaHora() != null
                        && !l.getFechaHora().isBefore(inicio)
                        && !l.getFechaHora().isAfter(fin))
                .map(Lectura::getValor)
                .toList();
        return calcularPromedio(valores);
    }

    private static BigDecimal calcularPromedio(List<BigDecimal> valores) {
        if (valores.isEmpty()) {
            return null;
        }
        return valores.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(valores.size()), 2, RoundingMode.HALF_UP);
    }

    private static Map<Integer, Umbral> mapearUmbrales(List<Umbral> umbralesCultivo) {
        Map<Integer, Umbral> mapa = new HashMap<>();
        if (umbralesCultivo == null) {
            return mapa;
        }
        for (Umbral u : umbralesCultivo) {
            if (u.getTipoSensor() != null && u.getTipoSensor().getIdTipoSensor() != null) {
                mapa.put(u.getTipoSensor().getIdTipoSensor(), u);
            }
        }
        return mapa;
    }

    private static LecturaPunto toPunto(Lectura l, Map<Integer, Umbral> umbralesPorTipo) {
        TipoSensor tipo = l.getSensor().getTipoSensor();
        Umbral umbral = umbralesPorTipo.get(tipo.getIdTipoSensor());

        return new LecturaPunto(
                HistoricoExcelExporter.FORMATO.format(l.getFechaHora()),
                tipo.obtenerNombre(),
                l.getValor().doubleValue(),
                tipo.getUnidadMedida(),
                l.estaFueraDeRango(umbral));
    }

    /** Resultado compuesto de la consulta del histórico (evita doble consulta en la vista, D3). */
    public record VistaHistorico(
            List<LecturaPunto> puntos,
            List<ResumenVariable> resumen,
            List<Lectura> lecturas,
            List<Umbral> umbrales) {
    }

    /** Resultado del cálculo de tendencia porcentual respecto a la semana previa. */
    public record ResultadoTendencia(String tendencia, BigDecimal deltaPorcentaje) {
    }
}
