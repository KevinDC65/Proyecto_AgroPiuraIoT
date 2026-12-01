package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.model.dto.DashboardResumen;
import com.utp.AgroPiuraIoT.model.dto.DashboardResumen.CultivoEstado;
import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.repository.AlertaRepository;
import com.utp.AgroPiuraIoT.repository.CultivoRepository;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resumen del dashboard y del mapa (RF-04, B1, A2, D2, D3), limitado a los cultivos
 * del usuario y optimizado con consultas por lote para evitar el patrón N+1.
 */
@Service
public class DashboardService {

    static final String HUMEDAD_SUELO = "humedad_suelo";
    static final String TEMPERATURA_AMBIENTE = "temperatura_ambiente";
    static final int DIAS_VENTANA_KPI = 7;

    private final CultivoRepository cultivos;
    private final LecturaRepository lecturas;
    private final AlertaRepository alertas;
    private final UmbralRepository umbrales;
    private final NodoService nodos;

    public DashboardService(CultivoRepository cultivos,
                            LecturaRepository lecturas,
                            AlertaRepository alertas,
                            UmbralRepository umbrales,
                            NodoService nodos) {
        this.cultivos = cultivos;
        this.lecturas = lecturas;
        this.alertas = alertas;
        this.umbrales = umbrales;
        this.nodos = nodos;
    }

    @Transactional(readOnly = true)
    public DashboardResumen resumen(String correo) {
        return resumen(correo, LocalDateTime.now());
    }

