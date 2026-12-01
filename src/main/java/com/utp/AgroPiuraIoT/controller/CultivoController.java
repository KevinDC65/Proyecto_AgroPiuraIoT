package com.utp.AgroPiuraIoT.controller;

import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.CultivoForm;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.security.PermisosCultivo;
import com.utp.AgroPiuraIoT.service.AuditoriaService;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.NodoService;
import com.utp.AgroPiuraIoT.service.SimuladorService;
import com.utp.AgroPiuraIoT.service.ValidadorCoordenadasPiura;
import com.utp.AgroPiuraIoT.util.excel.CultivoExcelExporter;
import jakarta.validation.Valid;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Cultivos y nodos (RF-02). Cada usuario ve solo sus cultivos; editar,
 * eliminar y gestionar nodos exige ser administrador de ese cultivo.
 */
@Controller
@RequestMapping("/cultivos")
public class CultivoController {

    private final CultivoService cultivos;
    private final NodoService nodos;
    private final SimuladorService simulador;
    private final PermisosCultivo permisos;
    private final AuditoriaService auditoria;
    private final ValidadorCoordenadasPiura validadorCoordenadas;

    @Autowired
    public CultivoController(CultivoService cultivos, NodoService nodos,
                             SimuladorService simulador, PermisosCultivo permisos,
                             AuditoriaService auditoria,
                             ValidadorCoordenadasPiura validadorCoordenadas) {
        this.cultivos = cultivos;
        this.nodos = nodos;
        this.simulador = simulador;
        this.permisos = permisos;
        this.auditoria = auditoria;
        this.validadorCoordenadas = validadorCoordenadas != null
                ? validadorCoordenadas : new ValidadorCoordenadasPiura();
    }

    public CultivoController(CultivoService cultivos, NodoService nodos,
                             SimuladorService simulador, PermisosCultivo permisos,
                             AuditoriaService auditoria) {
        this(cultivos, nodos, simulador, permisos, auditoria, new ValidadorCoordenadasPiura());
    }

    @GetMapping
    public String lista(Authentication auth, Model model) {
        model.addAttribute("cultivos", cultivos.listarPara(auth.getName()));
        model.addAttribute("cultivosAdministrados", cultivos.idsAdministradosPor(auth.getName()));
        return "cultivos/lista";
    }

    @GetMapping("/nuevo")
    public String nuevo(Model model) {
        model.addAttribute("cultivoId", null);
        if (!model.containsAttribute("form")) {
            model.addAttribute("form",
                    new CultivoForm("", "", "", null, (BigDecimal) null, (BigDecimal) null));
        }
        return "cultivos/form";
    }

    @PostMapping
    public String crear(@Valid @ModelAttribute("form") CultivoForm form, BindingResult errores,
                        @RequestParam(defaultValue = "false") boolean aplicarPlantilla,
                        Authentication auth, Model model, RedirectAttributes flash) {
        validadorCoordenadas.erroresPorCampo(form.latitud(), form.longitud())
                .forEach((campo, msg) -> errores.rejectValue(campo, "coordenadas.piura", msg));
        if (errores.hasErrors()) {
            model.addAttribute("cultivoId", null);
            return "cultivos/form";
        }
        CultivoService.ResultadoCreacion resultado =
                cultivos.crear(form, auth.getName(), aplicarPlantilla);
        if (aplicarPlantilla && resultado.umbralesAplicados() > 0) {
            String detalleFuente = (resultado.fuente() != null && !resultado.fuente().isBlank())
                    ? " (fuente: " + resultado.fuente() + ")"
                    : "";
            flash.addFlashAttribute("mensaje", "Cultivo registrado con "
                    + resultado.umbralesAplicados()
                    + " umbrales de la plantilla recomendada" + detalleFuente
                    + ". Puedes ajustarlos cuando quieras.");
        } else if (aplicarPlantilla) {
            flash.addFlashAttribute("mensaje", "Cultivo registrado. No hay plantilla para ese "
                    + "tipo de cultivo; configura los umbrales manualmente.");
        } else {
            flash.addFlashAttribute("mensaje", "Cultivo registrado");
        }
        return "redirect:/cultivos/" + resultado.cultivo().getIdCultivo();
    }

    @GetMapping("/{id:\\d+}")
    @PreAuthorize("@permisos.puedeVer(#id, authentication)")
    public String detalle(@PathVariable Integer id, Authentication auth, Model model) {
        Cultivo cultivo = cultivos.buscar(id);
        model.addAttribute("cultivo", cultivo);
        model.addAttribute("estadosNodos", nodos.estadosDeCultivo(cultivo));
        model.addAttribute("minutosEnLinea", nodos.getMinutosEnLinea());
        model.addAttribute("puedeAdministrar", permisos.puedeAdministrar(id, auth));
        return "cultivos/detalle";
    }

