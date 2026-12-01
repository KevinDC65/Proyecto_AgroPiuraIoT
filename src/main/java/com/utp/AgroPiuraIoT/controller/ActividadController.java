package com.utp.AgroPiuraIoT.controller;

import com.utp.AgroPiuraIoT.service.AuditoriaService;
import com.utp.AgroPiuraIoT.service.CultivoService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * Vista "Actividad" por cultivo (C2): muestra el registro de auditoría del cultivo
 * (cambios de datos, accesos, umbrales y dispositivos). Exclusiva para administradores.
 */
@Controller
public class ActividadController {

    private final CultivoService cultivos;
    private final AuditoriaService auditoria;

    public ActividadController(CultivoService cultivos, AuditoriaService auditoria) {
        this.cultivos = cultivos;
        this.auditoria = auditoria;
    }

    @GetMapping("/cultivos/{id:\\d+}/actividad")
    @PreAuthorize("@permisos.puedeAdministrar(#id, authentication)")
    public String lista(@PathVariable Integer id, Model model) {
        model.addAttribute("cultivo", cultivos.buscar(id));
        model.addAttribute("eventos", auditoria.listarActividadCultivo(id));
        return "actividad/lista";
    }
}
