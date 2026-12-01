package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.LecturaPunto;
import com.utp.AgroPiuraIoT.model.dto.ResumenVariable;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.repository.LecturaDiariaProyeccion;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.util.excel.HistoricoExcelExporter;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Histórico de lecturas por cultivo y rango de fechas, con paginación de 50 filas y
 * agregación diaria en BD para rangos largos (D1), cálculo de tendencias semanales (D2),
 * carga unificada sin doble consulta (D3) y exportación a Excel (RF-08).
 */
@Service
public class HistoricoService {

    /** Límites usados cuando solo se indica un extremo del rango (seguros para PostgreSQL). */
    private static final LocalDateTime INICIO_SIN_LIMITE = LocalDateTime.of(1970, 1, 1, 0, 0);
    private static final LocalDateTime FIN_SIN_LIMITE = LocalDateTime.of(9999, 12, 31, 23, 59, 59);

    /** Filas por página de la tabla de lecturas del histórico (D1). */
    public static final int TAMANO_PAGINA = 50;

    /** Umbral por defecto de días a partir del cual la gráfica se agrega por día (D1). */
    public static final long DIAS_AGREGACION_DIARIA_DEFECTO = 14L;

    /** Variación porcentual mínima para clasificar una tendencia como SUBE o BAJA (±2 %). */
    public static final BigDecimal UMBRAL_TENDENCIA_PORCENTAJE = new BigDecimal("2.0");
    private static final BigDecimal CIEN = new BigDecimal("100");

    private final LecturaRepository lecturas;
    private final UmbralRepository umbrales;
    private final long diasAgregacionDiaria;

    @Autowired
    public HistoricoService(
            LecturaRepository lecturas,
            UmbralRepository umbrales,
            @Value("${agro.historico.dias-agregacion-diaria:14}") long diasAgregacionDiaria) {
        this.lecturas = lecturas;
        this.umbrales = umbrales;
        this.diasAgregacionDiaria = diasAgregacionDiaria > 0
                ? diasAgregacionDiaria
                : DIAS_AGREGACION_DIARIA_DEFECTO;
    }

    /** Constructor de compatibilidad (usa el umbral por defecto de 14 días). */
    public HistoricoService(LecturaRepository lecturas, UmbralRepository umbrales) {
        this(lecturas, umbrales, DIAS_AGREGACION_DIARIA_DEFECTO);
    }

    public long getDiasAgregacionDiaria() {
        return diasAgregacionDiaria;
    }

    /**
     * Devuelve las lecturas del cultivo dentro del rango indicado. Cada extremo
     * es opcional: sin ninguno se devuelve todo el histórico registrado.
     *
     * @throws ReglaNegocioException si {@code desde} es posterior a {@code hasta}
     */
    @Transactional(readOnly = true)
    public List<Lectura> consultar(Integer idCultivo, LocalDate desde, LocalDate hasta) {
        validarRango(desde, hasta);
        if (desde == null && hasta == null) {
            return lecturas.buscarPorCultivo(idCultivo);
        }
        return lecturas.buscarPorCultivoYRango(idCultivo, inicio(desde), fin(hasta));
    }