    /** Sobrecarga con instante explícito para cálculos deterministas en pruebas unitarias. */
    @Transactional(readOnly = true)
    public DashboardResumen resumen(String correo, LocalDateTime ahora) {
        List<Cultivo> visibles = cultivos.buscarPorUsuario(correo);
        if (visibles.isEmpty()) {
            return new DashboardResumen(
                    0, 0, null, null, "Sin datos", 0, 0, 0,
                    null, null, "Sin datos", null, List.of());
        }

        List<Integer> idsCultivos = visibles.stream()
                .map(Cultivo::getIdCultivo)
                .toList();
        Set<Integer> idsDispositivos = new HashSet<>();
        for (Cultivo cultivo : visibles) {
            for (DispositivoIoT d : cultivo.getDispositivos()) {
                if (d.getIdDispositivo() != null) {
                    idsDispositivos.add(d.getIdDispositivo());
                }
            }
        }

        // Consultas por lote (D3): número fijo de viajes a la BD independiente de N cultivos/sensores.
        Map<Integer, Long> alertasAbiertasPorCultivo = agruparConteoAlertas(
                alertas.contarPorCultivosYEstado(idsCultivos, Alerta.ESTADO_ABIERTA));
        List<Alerta> alertasCerradas = alertas.buscarCerradasPorCultivos(idsCultivos);
        Map<Integer, Map<Integer, Umbral>> umbralesPorCultivo = agruparUmbralesPorCultivo(
                umbrales.findByCultivoIdCultivoIn(idsCultivos));

        Map<Integer, List<Lectura>> ultimasPorDispositivo = idsDispositivos.isEmpty()
                ? Map.of()
                : agruparLecturasPorDispositivo(lecturas.buscarUltimasPorDispositivos(idsDispositivos));
        Map<Integer, List<Lectura>> lecturas7dPorDispositivo = idsDispositivos.isEmpty()
                ? Map.of()
                : agruparLecturasPorDispositivo(
                        lecturas.buscarPorDispositivosDesde(idsDispositivos, ahora.minusDays(DIAS_VENTANA_KPI)));

        List<CultivoEstado> estados = new ArrayList<>();
        List<BigDecimal> humedades = new ArrayList<>();
        List<BigDecimal> temperaturas = new ArrayList<>();
        LocalDateTime ultimaFecha = null;

        Set<Integer> nodosUnicos = new HashSet<>();
        Set<Integer> nodosUnicosActivos = new HashSet<>();
        Set<Integer> nodosUnicosEnLinea = new HashSet<>();
        long dentroDeRangoGlobal = 0L;
        long totalConUmbralGlobal = 0L;

        for (Cultivo cultivo : visibles) {
            UltimasLecturas ultimas = ultimasLecturas(cultivo, ultimasPorDispositivo);
            if (ultimas.humedad() != null) {
                humedades.add(ultimas.humedad().getValor());
            }
            if (ultimas.temperatura() != null) {
                temperaturas.add(ultimas.temperatura().getValor());
            }

            String estado = "SIN_DATOS";
            if (ultimas.humedad() != null || ultimas.temperatura() != null) {
                boolean conAlertas = alertasAbiertasPorCultivo.getOrDefault(cultivo.getIdCultivo(), 0L) > 0L;
                estado = conAlertas ? "ALERTA" : "NORMAL";
            }

            int totalCultivo = cultivo.getDispositivos().size();
            int enLineaCultivo = 0;
            int activosCultivo = 0;
            for (DispositivoIoT d : cultivo.getDispositivos()) {
                nodosUnicos.add(d.getIdDispositivo());
                if (d.estaActivo()) {
                    activosCultivo++;
                    nodosUnicosActivos.add(d.getIdDispositivo());
                }
                if (nodos.estaEnLinea(d, ahora)) {
                    enLineaCultivo++;
                    nodosUnicosEnLinea.add(d.getIdDispositivo());
                }
            }

            String estadoConexion;
            if (totalCultivo == 0) {
                estadoConexion = "SIN_NODOS";
            } else if (activosCultivo == 0) {
                estadoConexion = DispositivoIoT.CONEXION_INACTIVO;
            } else if (enLineaCultivo > 0) {
                estadoConexion = DispositivoIoT.CONEXION_EN_LINEA;
            } else {
                estadoConexion = DispositivoIoT.CONEXION_SIN_CONEXION;
            }

            ConteoRango rangoCultivo = contarLecturasEnRango(
                    cultivo,
                    lecturas7dPorDispositivo,
                    umbralesPorCultivo.getOrDefault(cultivo.getIdCultivo(), Map.of()));
            dentroDeRangoGlobal += rangoCultivo.dentroDeRango();
            totalConUmbralGlobal += rangoCultivo.totalConUmbral();

            estados.add(new CultivoEstado(
                    cultivo.getIdCultivo(),
                    cultivo.getNombre(),
                    ultimas.humedad() == null ? null : ultimas.humedad().getValor(),
                    ultimas.temperatura() == null ? null : ultimas.temperatura().getValor(),
                    estado,
                    cultivo.getLatitud(),
                    cultivo.getLongitud(),
                    estadoConexion,
                    enLineaCultivo,
                    totalCultivo,
                    activosCultivo,
                    calcularPorcentaje(rangoCultivo.dentroDeRango(), rangoCultivo.totalConUmbral()),
                    calcularPorcentaje(enLineaCultivo, activosCultivo)));

            if (ultimas.fecha() != null && (ultimaFecha == null || ultimas.fecha().isAfter(ultimaFecha))) {
                ultimaFecha = ultimas.fecha();
            }
        }

        long totalAlertasAbiertas = alertasAbiertasPorCultivo.values().stream()
                .mapToLong(Long::longValue)
                .sum();
        BigDecimal porcentajeEnRangoGlobal = calcularPorcentaje(dentroDeRangoGlobal, totalConUmbralGlobal);
        BigDecimal tiempoMedioCierreMinutos = calcularTiempoMedioCierreMinutos(alertasCerradas);
        String tiempoMedioCierreTexto = formatearDuracionMinutos(tiempoMedioCierreMinutos);
        BigDecimal disponibilidadGlobal = calcularPorcentaje(nodosUnicosEnLinea.size(), nodosUnicosActivos.size());

        return new DashboardResumen(
                visibles.size(),
                totalAlertasAbiertas,
                promedio(humedades),
                promedio(temperaturas),
                textoSincronizacion(ultimaFecha, ahora),
                nodosUnicosEnLinea.size(),
                nodosUnicos.size(),
                nodosUnicosActivos.size(),
                porcentajeEnRangoGlobal,
                tiempoMedioCierreMinutos,
                tiempoMedioCierreTexto,
                disponibilidadGlobal,
                estados);
    }

    /**
     * Calcula el porcentaje de lecturas dentro de rango sobre las lecturas que tienen
     * un umbral configurado ({@code dentroDeRango / totalConUmbral * 100}, escala 1 decimal).
     *
     * @return porcentaje entre 0.0 y 100.0, o {@code null} si {@code totalConUmbral <= 0}
     */
    public static BigDecimal calcularPorcentaje(long numerador, long denominador) {
        if (denominador <= 0L) {
            return null;
        }
        return BigDecimal.valueOf(numerador * 100L)
                .divide(BigDecimal.valueOf(denominador), 1, RoundingMode.HALF_UP);
    }

