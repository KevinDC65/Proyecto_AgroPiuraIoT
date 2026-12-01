package com.utp.AgroPiuraIoT.util.excel;

import com.utp.AgroPiuraIoT.model.dto.ResumenVariable;
import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Exportador del reporte integral por cultivo en formato Excel (.xlsx) con 3 hojas (D2):
 * {@code Resumen e Indicadores}, {@code Lecturas} y {@code Alertas}.
 */
public final class ReporteCultivoExcelExporter {

    public static final DateTimeFormatter FORMATO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public static final String HOJA_RESUMEN = "Resumen e Indicadores";
    public static final String HOJA_LECTURAS = "Lecturas";
    public static final String HOJA_ALERTAS = "Alertas";

    public static final String[] CABECERAS_KPIS = {"Indicador", "Valor", "Detalle"};

    public static final String[] CABECERAS_VARIABLES = {
            "Variable", "Unidad", "Mínimo", "Máximo", "Promedio",
            "Lecturas", "Fuera de rango", "Tendencia", "Variación (%)"
    };

    public static final String[] CABECERAS_LECTURAS = {
            "Fecha y hora", "Nodo", "Variable", "Valor", "Unidad", "Estado"
    };

    public static final String[] CABECERAS_ALERTAS = {
            "Fecha apertura", "Variable", "Severidad", "Dirección", "Valor extremo",
            "Lecturas", "Estado", "Fecha cierre", "Atendida", "Mensaje"
    };

    private ReporteCultivoExcelExporter() {
    }

    public static byte[] exportar(DatosReporteCultivo datos) throws IOException {
        try (Workbook libro = new XSSFWorkbook();
             ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
            CellStyle negrita = crearEstiloNegrita(libro);

            escribirHojaResumen(libro.createSheet(HOJA_RESUMEN), negrita, datos);
            escribirHojaLecturas(libro.createSheet(HOJA_LECTURAS), negrita, datos.lecturas(), datos.umbrales());
            escribirHojaAlertas(libro.createSheet(HOJA_ALERTAS), negrita, datos.alertas());

            libro.write(salida);
            return salida.toByteArray();
        }
    }

