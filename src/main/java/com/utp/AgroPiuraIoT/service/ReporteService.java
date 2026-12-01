package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.repository.AlertaRepository;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.util.excel.ReporteCultivoExcelExporter;
import com.utp.AgroPiuraIoT.util.excel.ReporteCultivoExcelExporter.DatosReporteCultivo;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Orquestación del reporte integral por cultivo en Excel de 3 hojas (D2),
 * con registro de auditoría {@code REPORTE_EXPORTADO}.
 */
@Service
public class ReporteService {

    public static final String ACCION_REPORTE_EXPORTADO = "REPORTE_EXPORTADO";
    public static final String ENTIDAD_CULTIVO = "cultivo";

    private final CultivoService cultivos;
    private final HistoricoService historico;
    private final LecturaRepository lecturas;
    private final AlertaRepository alertas;
    private final NodoService nodos;
    private final AuditoriaService auditoria;

    public ReporteService(CultivoService cultivos,
                          HistoricoService historico,
                          LecturaRepository lecturas,
                          AlertaRepository alertas,
                          NodoService nodos,
                          AuditoriaService auditoria) {
        this.cultivos = cultivos;
        this.historico = historico;
        this.lecturas = lecturas;
        this.alertas = alertas;
        this.nodos = nodos;
        this.auditoria = auditoria;
    }

    /**
     * Genera el libro Excel integral (3 hojas) del cultivo y deja constancia en auditoría.
     */
    @Transactional
    public byte[] generarReporteCultivoExcel(Integer idCultivo,
                                             LocalDate desde,
                                             LocalDate hasta,
                                             String correoUsuario) throws IOException {
        return generarReporteCultivoExcel(idCultivo, desde, hasta, correoUsuario, LocalDateTime.now());
    }

    /** Sobrecarga con instante explícito para pruebas unitarias deterministas. */
    @Transactional
    public byte[] generarReporteCultivoExcel(Integer idCultivo,
                                             LocalDate desde,
                                             LocalDate hasta,
                                             String correoUsuario,
                                             LocalDateTime ahora) throws IOException {
        Cultivo cultivo = cultivos.buscar(idCultivo);
        HistoricoService.VistaHistorico vista = historico.cargarVista(idCultivo, desde, hasta, ahora);

        LocalDateTime hace7Dias = ahora.minusDays(DashboardService.DIAS_VENTANA_KPI);
        List<Lectura> lecturas7d = (desde == null && hasta == null)
                ? vista.lecturas().stream()
                        .filter(l -> l.getFechaHora() != null && !l.getFechaHora().isBefore(hace7Dias))
                        .toList()
                : lecturas.buscarPorCultivoYRango(idCultivo, hace7Dias, ahora);
        BigDecimal porcentajeEnRango7d = DashboardService.calcularPorcentajeEnRango(lecturas7d, vista.umbrales());

        List<Alerta> todasLasAlertas = alertas.findByUmbralCultivoIdCultivoOrderByFechaAlertaDesc(idCultivo);
        BigDecimal tiempoMedioCierreMinutos = DashboardService.calcularTiempoMedioCierreMinutos(todasLasAlertas);
        String tiempoMedioCierreTexto = DashboardService.formatearDuracionMinutos(tiempoMedioCierreMinutos);
        List<Alerta> alertasPeriodo = filtrarAlertasPorRango(todasLasAlertas, desde, hasta);

        int nodosTotal = cultivo.getDispositivos().size();
        int nodosActivos = 0;
        int nodosEnLinea = 0;
        for (DispositivoIoT d : cultivo.getDispositivos()) {
            if (d.estaActivo()) {
                nodosActivos++;
            }
            if (nodos.estaEnLinea(d, ahora)) {
                nodosEnLinea++;
            }
        }
        BigDecimal disponibilidadNodos = DashboardService.calcularPorcentaje(nodosEnLinea, nodosActivos);

        DatosReporteCultivo datos = new DatosReporteCultivo(
                cultivo,
                desde,
                hasta,
                ahora,
                porcentajeEnRango7d,
                tiempoMedioCierreMinutos,
                tiempoMedioCierreTexto,
                nodosEnLinea,
                nodosActivos,
                nodosTotal,
                disponibilidadNodos,
                vista.resumen(),
                vista.lecturas(),
                vista.umbrales(),
                alertasPeriodo);

        byte[] archivo = ReporteCultivoExcelExporter.exportar(datos);

        String detalle = "Reporte integral Excel del cultivo #" + idCultivo
                + (desde != null || hasta != null
                        ? " (periodo " + (desde != null ? desde : "inicio")
                                + " a " + (hasta != null ? hasta : "hoy") + ")"
                        : " (todo el histórico)");
        auditoria.registrarPorCorreo(correoUsuario, ACCION_REPORTE_EXPORTADO, ENTIDAD_CULTIVO, idCultivo, detalle);

        return archivo;
    }

    private static List<Alerta> filtrarAlertasPorRango(List<Alerta> alertas, LocalDate desde, LocalDate hasta) {
        if (desde == null && hasta == null) {
            return alertas;
        }
        LocalDateTime inicio = desde == null ? null : desde.atStartOfDay();
        LocalDateTime fin = hasta == null ? null : hasta.atTime(LocalTime.MAX);
        return alertas.stream()
                .filter(a -> {
                    if (a.getFechaAlerta() == null) {
                        return false;
                    }
                    boolean cumpleInicio = inicio == null || !a.getFechaAlerta().isBefore(inicio);
                    boolean cumpleFin = fin == null || !a.getFechaAlerta().isAfter(fin);
                    return cumpleInicio && cumpleFin;
                })
                .toList();
    }
}