    /**
     * Calcula el % de lecturas dentro de rango para un conjunto de lecturas y umbrales por variable.
     * Solo se evalúan las lecturas cuya variable tiene umbral configurado.
     */
    public static BigDecimal calcularPorcentajeEnRango(Collection<Lectura> lecturasCultivo,
                                                       Collection<Umbral> umbralesCultivo) {
        if (lecturasCultivo == null || lecturasCultivo.isEmpty()
                || umbralesCultivo == null || umbralesCultivo.isEmpty()) {
            return null;
        }
        Map<Integer, Umbral> porTipo = new HashMap<>();
        for (Umbral u : umbralesCultivo) {
            if (u.getTipoSensor() != null && u.getTipoSensor().getIdTipoSensor() != null) {
                porTipo.put(u.getTipoSensor().getIdTipoSensor(), u);
            }
        }
        long dentro = 0L;
        long total = 0L;
        for (Lectura lectura : lecturasCultivo) {
            if (lectura == null || lectura.getValor() == null
                    || lectura.getSensor() == null || lectura.getSensor().getTipoSensor() == null) {
                continue;
            }
            Umbral umbral = porTipo.get(lectura.getSensor().getTipoSensor().getIdTipoSensor());
            if (umbral == null) {
                continue;
            }
            total++;
            if (!lectura.estaFueraDeRango(umbral)) {
                dentro++;
            }
        }
        return calcularPorcentaje(dentro, total);
    }

    /**
     * Calcula el tiempo medio de atención/cierre (en minutos, escala 1 decimal) de los episodios
     * resueltos: prioriza {@code fechaAtencion} (B2) si fue registrada y, en su ausencia, usa
     * {@code fechaCierre} para episodios cerrados automáticamente.
     *
     * @return tiempo medio en minutos o {@code null} si no hay episodios con marca de atención/cierre válida
     */
    public static BigDecimal calcularTiempoMedioCierreMinutos(Collection<Alerta> episodios) {
        if (episodios == null || episodios.isEmpty()) {
            return null;
        }
        long totalSegundos = 0L;
        long resueltasValidas = 0L;
        for (Alerta alerta : episodios) {
            if (alerta == null || alerta.getFechaAlerta() == null) {
                continue;
            }
            LocalDateTime fin = alerta.getFechaAtencion() != null
                    ? alerta.getFechaAtencion()
                    : (Alerta.ESTADO_CERRADA.equalsIgnoreCase(alerta.getEstado())
                            ? alerta.getFechaCierre() : null);
            if (fin == null) {
                continue;
            }
            long segundos = Duration.between(alerta.getFechaAlerta(), fin).getSeconds();
            if (segundos < 0L) {
                continue;
            }
            totalSegundos += segundos;
            resueltasValidas++;
        }
        if (resueltasValidas == 0L) {
            return null;
        }
        return BigDecimal.valueOf(totalSegundos)
                .divide(BigDecimal.valueOf(resueltasValidas * 60L), 1, RoundingMode.HALF_UP);
    }

    /** Formatea una duración promedio en minutos a texto legible para el agricultor. */
    public static String formatearDuracionMinutos(BigDecimal minutos) {
        if (minutos == null) {
            return "Sin datos";
        }
        if (minutos.compareTo(BigDecimal.ONE) < 0) {
            return "< 1 min";
        }
        long totalMinutos = minutos.setScale(0, RoundingMode.HALF_UP).longValue();
        if (totalMinutos < 60L) {
            return totalMinutos + " min";
        }
        long horas = totalMinutos / 60L;
        long restoMinutos = totalMinutos % 60L;
        if (horas < 24L) {
            return restoMinutos == 0L ? horas + " h" : horas + " h " + restoMinutos + " min";
        }
        long dias = horas / 24L;
        long restoHoras = horas % 24L;
        return restoHoras == 0L ? dias + " d" : dias + " d " + restoHoras + " h";
    }

    private UltimasLecturas ultimasLecturas(Cultivo cultivo,
                                            Map<Integer, List<Lectura>> ultimasPorDispositivo) {
        Lectura humedad = null;
        Lectura temperatura = null;
        LocalDateTime fecha = null;
        for (DispositivoIoT dispositivo : cultivo.getDispositivos()) {
            List<Lectura> delDispositivo = ultimasPorDispositivo.getOrDefault(
                    dispositivo.getIdDispositivo(), List.of());
            for (Lectura ultima : delDispositivo) {
                if (ultima == null || ultima.getValor() == null || ultima.getFechaHora() == null) {
                    continue;
                }
                if (fecha == null || ultima.getFechaHora().isAfter(fecha)) {
                    fecha = ultima.getFechaHora();
                }
                Sensor sensor = ultima.getSensor();
                String tipo = sensor == null || sensor.getTipoSensor() == null
                        ? ""
                        : sensor.getTipoSensor().getNombreTipo();
                if (HUMEDAD_SUELO.equalsIgnoreCase(tipo) && masReciente(ultima, humedad)) {
                    humedad = ultima;
                } else if (TEMPERATURA_AMBIENTE.equalsIgnoreCase(tipo) && masReciente(ultima, temperatura)) {
                    temperatura = ultima;
                }
            }
        }
        return new UltimasLecturas(humedad, temperatura, fecha);
    }