    private static void escribirHojaResumen(Sheet hoja, CellStyle negrita, DatosReporteCultivo datos) {
        int fila = 0;

        Row titulo = hoja.createRow(fila++);
        Cell cTitulo = titulo.createCell(0);
        cTitulo.setCellValue("Reporte integral del cultivo");
        cTitulo.setCellStyle(negrita);

        Cultivo cultivo = datos.cultivo();
        fila = agregarPar(hoja, fila, negrita, "Cultivo", cultivo == null ? "" : texto(cultivo.getNombre()));
        fila = agregarPar(hoja, fila, negrita, "Tipo de cultivo", cultivo == null ? "" : texto(cultivo.getTipoCultivo()));
        fila = agregarPar(hoja, fila, negrita, "Ubicación", cultivo == null ? "" : texto(cultivo.getUbicacion()));

        Row rArea = hoja.createRow(fila++);
        Cell lblArea = rArea.createCell(0);
        lblArea.setCellValue("Área (ha)");
        lblArea.setCellStyle(negrita);
        if (cultivo != null && cultivo.getAreaHa() != null) {
            rArea.createCell(1).setCellValue(cultivo.getAreaHa().doubleValue());
        } else {
            rArea.createCell(1).setCellValue("");
        }

        fila = agregarPar(hoja, fila, negrita, "Periodo consultado", textoPeriodo(datos.desde(), datos.hasta()));
        fila = agregarPar(hoja, fila, negrita, "Generado el",
                datos.generadoEn() == null ? "" : FORMATO.format(datos.generadoEn()));

        fila++; // Fila en blanco

        Row secKpis = hoja.createRow(fila++);
        Cell cSecKpis = secKpis.createCell(0);
        cSecKpis.setCellValue("Indicadores de gestión (KPIs)");
        cSecKpis.setCellStyle(negrita);

        escribirCabeceras(hoja.createRow(fila++), negrita, CABECERAS_KPIS);

        Row rEnRango = hoja.createRow(fila++);
        rEnRango.createCell(0).setCellValue("% de lecturas dentro de rango (7 días)");
        if (datos.porcentajeEnRango7d() != null) {
            rEnRango.createCell(1).setCellValue(datos.porcentajeEnRango7d().doubleValue());
        } else {
            rEnRango.createCell(1).setCellValue("Sin datos");
        }
        rEnRango.createCell(2).setCellValue("Calculado sobre lecturas con umbral configurado");

        Row rTiempoCierre = hoja.createRow(fila++);
        rTiempoCierre.createCell(0).setCellValue("Tiempo medio de cierre de alertas");
        rTiempoCierre.createCell(1).setCellValue(
                datos.tiempoMedioCierreTexto() == null ? "Sin datos" : datos.tiempoMedioCierreTexto());
        rTiempoCierre.createCell(2).setCellValue(
                datos.tiempoMedioCierreMinutos() != null
                        ? datos.tiempoMedioCierreMinutos() + " min promedio en episodios cerrados"
                        : "Sin episodios cerrados");

        Row rDisp = hoja.createRow(fila++);
        rDisp.createCell(0).setCellValue("Disponibilidad de nodos (%)");
        if (datos.disponibilidadNodos() != null) {
            rDisp.createCell(1).setCellValue(datos.disponibilidadNodos().doubleValue());
        } else {
            rDisp.createCell(1).setCellValue("Sin datos");
        }
        rDisp.createCell(2).setCellValue(
                datos.nodosEnLinea() + " de " + datos.nodosActivos() + " nodos activos en línea"
                        + " (total asignados: " + datos.nodosTotal() + ")");

        fila++; // Fila en blanco

        Row secVars = hoja.createRow(fila++);
        Cell cSecVars = secVars.createCell(0);
        cSecVars.setCellValue("Resumen estadístico por variable");
        cSecVars.setCellStyle(negrita);

        escribirCabeceras(hoja.createRow(fila++), negrita, CABECERAS_VARIABLES);

        List<ResumenVariable> variables = datos.resumenVariables() == null ? List.of() : datos.resumenVariables();
        for (ResumenVariable r : variables) {
            Row row = hoja.createRow(fila++);
            row.createCell(0).setCellValue(texto(r.variable()));
            row.createCell(1).setCellValue(texto(r.unidad()));
            escribirDecimal(row.createCell(2), r.minimo());
            escribirDecimal(row.createCell(3), r.maximo());
            escribirDecimal(row.createCell(4), r.promedio());
            row.createCell(5).setCellValue(r.total());
            row.createCell(6).setCellValue(r.fueraDeRango());
            row.createCell(7).setCellValue(r.etiquetaTendencia());
            escribirDecimal(row.createCell(8), r.deltaPorcentaje());
        }

        for (int i = 0; i < CABECERAS_VARIABLES.length; i++) {
            hoja.autoSizeColumn(i);
        }
    }

    private static void escribirHojaLecturas(Sheet hoja, CellStyle negrita,
                                             List<Lectura> lecturas, List<Umbral> umbrales) {
        escribirCabeceras(hoja.createRow(0), negrita, CABECERAS_LECTURAS);

        Map<Integer, Umbral> umbralesPorTipo = new HashMap<>();
        if (umbrales != null) {
            for (Umbral u : umbrales) {
                if (u.getTipoSensor() != null && u.getTipoSensor().getIdTipoSensor() != null) {
                    umbralesPorTipo.put(u.getTipoSensor().getIdTipoSensor(), u);
                }
            }
        }

        int fila = 1;
        if (lecturas != null) {
            for (Lectura lectura : lecturas) {
                Row r = hoja.createRow(fila++);
                r.createCell(0).setCellValue(
                        lectura.getFechaHora() == null ? "" : FORMATO.format(lectura.getFechaHora()));

                String nodo = "";
                String variable = "";
                String unidad = "";
                Umbral umbral = null;
                if (lectura.getSensor() != null) {
                    if (lectura.getSensor().getDispositivo() != null
                            && lectura.getSensor().getDispositivo().getIdDispositivo() != null) {
                        nodo = "Nodo #" + lectura.getSensor().getDispositivo().getIdDispositivo();
                    }
                    if (lectura.getSensor().getTipoSensor() != null) {
                        variable = texto(lectura.getSensor().getTipoSensor().getNombreTipo());
                        unidad = texto(lectura.getSensor().getTipoSensor().getUnidadMedida());
                        umbral = umbralesPorTipo.get(lectura.getSensor().getTipoSensor().getIdTipoSensor());
                    }
                }

                r.createCell(1).setCellValue(nodo);
                r.createCell(2).setCellValue(variable);
                escribirDecimal(r.createCell(3), lectura.getValor());
                r.createCell(4).setCellValue(unidad);
                String estado = umbral == null
                        ? "Sin umbral"
                        : (lectura.estaFueraDeRango(umbral) ? "Fuera de rango" : "Dentro de rango");
                r.createCell(5).setCellValue(estado);
            }
        }

        for (int i = 0; i < CABECERAS_LECTURAS.length; i++) {
            hoja.autoSizeColumn(i);
        }
        hoja.createFreezePane(0, 1);
    }

