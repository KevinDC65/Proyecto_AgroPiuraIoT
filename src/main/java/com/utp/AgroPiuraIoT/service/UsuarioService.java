package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.exception.RecursoNoEncontradoException;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.CambiarContrasenaForm;
import com.utp.AgroPiuraIoT.model.dto.RegistroRequest;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.model.entity.UsuarioCultivo;
import com.utp.AgroPiuraIoT.repository.UsuarioCultivoRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioRepository;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsuarioService {

    private static final Logger log = LoggerFactory.getLogger(UsuarioService.class);

    private static final Pattern LETRAS_Y_NUMEROS = Pattern.compile("^(?=.*\\p{L})(?=.*\\d).+$");
    private static final int LONGITUD_MINIMA_CLAVE = 8;
    private static final int LONGITUD_MAXIMA_CLAVE = 72;
    private static final int MAX_NOMBRE = 150;
    public static final String ESTADO_INACTIVO = "inactivo";

    private final UsuarioRepository usuarios;
    private final UsuarioCultivoRepository accesos;
    private final PasswordEncoder passwordEncoder;
    private final AuditoriaService auditoria;

    public UsuarioService(UsuarioRepository usuarios,
                          UsuarioCultivoRepository accesos,
                          PasswordEncoder passwordEncoder,
                          AuditoriaService auditoria) {
        this.usuarios = usuarios;
        this.accesos = accesos;
        this.passwordEncoder = passwordEncoder;
        this.auditoria = auditoria;
    }

    @Transactional
    public Usuario registrar(RegistroRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Los datos de registro son obligatorios");
        }
        if (StringUtils.isBlank(request.nombre())) {
            throw new IllegalArgumentException("El nombre es obligatorio");
        }
        if (StringUtils.isBlank(request.correo())) {
            throw new IllegalArgumentException("El correo es obligatorio");
        }
        if (StringUtils.isBlank(request.contrasena())) {
            throw new IllegalArgumentException("La contraseña es obligatoria");
        }
        validarPoliticaContrasena(request.contrasena());
        if (!request.clavesCoinciden()) {
            throw new ReglaNegocioException("Las contraseñas no coinciden");
        }
        String correo = StringUtils.lowerCase(StringUtils.trim(request.correo()));
        if (usuarios.existsByCorreo(correo)) {
            throw new ReglaNegocioException("Ese correo ya está registrado");
        }
        Usuario usuario = new Usuario();
        usuario.setNombre(StringUtils.trimToNull(request.nombre()));
        usuario.setCorreo(correo);
        usuario.setContrasena(passwordEncoder.encode(request.contrasena()));
        return usuarios.save(usuario);
    }

    /**
     * Valida la política de contraseñas (C1): entre 8 y 72 caracteres con al menos
     * una letra y un número. Reutilizable en registro y cambio de contraseña.
     */
    public static void validarPoliticaContrasena(String contrasena) {
        if (contrasena == null
                || contrasena.length() < LONGITUD_MINIMA_CLAVE
                || contrasena.length() > LONGITUD_MAXIMA_CLAVE
                || !LETRAS_Y_NUMEROS.matcher(contrasena).matches()) {
            throw new ReglaNegocioException(
                    "La contraseña debe tener entre 8 y 72 caracteres e incluir letras y números");
        }
    }

    @Transactional(readOnly = true)
    public Usuario buscarPorCorreo(String correo) {
        if (StringUtils.isBlank(correo)) {
            return null;
        }
        return usuarios.findByCorreo(StringUtils.lowerCase(StringUtils.trim(correo)))
                .orElse(null);
    }

    /** Actualiza el nombre visible del usuario y registra la acción en auditoría (C2). */
    @Transactional
    public Usuario actualizarNombre(String correo, String nuevoNombre) {
        String nombreLimpio = StringUtils.trimToNull(nuevoNombre);
        if (nombreLimpio == null) {
            throw new ReglaNegocioException("El nombre es obligatorio");
        }
        if (nombreLimpio.length() > MAX_NOMBRE) {
            throw new ReglaNegocioException("El nombre no puede superar " + MAX_NOMBRE + " caracteres");
        }
        Usuario usuario = exigirPorCorreo(correo);
        usuario.setNombre(nombreLimpio);
        Usuario guardado = usuarios.save(usuario);
        auditoria.registrar(
                guardado,
                AuditoriaService.ACCION_PERFIL_ACTUALIZADO,
                AuditoriaService.ENTIDAD_USUARIO,
                guardado.getIdUsuario(),
                "Nombre de perfil actualizado");
        log.info("Perfil actualizado para usuario {}", guardado.getIdUsuario());
        return guardado;
    }

    /**
     * Cambia la contraseña verificando primero la contraseña actual y aplicando
     * la política de complejidad C1. Nunca expone contraseñas en logs ni auditoría.
     */
    @Transactional
    public void cambiarContrasena(String correo, CambiarContrasenaForm form) {
        if (form == null) {
            throw new ReglaNegocioException("Los datos de cambio de contraseña son obligatorios");
        }
        if (StringUtils.isBlank(form.contrasenaActual())) {
            throw new ReglaNegocioException("La contraseña actual es obligatoria");
        }
        Usuario usuario = exigirPorCorreo(correo);
        if (!passwordEncoder.matches(form.contrasenaActual(), usuario.getContrasena())) {
            throw new ReglaNegocioException("La contraseña actual no es correcta");
        }
        validarPoliticaContrasena(form.nuevaContrasena());
        if (!form.clavesCoinciden()) {
            throw new ReglaNegocioException("Las contraseñas no coinciden");
        }
        usuario.setContrasena(passwordEncoder.encode(form.nuevaContrasena()));
        usuarios.save(usuario);
        auditoria.registrar(
                usuario,
                AuditoriaService.ACCION_CONTRASENA_ACTUALIZADA,
                AuditoriaService.ENTIDAD_USUARIO,
                usuario.getIdUsuario(),
                "Contraseña actualizada desde Mi perfil");
        log.info("Contraseña actualizada para usuario {}", usuario.getIdUsuario());
    }

    /**
     * Nombres de los cultivos donde el usuario es el único administrador.
     * Si la lista no está vacía, la cuenta no puede desactivarse para evitar cultivos huérfanos.
     */
    @Transactional(readOnly = true)
    public List<String> cultivosComoUnicoAdministrador(String correo) {
        Usuario usuario = buscarPorCorreo(correo);
        if (usuario == null) {
            return List.of();
        }
        return cultivosComoUnicoAdministrador(usuario);
    }

    /**
     * Desactiva la propia cuenta cambiando su estado a {@code inactivo} (C2).
     * Bloquea la operación si el usuario es el único administrador de algún cultivo,
     * listando explícitamente dichos cultivos para que asigne otro administrador antes.
     */
    @Transactional
    public void desactivarCuenta(String correo) {
        Usuario usuario = exigirPorCorreo(correo);
        List<String> bloqueantes = cultivosComoUnicoAdministrador(usuario);
        if (!bloqueantes.isEmpty()) {
            throw new ReglaNegocioException(
                    "No puedes desactivar tu cuenta porque eres el único administrador de: "
                            + String.join(", ", bloqueantes)
                            + ". Asigna otro administrador antes de desactivarla.");
        }
        usuario.setEstado(ESTADO_INACTIVO);
        usuarios.save(usuario);
        auditoria.registrar(
                usuario,
                AuditoriaService.ACCION_CUENTA_DESACTIVADA,
                AuditoriaService.ENTIDAD_USUARIO,
                usuario.getIdUsuario(),
                "Cuenta desactivada por el usuario");
        log.info("Cuenta desactivada para usuario {}", usuario.getIdUsuario());
    }

    private List<String> cultivosComoUnicoAdministrador(Usuario usuario) {
        return accesos.findByUsuarioIdUsuario(usuario.getIdUsuario()).stream()
                .filter(acceso -> acceso.getRol() != null && acceso.getRol().esAdministrador())
                .filter(acceso -> acceso.getCultivo() != null)
                .filter(acceso -> accesos.countByCultivoIdCultivoAndRolNombreRolIgnoreCase(
                        acceso.getCultivo().getIdCultivo(), AccesoService.ROL_ADMINISTRADOR) <= 1)
                .map(UsuarioCultivo::getCultivo)
                .map(c -> c.getNombre())
                .distinct()
                .sorted()
                .toList();
    }

    private Usuario exigirPorCorreo(String correo) {
        Usuario usuario = buscarPorCorreo(correo);
        if (usuario == null) {
            throw new RecursoNoEncontradoException("Usuario", correo);
        }
        return usuario;
    }
}
