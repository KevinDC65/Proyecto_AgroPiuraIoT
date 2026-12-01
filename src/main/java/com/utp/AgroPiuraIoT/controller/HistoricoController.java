package com.utp.AgroPiuraIoT.controller;

import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.HistoricoService;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;

/** Histórico de lecturas por cultivo y rango de fechas, paginado y escalable (RF-08 / D1). */
@Controller
public class HistoricoController {

    private final HistoricoService historico;
    private final CultivoService cultivos;

    public HistoricoController(HistoricoService historico, CultivoService cultivos) {
        this.historico = historico;
        this.cultivos = cultivos;
    }

    /** Punto de entrada del menú: abre el histórico del primer cultivo del usuario. */
    @GetMapping("/historico")
    public String inicio(Authentication auth) {
        List<Cultivo> propios = cultivos.listarPara(auth.getName());
        return propios.isEmpty()
                ? "redirect:/cultivos"
                : "redirect:/cultivos/" + propios.get(0).getIdCultivo() + "/historico";
    }

    /** Sobrecarga de compatibilidad (página 0) para pruebas unitarias D2/D3. */
    public String vista(Integer idCultivo, LocalDate desde, LocalDate hasta, Model model) {
        return vista(idCultivo, desde, hasta, 0, model);
    }

    @GetMapping("/cultivos/{idCultivo:\\d+}/historico")
    @PreAuthorize("@permisos.puedeVer(#idCultivo, authentication)")
    public String vista(@PathVariable Integer idCultivo,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                        @RequestParam(defaultValue = "0") int pagina,
                        Model model) {
        model.addAttribute("cultivo", cultivos.buscar(idCultivo));
        // La vista reutiliza el filtro en los inputs, en la paginación y en las exportaciones.
        model.addAttribute("desde", desde);
        model.addAttribute("hasta", hasta);
        model.addAttribute("diasAgregacionDiaria", historico.getDiasAgregacionDiaria());
        int paginaNormalizada = Math.max(0, pagina);
        try {
            HistoricoService.VistaHistorico vista = paginaNormalizada == 0
                    ? historico.cargarVista(idCultivo, desde, hasta)
                    : historico.cargarVista(idCultivo, desde, hasta, paginaNormalizada);
            model.addAttribute("puntos", vista.puntos());
            model.addAttribute("resumen", vista.resumen());
            model.addAttribute("paginaLecturas",
                    vista.paginaLecturas() != null ? vista.paginaLecturas() : Page.empty());
            model.addAttribute("agregacionDiaria", vista.agregacionDiaria());
        } catch (ReglaNegocioException e) {
            model.addAttribute("error", e.getMessage());
            model.addAttribute("puntos", List.of());
            model.addAttribute("resumen", List.of());
            model.addAttribute("paginaLecturas", Page.empty());
            model.addAttribute("agregacionDiaria", false);
        }
        return "historico/lista";
    }

    @GetMapping("/cultivos/{idCultivo:\\d+}/historico/exportar.xlsx")
    @PreAuthorize("@permisos.puedeVer(#idCultivo, authentication)")
    public ResponseEntity<byte[]> exportar(@PathVariable Integer idCultivo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta)
            throws IOException {
        byte[] archivo = historico.exportarExcel(idCultivo, desde, hasta);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename("historico-cultivo-" + idCultivo + ".xlsx")
                                .build().toString())
                .contentType(Descargas.EXCEL)
                .body(archivo);
    }
}
