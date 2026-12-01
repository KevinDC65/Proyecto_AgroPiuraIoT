package com.utp.AgroPiuraIoT.controller;

import com.utp.AgroPiuraIoT.service.ReporteService;
import java.io.IOException;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Descarga del reporte integral por cultivo en formato Excel de 3 hojas (D2).
 */
@Controller
public class ReporteController {

    private final ReporteService reportes;

    public ReporteController(ReporteService reportes) {
        this.reportes = reportes;
    }

    @GetMapping("/cultivos/{idCultivo:\\d+}/reporte.xlsx")
    @PreAuthorize("@permisos.puedeVer(#idCultivo, authentication)")
    public ResponseEntity<byte[]> reporteCultivo(
            @PathVariable Integer idCultivo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            Authentication auth) throws IOException {
        String correo = auth != null ? auth.getName() : null;
        byte[] archivo = reportes.generarReporteCultivoExcel(idCultivo, desde, hasta, correo);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename("reporte-cultivo-" + idCultivo + ".xlsx")
                                .build().toString())
                .contentType(Descargas.EXCEL)
                .body(archivo);
    }
}
