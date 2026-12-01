package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.model.dto.ResumenVariable;
import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.util.excel.ReporteCultivoExcelExporter;
import com.utp.AgroPiuraIoT.util.excel.ReporteCultivoExcelExporter.DatosReporteCultivo;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Prueba unitaria pura (sin BD) del exportador Excel integral de 3 hojas (D2).
 */
class ReporteCultivoExcelExporterTest {

    @Test
    void generaLibroConTresHojasCabecerasYDatosEsperados() throws Exception {
        Cultivo mango = new Cultivo();
        mango.setIdCultivo(1);
        mango.setNombre("Mango Kent - Parcela A");
        mango.setTipoCultivo("mango");
        mango.setUbicacion("Chulucanas");
        mango.setAreaHa(new BigDecimal("4.50"));

        DispositivoIoT nodo7 = new DispositivoIoT();
        nodo7.setIdDispositivo(7);

        TipoSensor humedad = new TipoSensor();
        humedad.setIdTipoSensor(1);
        humedad.setNombreTipo("humedad_suelo");
        humedad.setUnidadMedida("%");

        TipoSensor ph = new TipoSensor();
        ph.setIdTipoSensor(3);
        ph.setNombreTipo("ph_suelo");
        ph.setUnidadMedida("pH");

        Sensor sHum = new Sensor();
        sHum.setIdSensor(11);
        sHum.setDispositivo(nodo7);
        sHum.setTipoSensor(humedad);

        Sensor sPh = new Sensor();
        sPh.setIdSensor(12);
        sPh.setDispositivo(nodo7);
        sPh.setTipoSensor(ph);

        Umbral uHum = new Umbral();
        uHum.setIdUmbral(5);
        uHum.setCultivo(mango);
        uHum.setTipoSensor(humedad);
        uHum.setValorMinimo(new BigDecimal("35.00"));
        uHum.setValorMaximo(new BigDecimal("80.00"));

        Lectura lOk = new Lectura();
        lOk.setSensor(sHum);
        lOk.setValor(new BigDecimal("52.50"));
        lOk.setFechaHora(LocalDateTime.of(2026, 11, 20, 9, 30));

        Lectura lFuera = new Lectura();
        lFuera.setSensor(sHum);
        lFuera.setValor(new BigDecimal("22.00"));
        lFuera.setFechaHora(LocalDateTime.of(2026, 11, 20, 8, 0));

        Lectura lSinUmbral = new Lectura();
        lSinUmbral.setSensor(sPh);
        lSinUmbral.setValor(new BigDecimal("6.80"));
        lSinUmbral.setFechaHora(LocalDateTime.of(2026, 11, 20, 8, 15));

        Alerta alerta = Alerta.abrirEpisodio(lFuera, uHum, Alerta.DIRECCION_BAJO, Alerta.SEVERIDAD_CRITICA);
        alerta.cerrar(LocalDateTime.of(2026, 11, 20, 9, 30));
        alerta.marcarAtendida();

        ResumenVariable resumenHum = new ResumenVariable(
                "humedad_suelo", "%",
                new BigDecimal("22.00"), new BigDecimal("52.50"), new BigDecimal("37.25"),
                2, 1, ResumenVariable.TENDENCIA_SUBE, new BigDecimal("10.0"));

        DatosReporteCultivo datos = new DatosReporteCultivo(
                mango,
                LocalDate.of(2026, 11, 13),
                LocalDate.of(2026, 11, 20),
                LocalDateTime.of(2026, 11, 20, 12, 0),
                new BigDecimal("75.0"),
                new BigDecimal("90.0"),
                "1 h 30 min",
                1, 2, 2,
                new BigDecimal("50.0"),
                List.of(resumenHum),
                List.of(lOk, lFuera, lSinUmbral),
                List.of(uHum),
                List.of(alerta));

        byte[] archivo = ReporteCultivoExcelExporter.exportar(datos);

        try (XSSFWorkbook libro = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertEquals(3, libro.getNumberOfSheets());
            assertEquals(ReporteCultivoExcelExporter.HOJA_RESUMEN, libro.getSheetName(0));
            assertEquals(ReporteCultivoExcelExporter.HOJA_LECTURAS, libro.getSheetName(1));
            assertEquals(ReporteCultivoExcelExporter.HOJA_ALERTAS, libro.getSheetName(2));

            // Hoja 1: Resumen e Indicadores
            Sheet hResumen = libro.getSheet(ReporteCultivoExcelExporter.HOJA_RESUMEN);
            assertNotNull(hResumen);
            assertEquals("Mango Kent - Parcela A", hResumen.getRow(1).getCell(1).getStringCellValue());
            assertEquals(4.5, hResumen.getRow(4).getCell(1).getNumericCellValue());
            assertEquals("2026-11-13 a 2026-11-20", hResumen.getRow(5).getCell(1).getStringCellValue());
            assertEquals(75.0, hResumen.getRow(10).getCell(1).getNumericCellValue());
            assertEquals("1 h 30 min", hResumen.getRow(11).getCell(1).getStringCellValue());
            assertEquals(50.0, hResumen.getRow(12).getCell(1).getNumericCellValue());
            assertArrayEquals(ReporteCultivoExcelExporter.CABECERAS_VARIABLES,
                    filaTexto(hResumen.getRow(15), ReporteCultivoExcelExporter.CABECERAS_VARIABLES.length));
            Row filaVar = hResumen.getRow(16);
            assertEquals("humedad_suelo", filaVar.getCell(0).getStringCellValue());
            assertEquals(37.25, filaVar.getCell(4).getNumericCellValue());
            assertEquals("↑ Sube", filaVar.getCell(7).getStringCellValue());
            assertEquals(10.0, filaVar.getCell(8).getNumericCellValue());

            // Hoja 2: Lecturas
            Sheet hLecturas = libro.getSheet(ReporteCultivoExcelExporter.HOJA_LECTURAS);
            assertArrayEquals(ReporteCultivoExcelExporter.CABECERAS_LECTURAS,
                    filaTexto(hLecturas.getRow(0), ReporteCultivoExcelExporter.CABECERAS_LECTURAS.length));
            assertEquals(3, hLecturas.getLastRowNum());
            assertEquals("2026-11-20 09:30", hLecturas.getRow(1).getCell(0).getStringCellValue());
            assertEquals("Nodo #7", hLecturas.getRow(1).getCell(1).getStringCellValue());
            assertEquals("humedad_suelo", hLecturas.getRow(1).getCell(2).getStringCellValue());
            assertEquals(52.5, hLecturas.getRow(1).getCell(3).getNumericCellValue());
            assertEquals("Dentro de rango", hLecturas.getRow(1).getCell(5).getStringCellValue());
            assertEquals("Fuera de rango", hLecturas.getRow(2).getCell(5).getStringCellValue());
            assertEquals("Sin umbral", hLecturas.getRow(3).getCell(5).getStringCellValue());

            // Hoja 3: Alertas
            Sheet hAlertas = libro.getSheet(ReporteCultivoExcelExporter.HOJA_ALERTAS);
            assertArrayEquals(ReporteCultivoExcelExporter.CABECERAS_ALERTAS,
                    filaTexto(hAlertas.getRow(0), ReporteCultivoExcelExporter.CABECERAS_ALERTAS.length));
            assertEquals(1, hAlertas.getLastRowNum());
            Row rAlerta = hAlertas.getRow(1);
            assertEquals("2026-11-20 08:00", rAlerta.getCell(0).getStringCellValue());
            assertEquals("humedad_suelo", rAlerta.getCell(1).getStringCellValue());
            assertEquals("critica", rAlerta.getCell(2).getStringCellValue());
            assertEquals("bajo", rAlerta.getCell(3).getStringCellValue());
            assertEquals(22.0, rAlerta.getCell(4).getNumericCellValue());
            assertEquals(1.0, rAlerta.getCell(5).getNumericCellValue());
            assertEquals("cerrada", rAlerta.getCell(6).getStringCellValue());
            assertEquals("2026-11-20 09:30", rAlerta.getCell(7).getStringCellValue());
            assertEquals("Sí", rAlerta.getCell(8).getStringCellValue());
        }
    }

