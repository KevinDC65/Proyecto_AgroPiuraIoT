package com.utp.AgroPiuraIoT.controller;

import com.utp.AgroPiuraIoT.exception.RecursoNoEncontradoException;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.CambiarContrasenaForm;
import com.utp.AgroPiuraIoT.model.dto.PerfilForm;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.service.UsuarioService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Gestión de la propia cuenta (C2): ver y editar nombre, cambiar contraseña con
 * verificación de la clave actual y política C1, y desactivar la cuenta si no es
 * el único administrador de ningún cultivo.
 */
@Controller
@RequestMapping("/perfil")
public class PerfilController {

    private final UsuarioService usuarios;

    public PerfilController(UsuarioService usuarios) {
        this.usuarios = usuarios;
    }

    @GetMapping
    public String ver(Authentication auth, Model model) {
        Usuario usuario = exigirUsuario(auth);
        prepararModelo(usuario, model);
        return "perfil/index";
    }

    @PostMapping("/nombre")
    public String actualizarNombre(@Valid @ModelAttribute("perfilForm") PerfilForm form,
                                   BindingResult errores,
                                   Authentication auth,
                                   Model model,
                                   RedirectAttributes flash) {
        if (!errores.hasErrors()) {
            try {
                usuarios.actualizarNombre(auth.getName(), form.nombre());
                flash.addFlashAttribute("mensaje", "Nombre actualizado correctamente");
                return "redirect:/perfil";
            } catch (ReglaNegocioException e) {
                errores.rejectValue("nombre", "nombre", e.getMessage());
            }
        }
        prepararModelo(exigirUsuario(auth), model);
        return "perfil/index";
    }

    @PostMapping("/contrasena")
    public String cambiarContrasena(@Valid @ModelAttribute("contrasenaForm") CambiarContrasenaForm form,
                                    BindingResult errores,
                                    Authentication auth,
                                    Model model,
                                    RedirectAttributes flash) {
        if (!errores.hasErrors() && !form.clavesCoinciden()) {
            errores.rejectValue("confirmacion", "coincidencia", "Las contraseñas no coinciden");
        }
        if (!errores.hasErrors()) {
            try {
                usuarios.cambiarContrasena(auth.getName(), form);
                flash.addFlashAttribute("mensaje", "Contraseña actualizada correctamente");
                return "redirect:/perfil";
            } catch (ReglaNegocioException e) {
                errores.reject("contrasena", e.getMessage());
            }
        }
        prepararModelo(exigirUsuario(auth), model);
        return "perfil/index";
    }

    @PostMapping("/desactivar")
    public String desactivarCuenta(Authentication auth,
                                   HttpServletRequest request,
                                   HttpServletResponse response,
                                   RedirectAttributes flash) {
        try {
            usuarios.desactivarCuenta(auth.getName());
        } catch (ReglaNegocioException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/perfil";
        }
        new SecurityContextLogoutHandler().logout(request, response, auth);
        Cookie cookie = new Cookie("JSESSIONID", "");
        cookie.setPath(request.getContextPath().isEmpty() ? "/" : request.getContextPath());
        cookie.setMaxAge(0);
        cookie.setHttpOnly(true);
        response.addCookie(cookie);
        return "redirect:/login?desactivada";
    }

    private Usuario exigirUsuario(Authentication auth) {
        Usuario usuario = usuarios.buscarPorCorreo(auth.getName());
        if (usuario == null) {
            throw new RecursoNoEncontradoException("Usuario", auth.getName());
        }
        return usuario;
    }

    private void prepararModelo(Usuario usuario, Model model) {
        model.addAttribute("usuario", usuario);
        model.addAttribute("cultivosUnicoAdmin", usuarios.cultivosComoUnicoAdministrador(usuario.getCorreo()));
        if (!model.containsAttribute("perfilForm")) {
            model.addAttribute("perfilForm", new PerfilForm(usuario.getNombre()));
        }
        if (!model.containsAttribute("contrasenaForm")) {
            model.addAttribute("contrasenaForm", new CambiarContrasenaForm("", "", ""));
        }
    }
}