    /**
     * Devuelve una página (tamaño fijo {@link #TAMANO_PAGINA}) de lecturas del cultivo en el
     * rango indicado, ordenadas de la más reciente a la más antigua (D1). La numeración de
     * página es base 0; valores negativos se normalizan a 0 y una página fuera de rango se
     * ajusta a la última página disponible.
     *
     * @throws ReglaNegocioException si {@code desde} es posterior a {@code hasta}
     */
    @Transactional(readOnly = true)
    public Page<LecturaPunto> pagina(Integer idCultivo, LocalDate desde, LocalDate hasta, int pagina) {
        validarRango(desde, hasta);
        Map<Integer, Umbral> umbralesPorTipo = mapearUmbrales(umbralesDelCultivo(idCultivo));
        return cargarPagina(idCultivo, desde, hasta, pagina, umbralesPorTipo);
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
     * Carga la vista del histórico para la primera página (índice 0), aplicando paginación
     * de 50 filas y agregación diaria en BD cuando el rango supera {@code diasAgregacionDiaria}.
     */
    @Transactional(readOnly = true)
    public VistaHistorico cargarVista(Integer idCultivo, LocalDate desde, LocalDate hasta) {
        return cargarVista(idCultivo, desde, hasta, 0, LocalDateTime.now());
    }

    /**
     * Carga la vista del histórico para la página indicada (base 0), conservando los filtros
     * {@code desde} y {@code hasta} y activando agregación diaria en rangos largos (D1/D2/D3).
     */
    @Transactional(readOnly = true)
    public VistaHistorico cargarVista(Integer idCultivo, LocalDate desde, LocalDate hasta, int pagina) {
        return cargarVista(idCultivo, desde, hasta, pagina, LocalDateTime.now());
    }

    /**
     * Sobrecarga con instante explícito para carga completa del rango (usada por
     * {@link ReporteService} para exportaciones integrales y pruebas deterministas D2/D3).
     */
    @Transactional(readOnly = true)
    public VistaHistorico cargarVista(Integer idCultivo, LocalDate desde, LocalDate hasta,
                                      LocalDateTime ahora) {
        List<Lectura> datos = consultar(idCultivo, desde, hasta);
        List<Umbral> umbralesCultivo = umbralesDelCultivo(idCultivo);
        Map<Integer, Umbral> umbralesPorTipo = mapearUmbrales(umbralesCultivo);

        boolean agregacion = superaDiasAgregacion(desde, hasta, ahora)
                || datosSuperanDiasAgregacion(datos);
        List<LecturaPunto> puntos;
        if (agregacion) {
            List<LecturaDiariaProyeccion> diarios = lecturas.buscarAgregadoDiario(
                    idCultivo, inicio(desde), fin(hasta));
            puntos = (diarios != null && !diarios.isEmpty())
                    ? diarios.stream().map(d -> toPuntoDiario(d, umbralesPorTipo)).toList()
                    : datos.stream().map(l -> toPunto(l, umbralesPorTipo)).toList();
        } else {
            puntos = datos.stream()
                    .map(l -> toPunto(l, umbralesPorTipo))
                    .toList();
        }

        List<ResumenVariable> resumen = construirResumen(
                idCultivo, desde, hasta, datos, umbralesPorTipo, ahora);

        return new VistaHistorico(
                puntos, resumen, datos, umbralesCultivo, new PageImpl<>(puntos), agregacion);
    }

    /**
     * Carga paginada y escalable de la vista del histórico con instante explícito (D1/D2/D3).
     * Cuando el rango explícito supera {@code diasAgregacionDiaria}, evita cargar lecturas
     * individuales en Java: la gráfica y el resumen se construyen desde la consulta agregada
     * diaria de PostgreSQL y la tabla desde la consulta paginada de 50 filas.
     */
    @Transactional(readOnly = true)
    public VistaHistorico cargarVista(Integer idCultivo, LocalDate desde, LocalDate hasta,
                                      int pagina, LocalDateTime ahora) {
        validarRango(desde, hasta);
        List<Umbral> umbralesCultivo = umbralesDelCultivo(idCultivo);
        Map<Integer, Umbral> umbralesPorTipo = mapearUmbrales(umbralesCultivo);
        Page<LecturaPunto> paginaLecturas = cargarPagina(
                idCultivo, desde, hasta, pagina, umbralesPorTipo);

        if (superaDiasAgregacion(desde, hasta, ahora)) {
            List<LecturaDiariaProyeccion> diarios = lecturas.buscarAgregadoDiario(
                    idCultivo, inicio(desde), fin(hasta));
            if (diarios == null) {
                diarios = List.of();
            }
            List<LecturaPunto> puntos = diarios.stream()
                    .map(d -> toPuntoDiario(d, umbralesPorTipo))
                    .toList();
            List<ResumenVariable> resumen = construirResumenDesdeDiarios(
                    diarios, umbralesPorTipo, hasta, ahora);
            return new VistaHistorico(
                    puntos, resumen, List.of(), umbralesCultivo, paginaLecturas, true);
        }

        List<Lectura> datos = consultar(idCultivo, desde, hasta);
        List<ResumenVariable> resumen = construirResumen(
                idCultivo, desde, hasta, datos, umbralesPorTipo, ahora);

        if (datosSuperanDiasAgregacion(datos)) {
            List<LecturaDiariaProyeccion> diarios = lecturas.buscarAgregadoDiario(
                    idCultivo, inicio(desde), fin(hasta));
            List<LecturaPunto> puntos = (diarios != null && !diarios.isEmpty())
                    ? diarios.stream().map(d -> toPuntoDiario(d, umbralesPorTipo)).toList()
                    : datos.stream().map(l -> toPunto(l, umbralesPorTipo)).toList();
            return new VistaHistorico(
                    puntos, resumen, datos, umbralesCultivo, paginaLecturas, true);
        }

        List<LecturaPunto> puntos = datos.stream()
                .map(l -> toPunto(l, umbralesPorTipo))
                .toList();
        return new VistaHistorico(
                puntos, resumen, datos, umbralesCultivo, paginaLecturas, false);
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

    private Page<LecturaPunto> cargarPagina(Integer idCultivo,
                                            LocalDate desde,
                                            LocalDate hasta,
                                            int pagina,
                                            Map<Integer, Umbral> umbralesPorTipo) {
        int paginaNormalizada = Math.max(0, pagina);
        Pageable pageable = PageRequest.of(paginaNormalizada, TAMANO_PAGINA);
        Page<Lectura> resultado = consultarPaginaEnBd(idCultivo, desde, hasta, pageable);
        if (resultado == null) {
            return Page.empty(pageable);
        }
        if (resultado.getTotalPages() > 0 && resultado.getNumber() >= resultado.getTotalPages()) {
            Pageable ultima = PageRequest.of(resultado.getTotalPages() - 1, TAMANO_PAGINA);
            Page<Lectura> ajustada = consultarPaginaEnBd(idCultivo, desde, hasta, ultima);
            if (ajustada != null) {
                resultado = ajustada;
            }
        }
        return resultado.map(l -> toPunto(l, umbralesPorTipo));
    }

    private Page<Lectura> consultarPaginaEnBd(Integer idCultivo,
                                              LocalDate desde,
                                              LocalDate hasta,
                                              Pageable pageable) {
        if (desde == null && hasta == null) {
            return lecturas.paginarPorCultivo(idCultivo, pageable);
        }
        return lecturas.paginarPorCultivoYRango(idCultivo, inicio(desde), fin(hasta), pageable);
    }

    boolean superaDiasAgregacion(LocalDate desde, LocalDate hasta, LocalDateTime ahora) {
        if (desde != null && hasta != null) {
            return ChronoUnit.DAYS.between(desde, hasta) > diasAgregacionDiaria;
        }
        if (desde != null) {
            LocalDate referencia = ahora != null ? ahora.toLocalDate() : LocalDate.now();
            return ChronoUnit.DAYS.between(desde, referencia) > diasAgregacionDiaria;
        }
        return false;
    }

    boolean datosSuperanDiasAgregacion(List<Lectura> datos) {
        if (datos == null || datos.size() < 2) {
            return false;
        }
        LocalDate minDia = null;
        LocalDate maxDia = null;
        for (Lectura l : datos) {
            if (l.getFechaHora() == null) {
                continue;
            }
            LocalDate dia = l.getFechaHora().toLocalDate();
            if (minDia == null || dia.isBefore(minDia)) {
                minDia = dia;
            }
            if (maxDia == null || dia.isAfter(maxDia)) {
                maxDia = dia;
            }
        }
        return minDia != null && ChronoUnit.DAYS.between(minDia, maxDia) > diasAgregacionDiaria;
    }

    private static void validarRango(LocalDate desde, LocalDate hasta) {
        if (desde != null && hasta != null && desde.isAfter(hasta)) {
            throw new ReglaNegocioException("La fecha 'desde' no puede ser posterior a 'hasta'");
        }
    }

    private static LocalDateTime inicio(LocalDate desde) {
        return desde == null ? INICIO_SIN_LIMITE : desde.atStartOfDay();
    }

    private static LocalDateTime fin(LocalDate hasta) {
        return hasta == null ? FIN_SIN_LIMITE : hasta.atTime(LocalTime.MAX);
    }

    private List<ResumenVariable> construirResumenDesdeDiarios(
            List<LecturaDiariaProyeccion> diarios,
            Map<Integer, Umbral> umbralesPorTipo,
            LocalDate hasta,
            LocalDateTime ahora) {
        if (diarios == null || diarios.isEmpty()) {
            return List.of();
        }
        LocalDate finReferencia = hasta != null
                ? hasta
                : (ahora != null ? ahora.toLocalDate() : LocalDate.now());
        LocalDate inicioActual = finReferencia.minusDays(6);
        LocalDate inicioPrevia = finReferencia.minusDays(13);
        LocalDate finPrevia = finReferencia.minusDays(7);

        return diarios.stream()
                .filter(d -> d.getIdTipoSensor() != null)
                .collect(Collectors.groupingBy(LecturaDiariaProyeccion::getIdTipoSensor))
                .values().stream()
                .map(filas -> {
                    LecturaDiariaProyeccion primero = filas.get(0);
                    Umbral umbral = umbralesPorTipo.get(primero.getIdTipoSensor());

                    BigDecimal minimo = filas.stream()
                            .map(d -> d.getMinimo() != null ? d.getMinimo() : d.getPromedio())
                            .filter(Objects::nonNull)
                            .min(Comparator.naturalOrder())
                            .orElse(null);

                    BigDecimal maximo = filas.stream()
                            .map(d -> d.getMaximo() != null ? d.getMaximo() : d.getPromedio())
                            .filter(Objects::nonNull)
                            .max(Comparator.naturalOrder())
                            .orElse(null);

                    long total = filas.stream()
                            .mapToLong(d -> d.getCantidad() != null && d.getCantidad() > 0 ? d.getCantidad() : 1L)
                            .sum();

                    BigDecimal promedio = calcularPromedioPonderado(filas);

                    long fuera = filas.stream()
                            .filter(d -> valorFueraDeRango(d.getPromedio(), umbral))
                            .count();

                    BigDecimal promedioActual = calcularPromedioPonderadoEnDias(
                            filas, inicioActual, finReferencia);
                    BigDecimal promedioAnterior = calcularPromedioPonderadoEnDias(
                            filas, inicioPrevia, finPrevia);
                    ResultadoTendencia tendencia = calcularTendencia(promedioActual, promedioAnterior);

                    return new ResumenVariable(
                            primero.getNombreTipo(),
                            primero.getUnidadMedida(),
                            minimo,
                            maximo,
                            promedio,
                            total,
                            fuera,
                            tendencia.tendencia(),
                            tendencia.deltaPorcentaje());
                })
                .sorted(Comparator.comparing(ResumenVariable::variable))
                .toList();
    }

    private static BigDecimal calcularPromedioPonderadoEnDias(List<LecturaDiariaProyeccion> filas,
                                                              LocalDate desde,
                                                              LocalDate hasta) {
        List<LecturaDiariaProyeccion> filtradas = filas.stream()
                .filter(d -> d.getDia() != null
                        && !d.getDia().isBefore(desde)
                        && !d.getDia().isAfter(hasta))
                .toList();
        return calcularPromedioPonderado(filtradas);
    }

    private static BigDecimal calcularPromedioPonderado(List<LecturaDiariaProyeccion> filas) {
        BigDecimal sumaPonderada = BigDecimal.ZERO;
        long totalPeso = 0L;
        for (LecturaDiariaProyeccion d : filas) {
            if (d.getPromedio() == null) {
                continue;
            }
            long peso = d.getCantidad() != null && d.getCantidad() > 0 ? d.getCantidad() : 1L;
            sumaPonderada = sumaPonderada.add(d.getPromedio().multiply(BigDecimal.valueOf(peso)));
            totalPeso += peso;
        }
        if (totalPeso == 0L) {
            return null;
        }
        return sumaPonderada.divide(BigDecimal.valueOf(totalPeso), 2, RoundingMode.HALF_UP);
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

    private static boolean valorFueraDeRango(BigDecimal valor, Umbral umbral) {
        if (umbral == null || valor == null) {
            return false;
        }
        boolean bajoMinimo = umbral.getValorMinimo() != null
                && valor.compareTo(umbral.getValorMinimo()) < 0;
        boolean sobreMaximo = umbral.getValorMaximo() != null
                && valor.compareTo(umbral.getValorMaximo()) > 0;
        return bajoMinimo || sobreMaximo;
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

    private static LecturaPunto toPuntoDiario(LecturaDiariaProyeccion d,
                                              Map<Integer, Umbral> umbralesPorTipo) {
        Umbral umbral = umbralesPorTipo.get(d.getIdTipoSensor());
        BigDecimal promedio = d.getPromedio() != null ? d.getPromedio() : BigDecimal.ZERO;
        return new LecturaPunto(
                d.getDia() != null ? d.getDia().toString() : "",
                d.getNombreTipo(),
                promedio.doubleValue(),
                d.getUnidadMedida(),
                valorFueraDeRango(promedio, umbral),
                d.getMinimo() != null ? d.getMinimo().doubleValue() : null,
                d.getMaximo() != null ? d.getMaximo().doubleValue() : null,
                d.getCantidad());
    }

    /**
     * Resultado compuesto de la consulta del histórico: puntos de gráfica (detallados o
     * agregados por día), resumen con tendencia semanal, lecturas completas (para reportes),
     * umbrales, página actual de la tabla y bandera de agregación diaria (D1/D2/D3).
     */
    public record VistaHistorico(
            List<LecturaPunto> puntos,
            List<ResumenVariable> resumen,
            List<Lectura> lecturas,
            List<Umbral> umbrales,
            Page<LecturaPunto> paginaLecturas,
            boolean agregacionDiaria) {

        /** Constructor de compatibilidad con D2/D3 (sin paginación explícita ni agregación). */
        public VistaHistorico(List<LecturaPunto> puntos,
                              List<ResumenVariable> resumen,
                              List<Lectura> lecturas,
                              List<Umbral> umbrales) {
            this(puntos, resumen, lecturas, umbrales,
                    new PageImpl<>(puntos == null ? List.of() : puntos),
                    false);
        }
    }

    /** Resultado del cálculo de tendencia porcentual respecto a la semana previa. */
    public record ResultadoTendencia(String tendencia, BigDecimal deltaPorcentaje) {
    }
}