    @Test
    void exportaCultivoSinDatosConTresHojasValidas() throws Exception {
        Cultivo vacio = new Cultivo();
        vacio.setIdCultivo(9);
        vacio.setNombre("Arroz - Lote Nuevo");
        vacio.setTipoCultivo("arroz");

        DatosReporteCultivo datos = new DatosReporteCultivo(
                vacio, null, null, LocalDateTime.of(2026, 11, 20, 12, 0),
                null, null, "Sin datos", 0, 0, 0, null,
                List.of(), List.of(), List.of(), List.of());

        byte[] archivo = ReporteCultivoExcelExporter.exportar(datos);

        try (XSSFWorkbook libro = new XSSFWorkbook(new ByteArrayInputStream(archivo))) {
            assertEquals(3, libro.getNumberOfSheets());
            Sheet hResumen = libro.getSheet(ReporteCultivoExcelExporter.HOJA_RESUMEN);
            assertEquals("Todo el histórico", hResumen.getRow(5).getCell(1).getStringCellValue());
            assertEquals("Sin datos", hResumen.getRow(10).getCell(1).getStringCellValue());
            assertEquals("Sin datos", hResumen.getRow(11).getCell(1).getStringCellValue());
            assertEquals("Sin datos", hResumen.getRow(12).getCell(1).getStringCellValue());

            assertEquals(0, libro.getSheet(ReporteCultivoExcelExporter.HOJA_LECTURAS).getLastRowNum());
            assertEquals(0, libro.getSheet(ReporteCultivoExcelExporter.HOJA_ALERTAS).getLastRowNum());
        }
    }

    private static String[] filaTexto(Row fila, int columnas) {
        String[] valores = new String[columnas];
        for (int i = 0; i < columnas; i++) {
            valores[i] = fila.getCell(i).getStringCellValue();
        }
        return valores;
    }
}
