package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.model.dto.CultivoForm;
import com.utp.AgroPiuraIoT.model.dto.RegistroRequest;
import com.utp.AgroPiuraIoT.model.entity.Auditoria;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.repository.AuditoriaRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioRepository;
import com.utp.AgroPiuraIoT.service.AccesoService;
import com.utp.AgroPiuraIoT.service.AuditoriaService;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.UsuarioService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Pruebas de integración (@SpringBootTest + MockMvc) para los issues C2 y C3:
 * Mi perfil, desactivación segura, vista Actividad con autorización, cabeceras CSP
 * y protección IDOR/BOLA al asignar nodos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PerfilActividadSeguridadTest {

    private static final String ADMIN = "admin.c2c3@test.pe";
    private static final String COLAB = "colab.c2c3@test.pe";
    private static final String OTRO = "otro.c2c3@test.pe";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UsuarioService usuarios;

    @Autowired
    private UsuarioRepository usuarioRepo;

    @Autowired
    private CultivoService cultivos;

    @Autowired
    private AccesoService accesos;

    @Autowired
    private AuditoriaRepository auditoriaRepo;

    private Cultivo cultivoAdmin;

    @BeforeEach
    void preparar() {
        usuarios.registrar(new RegistroRequest("Admin C2", ADMIN, "Clave1234", "Clave1234"));
        usuarios.registrar(new RegistroRequest("Colab C2", COLAB, "Clave1234", "Clave1234"));
        usuarios.registrar(new RegistroRequest("Otro C3", OTRO, "Clave1234", "Clave1234"));

        cultivoAdmin = cultivos.crear(new CultivoForm(
                "Mango C2", "mango", "Chulucanas", new BigDecimal("2.50"), null, null), ADMIN);
        accesos.asignar(cultivoAdmin.getIdCultivo(), COLAB, AccesoService.ROL_COLABORADOR, ADMIN);
    }

    @Test
    void perfilCargaYActualizaNombreYContrasenaConValidacion() throws Exception {
        mvc.perform(get("/perfil").with(user(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("perfil/index"))
                .andExpect(model().attributeExists("usuario", "perfilForm", "contrasenaForm"));

        mvc.perform(post("/perfil/nombre")
                        .with(user(ADMIN)).with(csrf())
                        .param("nombre", "Admin Actualizado"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/perfil"))
                .andExpect(flash().attributeExists("mensaje"));

        assertEquals("Admin Actualizado", usuarios.buscarPorCorreo(ADMIN).getNombre());

        // Contraseña actual incorrecta -> vuelve a la vista con error
        mvc.perform(post("/perfil/contrasena")
                        .with(user(ADMIN)).with(csrf())
                        .param("contrasenaActual", "Incorrecta1")
                        .param("nuevaContrasena", "NuevaClave99")
                        .param("confirmacion", "NuevaClave99"))
                .andExpect(status().isOk())
                .andExpect(view().name("perfil/index"))
                .andExpect(model().attributeHasErrors("contrasenaForm"));

        // Cambio exitoso
        mvc.perform(post("/perfil/contrasena")
                        .with(user(ADMIN)).with(csrf())
                        .param("contrasenaActual", "Clave1234")
                        .param("nuevaContrasena", "NuevaClave99")
                        .param("confirmacion", "NuevaClave99"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/perfil"))
                .andExpect(flash().attributeExists("mensaje"));
    }

    @Test
    void desactivacionBloqueadaParaUnicoAdminYPermitidaParaColaborador() throws Exception {
        // Admin es único administrador de "Mango C2" -> bloqueado con nombre del cultivo
        mvc.perform(post("/perfil/desactivar").with(user(ADMIN)).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/perfil"))
                .andExpect(flash().attribute("error", containsString("Mango C2")));

        assertTrue(usuarioRepo.findByCorreo(ADMIN).orElseThrow().estaActivo());

        // Colaborador no es único administrador de ningún cultivo -> desactivado y redirigido
        mvc.perform(post("/perfil/desactivar").with(user(COLAB)).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?desactivada"));

        Usuario colabDesactivado = usuarioRepo.findByCorreo(COLAB).orElseThrow();
        assertFalse(colabDesactivado.estaActivo());

        // La cuenta desactivada ya no puede iniciar sesión
        mvc.perform(post("/login")
                        .with(csrf())
                        .param("username", COLAB)
                        .param("password", "Clave1234"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error"));
    }

    @Test
    void vistaActividadSoloParaAdministradorYRegistraEventos() throws Exception {
        // Ajeno -> 403
        mvc.perform(get("/cultivos/{id}/actividad", cultivoAdmin.getIdCultivo()).with(user(OTRO)))
                .andExpect(status().isForbidden());

        // Colaborador -> 403 y no ve el enlace Actividad en el detalle
        mvc.perform(get("/cultivos/{id}/actividad", cultivoAdmin.getIdCultivo()).with(user(COLAB)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/cultivos/{id}", cultivoAdmin.getIdCultivo()).with(user(COLAB)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/actividad"))));

        // Administrador -> 200 y ve el enlace y los eventos de auditoría
        mvc.perform(get("/cultivos/{id}", cultivoAdmin.getIdCultivo()).with(user(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/actividad")));

        mvc.perform(get("/cultivos/{id}/actividad", cultivoAdmin.getIdCultivo()).with(user(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(view().name("actividad/lista"))
                .andExpect(model().attributeExists("cultivo", "eventos"))
                .andExpect(content().string(containsString("CULTIVO CREADO")))
                .andExpect(content().string(containsString("ACCESO ASIGNADO")));

        List<Auditoria> eventos = auditoriaRepo.buscarActividadCultivo(cultivoAdmin.getIdCultivo());
        assertTrue(eventos.stream().anyMatch(e -> AuditoriaService.ACCION_CULTIVO_CREADO.equals(e.getAccion())));
        assertTrue(eventos.stream().anyMatch(e -> AuditoriaService.ACCION_ACCESO_ASIGNADO.equals(e.getAccion())));
    }

    @Test
    void cabecerasDeSeguridadYCspPresentesEnRutasWeb() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")))
                .andExpect(header().string("Content-Security-Policy", containsString("https://unpkg.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().string("X-Frame-Options", "DENY"));

        mvc.perform(get("/perfil").with(user(ADMIN)))
                .andExpect(status().isOk())
                .andExpect(header().exists("Content-Security-Policy"));
    }

    @Test
    void asignarDispositivoAjenoEsBloqueadoPorProteccionIdor() throws Exception {
        DispositivoIoT nodoDeAdmin = cultivos.registrarDispositivo(cultivoAdmin.getIdCultivo());
        Cultivo cultivoOtro = cultivos.crear(new CultivoForm(
                "Limón Otro", "limon", "Sullana", new BigDecimal("1.50"), null, null), OTRO);

        mvc.perform(post("/cultivos/{id}/dispositivos", cultivoOtro.getIdCultivo())
                        .with(user(OTRO)).with(csrf())
                        .param("idDispositivo", nodoDeAdmin.getIdDispositivo().toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/cultivos/" + cultivoOtro.getIdCultivo()))
                .andExpect(flash().attribute("error", containsString("No tienes permiso")));

        assertTrue(cultivos.buscar(cultivoOtro.getIdCultivo()).getDispositivos().isEmpty());
    }
}