    private static void escribirHojaAlertas(Sheet hoja, CellStyle negrita, List<Alerta> alertas) {
        escribirCabeceras(hoja.createRow(0), negrita, CABECERAS_ALERTAS);

        int fila = 1;
        if (alertas != null) {
            for (Alerta alerta : alertas) {
                Row r = hoja.createRow(fila++);
                r.createCell(0).setCellValue(
                        alerta.getFechaAlerta() == null ? "" : FORMATO.format(alerta.getFechaAlerta()));

                String variable = "";
                if (alerta.getUmbral() != null && alerta.getUmbral().getTipoSensor() != null) {
                    variable = texto(alerta.getUmbral().getTipoSensor().getNombreTipo());
                }
                r.createCell(1).setCellValue(variable);
                r.createCell(2).setCellValue(texto(alerta.getSeveridad()));
                r.createCell(3).setCellValue(texto(alerta.getDireccion()));
                escribirDecimal(r.createCell(4), alerta.getValorExtremo());
                r.createCell(5).setCellValue(alerta.getCantidadLecturas());
                r.createCell(6).setCellValue(texto(alerta.getEstado()));
                r.createCell(7).setCellValue(
                        alerta.getFechaCierre() == null ? "" : FORMATO.format(alerta.getFechaCierre()));
                r.createCell(8).setCellValue(alerta.isAtendida() ? "Sí" : "No");
                r.createCell(9).setCellValue(texto(alerta.getMensaje()));
            }
        }

        for (int i = 0; i < CABECERAS_ALERTAS.length; i++) {
            hoja.autoSizeColumn(i);
        }
        hoja.createFreezePane(0, 1);
    }

    private static CellStyle crearEstiloNegrita(Workbook libro) {
        CellStyle negrita = libro.createCellStyle();
        Font fuente = libro.createFont();
        fuente.setBold(true);
        negrita.setFont(fuente);
        return negrita;
    }

    private static void escribirCabeceras(Row fila, CellStyle negrita, String[] cabeceras) {
        for (int i = 0; i < cabeceras.length; i++) {
            Cell celda = fila.createCell(i);
            celda.setCellValue(cabeceras[i]);
            celda.setCellStyle(negrita);
        }
    }

    private static int agregarPar(Sheet hoja, int fila, CellStyle negrita, String etiqueta, String valor) {
        Row r = hoja.createRow(fila);
        Cell c0 = r.createCell(0);
        c0.setCellValue(etiqueta);
        c0.setCellStyle(negrita);
        r.createCell(1).setCellValue(valor);
        return fila + 1;
    }

    private static void escribirDecimal(Cell celda, BigDecimal valor) {
        if (valor == null) {
            celda.setCellValue("");
        } else {
            celda.setCellValue(valor.doubleValue());
        }
    }

    private static String textoPeriodo(LocalDate desde, LocalDate hasta) {
        if (desde == null && hasta == null) {
            return "Todo el histórico";
        }
        if (desde != null && hasta != null) {
            return desde + " a " + hasta;
        }
        if (desde != null) {
            return "Desde " + desde;
        }
        return "Hasta " + hasta;
    }

    private static String texto(String valor) {
        return valor == null ? "" : valor;
    }

    /** Conjunto consolidado de datos de cultivo, KPIs, lecturas y alertas para el libro de 3 hojas. */
    public record DatosReporteCultivo(
            Cultivo cultivo,
            LocalDate desde,
            LocalDate hasta,
            LocalDateTime generadoEn,
            BigDecimal porcentajeEnRango7d,
            BigDecimal tiempoMedioCierreMinutos,
            String tiempoMedioCierreTexto,
            int nodosEnLinea,
            int nodosActivos,
            int nodosTotal,
            BigDecimal disponibilidadNodos,
            List<ResumenVariable> resumenVariables,
            List<Lectura> lecturas,
            List<Umbral> umbrales,
            List<Alerta> alertas) {
    }
}