    private static ConteoRango contarLecturasEnRango(Cultivo cultivo,
                                                     Map<Integer, List<Lectura>> lecturas7dPorDispositivo,
                                                     Map<Integer, Umbral> umbralesCultivo) {
        if (umbralesCultivo.isEmpty()) {
            return new ConteoRango(0L, 0L);
        }
        long dentro = 0L;
        long total = 0L;
        for (DispositivoIoT dispositivo : cultivo.getDispositivos()) {
            List<Lectura> lista = lecturas7dPorDispositivo.getOrDefault(dispositivo.getIdDispositivo(), List.of());
            for (Lectura lectura : lista) {
                if (lectura == null || lectura.getValor() == null
                        || lectura.getSensor() == null || lectura.getSensor().getTipoSensor() == null) {
                    continue;
                }
                Umbral umbral = umbralesCultivo.get(lectura.getSensor().getTipoSensor().getIdTipoSensor());
                if (umbral == null) {
                    continue;
                }
                total++;
                if (!lectura.estaFueraDeRango(umbral)) {
                    dentro++;
                }
            }
        }
        return new ConteoRango(dentro, total);
    }

    private static Map<Integer, Long> agruparConteoAlertas(List<Object[]> filas) {
        Map<Integer, Long> mapa = new HashMap<>();
        if (filas == null) {
            return mapa;
        }
        for (Object[] fila : filas) {
            if (fila != null && fila.length >= 2 && fila[0] instanceof Integer idCultivo
                    && fila[1] instanceof Number cantidad) {
                mapa.put(idCultivo, cantidad.longValue());
            }
        }
        return mapa;
    }

    private static Map<Integer, Map<Integer, Umbral>> agruparUmbralesPorCultivo(List<Umbral> lista) {
        Map<Integer, Map<Integer, Umbral>> mapa = new HashMap<>();
        if (lista == null) {
            return mapa;
        }
        for (Umbral u : lista) {
            if (u.getCultivo() == null || u.getCultivo().getIdCultivo() == null
                    || u.getTipoSensor() == null || u.getTipoSensor().getIdTipoSensor() == null) {
                continue;
            }
            mapa.computeIfAbsent(u.getCultivo().getIdCultivo(), k -> new HashMap<>())
                    .put(u.getTipoSensor().getIdTipoSensor(), u);
        }
        return mapa;
    }

    private static Map<Integer, List<Lectura>> agruparLecturasPorDispositivo(List<Lectura> lista) {
        Map<Integer, List<Lectura>> mapa = new HashMap<>();
        if (lista == null) {
            return mapa;
        }
        for (Lectura l : lista) {
            if (l.getSensor() == null || l.getSensor().getDispositivo() == null
                    || l.getSensor().getDispositivo().getIdDispositivo() == null) {
                continue;
            }
            mapa.computeIfAbsent(l.getSensor().getDispositivo().getIdDispositivo(), k -> new ArrayList<>())
                    .add(l);
        }
        return mapa;
    }

    private static boolean masReciente(Lectura candidata, Lectura actual) {
        return actual == null || candidata.getFechaHora().isAfter(actual.getFechaHora());
    }

    private String textoSincronizacion(LocalDateTime fecha, LocalDateTime ahora) {
        if (fecha == null) {
            return "Sin datos";
        }
        long minutos = Duration.between(fecha, ahora).toMinutes();
        if (minutos < 1) {
            return "hace un momento";
        }
        if (minutos < 60) {
            return "hace " + minutos + " min";
        }
        long horas = minutos / 60;
        if (horas < 24) {
            return "hace " + horas + " h";
        }
        return "hace " + (horas / 24) + " días";
    }

    private BigDecimal promedio(List<BigDecimal> valores) {
        if (valores.isEmpty()) {
            return null;
        }
        BigDecimal suma = valores.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return suma.divide(BigDecimal.valueOf(valores.size()), 2, RoundingMode.HALF_UP);
    }

    private record UltimasLecturas(Lectura humedad, Lectura temperatura, LocalDateTime fecha) {
    }

    private record ConteoRango(long dentroDeRango, long totalConUmbral) {
    }
}