    @GetMapping("/{id:\\d+}/editar")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String editar(@PathVariable Integer id, Model model) {
        Cultivo cultivo = cultivos.buscar(id);
        model.addAttribute("cultivoId", id);
        if (!model.containsAttribute("form")) {
            model.addAttribute("form", new CultivoForm(
                    cultivo.getNombre(), cultivo.getTipoCultivo(), cultivo.getUbicacion(),
                    cultivo.getAreaHa(), cultivo.getLatitud(), cultivo.getLongitud()));
        }
        return "cultivos/form";
    }

    @PostMapping("/{id:\\d+}/editar")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String actualizar(@PathVariable Integer id,
                             @Valid @ModelAttribute("form") CultivoForm form,
                             BindingResult errores, Authentication auth,
                             Model model, RedirectAttributes flash) {
        validadorCoordenadas.erroresPorCampo(form.latitud(), form.longitud())
                .forEach((campo, msg) -> errores.rejectValue(campo, "coordenadas.piura", msg));
        if (errores.hasErrors()) {
            model.addAttribute("cultivoId", id);
            return "cultivos/form";
        }
        cultivos.actualizar(id, form, auth.getName());
        flash.addFlashAttribute("mensaje", "Cultivo actualizado");
        return "redirect:/cultivos/" + id;
    }

    @PostMapping("/{id:\\d+}/eliminar")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String eliminar(@PathVariable Integer id, Authentication auth, RedirectAttributes flash) {
        cultivos.eliminar(id, auth.getName());
        flash.addFlashAttribute("mensaje", "Cultivo eliminado");
        return "redirect:/cultivos";
    }

    @PostMapping("/{id:\\d+}/dispositivos/nuevo")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String registrarDispositivo(@PathVariable Integer id, Authentication auth, RedirectAttributes flash) {
        var creado = nodos.registrarConToken(id, auth.getName());
        flash.addFlashAttribute("mensaje", "Nodo #" + creado.dispositivo().getIdDispositivo() + " registrado");
        // El token solo viaja en este flash: se muestra una vez y no queda guardado en texto plano.
        flash.addFlashAttribute("tokenNodo", creado.tokenPlano());
        flash.addFlashAttribute("tokenNodoId", creado.dispositivo().getIdDispositivo());
        return "redirect:/cultivos/" + id;
    }

    @PostMapping("/{id:\\d+}/dispositivos/{idDispositivo:\\d+}/estado")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String cambiarEstadoDispositivo(@PathVariable Integer id,
                                           @PathVariable Integer idDispositivo,
                                           @RequestParam boolean activar,
                                           Authentication auth,
                                           RedirectAttributes flash) {
        nodos.cambiarEstado(id, idDispositivo, activar, auth.getName());
        flash.addFlashAttribute("mensaje",
                "Nodo #" + idDispositivo + (activar ? " activado" : " desactivado"));
        return "redirect:/cultivos/" + id;
    }

    @PostMapping("/{id:\\d+}/dispositivos/{idDispositivo:\\d+}/token")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String regenerarTokenDispositivo(@PathVariable Integer id,
                                            @PathVariable Integer idDispositivo,
                                            Authentication auth,
                                            RedirectAttributes flash) {
        String tokenPlano = nodos.regenerarToken(id, idDispositivo, auth.getName());
        flash.addFlashAttribute("mensaje",
                "Token regenerado para nodo #" + idDispositivo + ". El token anterior quedó invalidado.");
        flash.addFlashAttribute("tokenNodo", tokenPlano);
        flash.addFlashAttribute("tokenNodoId", idDispositivo);
        return "redirect:/cultivos/" + id;
    }

    @PostMapping("/{id:\\d+}/dispositivos")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String asignarDispositivo(@PathVariable Integer id,
                                     @RequestParam(required = false) Integer idDispositivo,
                                     Authentication auth,
                                     RedirectAttributes flash) {
        try {
            cultivos.asignarDispositivo(id, idDispositivo, auth.getName());
            flash.addFlashAttribute("mensaje", "Nodo #" + idDispositivo + " asignado");
        } catch (ReglaNegocioException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/cultivos/" + id;
    }

    @GetMapping("/exportar.xlsx")
    public ResponseEntity<byte[]> exportar(Authentication auth) throws IOException {
        List<Cultivo> lista = cultivos.listarPara(auth.getName());
        byte[] archivo = CultivoExcelExporter.exportar(lista);
        auditoria.registrarPorCorreo(
                auth.getName(),
                AuditoriaService.ACCION_REPORTE_EXPORTADO,
                AuditoriaService.ENTIDAD_CULTIVO,
                null,
                "Exportación Excel de " + lista.size() + " cultivo(s)");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("cultivos.xlsx").build().toString())
                .contentType(Descargas.EXCEL)
                .body(archivo);
    }

    @PostMapping("/{id:\\d+}/simular")
    @PreAuthorize("@permisos.puedeVer(#id, authentication)")
    public String simular(@PathVariable Integer id, RedirectAttributes flash) {
        int total = simulador.simular(id);
        if (total == 0) {
            flash.addFlashAttribute("error",
                    "El cultivo no tiene nodos activos con sensores. Registra un nodo primero.");
        } else {
            flash.addFlashAttribute("mensaje", total + " lecturas simuladas");
        }
        return "redirect:/cultivos/" + id;
    }
}
