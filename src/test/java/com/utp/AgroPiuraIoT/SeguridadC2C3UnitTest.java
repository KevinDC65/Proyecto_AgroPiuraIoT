package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.config.SecurityConfig;
import com.utp.AgroPiuraIoT.controller.ActividadController;
import com.utp.AgroPiuraIoT.controller.CultivoController;
import com.utp.AgroPiuraIoT.controller.PerfilController;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.CambiarContrasenaForm;
import com.utp.AgroPiuraIoT.model.dto.CultivoForm;
import com.utp.AgroPiuraIoT.model.dto.UmbralForm;
import com.utp.AgroPiuraIoT.model.entity.Auditoria;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Rol;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.model.entity.UsuarioCultivo;
import com.utp.AgroPiuraIoT.repository.AuditoriaRepository;
import com.utp.AgroPiuraIoT.repository.CultivoRepository;
import com.utp.AgroPiuraIoT.repository.DispositivoIoTRepository;
import com.utp.AgroPiuraIoT.repository.RolRepository;
import com.utp.AgroPiuraIoT.repository.SensorRepository;
import com.utp.AgroPiuraIoT.repository.TipoSensorRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioCultivoRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioRepository;
import com.utp.AgroPiuraIoT.security.PermisosCultivo;
import com.utp.AgroPiuraIoT.security.TokenNodoService;
import com.utp.AgroPiuraIoT.security.TokenNodoService.EstadoValidacion;
import com.utp.AgroPiuraIoT.security.TokenNodoService.ResultadoValidacion;
import com.utp.AgroPiuraIoT.service.AccesoService;
import com.utp.AgroPiuraIoT.service.AlertasService;
import com.utp.AgroPiuraIoT.service.AuditoriaService;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.NodoService;
import com.utp.AgroPiuraIoT.service.NodoTokenService;
import com.utp.AgroPiuraIoT.service.SimuladorService;
import com.utp.AgroPiuraIoT.service.UmbralService;
import com.utp.AgroPiuraIoT.service.UsuarioService;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias sin base de datos (Mockito) para los issues C2 y C3:
 * perfil, cambio de contraseña, desactivación segura, auditoría en uso,
 * actividad por cultivo, CSP, corrección IDOR/BOLA y validación de tokens O(1).
 */
@ExtendWith(MockitoExtension.class)
class SeguridadC2C3UnitTest {

    @Mock
    private UsuarioRepository usuarioRepo;
    @Mock
    private UsuarioCultivoRepository usuarioCultivoRepo;
    @Mock
    private AuditoriaRepository auditoriaRepo;
    @Mock
    private CultivoRepository cultivoRepo;
    @Mock
    private DispositivoIoTRepository dispositivoRepo;
    @Mock
    private RolRepository rolRepo;
    @Mock
    private SensorRepository sensorRepo;
    @Mock
    private TipoSensorRepository tipoSensorRepo;
    @Mock
    private UmbralRepository umbralRepo;
    @Mock
    private AlertasService alertasService;
    @Mock
    private AuditoriaService auditoriaMock;

    private PasswordEncoder encoder;
    private UsuarioService usuarioService;

    @BeforeEach
    void setUp() {
        encoder = new BCryptPasswordEncoder(4);
        usuarioService = new UsuarioService(usuarioRepo, usuarioCultivoRepo, encoder, auditoriaMock);
    }

    // ==================== C2.1 · Mi perfil ====================

    @Test
    void actualizarNombreGuardaYAudita() {
        Usuario u = usuario(1, "Ana Antigua", "ana@piura.pe", "Clave1234");
        when(usuarioRepo.findByCorreo("ana@piura.pe")).thenReturn(Optional.of(u));
        when(usuarioRepo.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));

        Usuario actualizado = usuarioService.actualizarNombre("ANA@piura.pe", "  Ana Renovada  ");

        assertEquals("Ana Renovada", actualizado.getNombre());
        verify(auditoriaMock).registrar(
                eq(actualizado),
                eq(AuditoriaService.ACCION_PERFIL_ACTUALIZADO),
                eq(AuditoriaService.ENTIDAD_USUARIO),
                eq(1),
                any());
    }

    @Test
    void actualizarNombreRechazaVacioOExcesivo() {
        assertThrows(ReglaNegocioException.class,
                () -> usuarioService.actualizarNombre("ana@piura.pe", "   "));
        assertThrows(ReglaNegocioException.class,
                () -> usuarioService.actualizarNombre("ana@piura.pe", "a".repeat(151)));
    }

    @Test
    void cambiarContrasenaExitosoActualizaHashYAuditaSinExponerClaves() {
        Usuario u = usuario(2, "Carlos", "carlos@piura.pe", "ClaveActual1");
        when(usuarioRepo.findByCorreo("carlos@piura.pe")).thenReturn(Optional.of(u));
        when(usuarioRepo.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));

        usuarioService.cambiarContrasena("carlos@piura.pe",
                new CambiarContrasenaForm("ClaveActual1", "NuevaClave99", "NuevaClave99"));

        assertTrue(encoder.matches("NuevaClave99", u.getContrasena()));
        assertFalse(encoder.matches("ClaveActual1", u.getContrasena()));
        verify(auditoriaMock).registrar(
                eq(u),
                eq(AuditoriaService.ACCION_CONTRASENA_ACTUALIZADA),
                eq(AuditoriaService.ENTIDAD_USUARIO),
                eq(2),
                eq("Contraseña actualizada desde Mi perfil"));
    }

    @Test
    void cambiarContrasenaRechazaActualIncorrectaPoliticaDebilYConfirmacionDistinta() {
        Usuario u = usuario(3, "Luis", "luis@piura.pe", "ClaveActual1");
        when(usuarioRepo.findByCorreo("luis@piura.pe")).thenReturn(Optional.of(u));

        // Actual incorrecta
        ReglaNegocioException exActual = assertThrows(ReglaNegocioException.class,
                () -> usuarioService.cambiarContrasena("luis@piura.pe",
                        new CambiarContrasenaForm("Incorrecta1", "NuevaClave99", "NuevaClave99")));
        assertTrue(exActual.getMessage().contains("actual"));

        // Política débil (solo letras)
        assertThrows(ReglaNegocioException.class,
                () -> usuarioService.cambiarContrasena("luis@piura.pe",
                        new CambiarContrasenaForm("ClaveActual1", "sololetras", "sololetras")));

        // Confirmación distinta
        ReglaNegocioException exConf = assertThrows(ReglaNegocioException.class,
                () -> usuarioService.cambiarContrasena("luis@piura.pe",
                        new CambiarContrasenaForm("ClaveActual1", "NuevaClave99", "OtraClave88")));
        assertTrue(exConf.getMessage().contains("coinciden"));

        verify(usuarioRepo, never()).save(any());
        verifyNoInteractions(auditoriaMock);
    }

    @Test
    void desactivarCuentaBloqueadaSiEsUnicoAdminMencionaCultivos() {
        Usuario u = usuario(4, "Rosa", "rosa@piura.pe", "Clave1234");
        Cultivo mango = cultivo(10, "Mango Norte");
        Cultivo limon = cultivo(11, "Limón Sur");
        Cultivo banano = cultivo(12, "Banano Compartido");

        UsuarioCultivo ucMango = acceso(u, mango, rol(AccesoService.ROL_ADMINISTRADOR));
        UsuarioCultivo ucLimon = acceso(u, limon, rol(AccesoService.ROL_ADMINISTRADOR));
        UsuarioCultivo ucBanano = acceso(u, banano, rol(AccesoService.ROL_ADMINISTRADOR));

        when(usuarioRepo.findByCorreo("rosa@piura.pe")).thenReturn(Optional.of(u));
        when(usuarioCultivoRepo.findByUsuarioIdUsuario(4)).thenReturn(List.of(ucMango, ucLimon, ucBanano));
        when(usuarioCultivoRepo.countByCultivoIdCultivoAndRolNombreRolIgnoreCase(10, AccesoService.ROL_ADMINISTRADOR))
                .thenReturn(1L);
        when(usuarioCultivoRepo.countByCultivoIdCultivoAndRolNombreRolIgnoreCase(11, AccesoService.ROL_ADMINISTRADOR))
                .thenReturn(1L);
        when(usuarioCultivoRepo.countByCultivoIdCultivoAndRolNombreRolIgnoreCase(12, AccesoService.ROL_ADMINISTRADOR))
                .thenReturn(2L);

        ReglaNegocioException ex = assertThrows(ReglaNegocioException.class,
                () -> usuarioService.desactivarCuenta("rosa@piura.pe"));

        assertTrue(ex.getMessage().contains("Mango Norte"));
        assertTrue(ex.getMessage().contains("Limón Sur"));
        assertFalse(ex.getMessage().contains("Banano Compartido"));
        assertEquals("activo", u.getEstado());
        verify(usuarioRepo, never()).save(any());
    }

    @Test
    void desactivarCuentaExitosaCuandoHayOtroAdminOSoloColaborador() {
        Usuario u = usuario(5, "Pedro", "pedro@piura.pe", "Clave1234");
        Cultivo banano = cultivo(12, "Banano Compartido");
        Cultivo arroz = cultivo(13, "Arroz Poza");

        UsuarioCultivo ucBanano = acceso(u, banano, rol(AccesoService.ROL_ADMINISTRADOR));
        UsuarioCultivo ucArroz = acceso(u, arroz, rol(AccesoService.ROL_COLABORADOR));

        when(usuarioRepo.findByCorreo("pedro@piura.pe")).thenReturn(Optional.of(u));
        when(usuarioCultivoRepo.findByUsuarioIdUsuario(5)).thenReturn(List.of(ucBanano, ucArroz));
        when(usuarioCultivoRepo.countByCultivoIdCultivoAndRolNombreRolIgnoreCase(12, AccesoService.ROL_ADMINISTRADOR))
                .thenReturn(2L);
        when(usuarioRepo.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));

        usuarioService.desactivarCuenta("pedro@piura.pe");

        assertEquals("inactivo", u.getEstado());
        assertFalse(u.estaActivo());
        verify(auditoriaMock).registrar(
                eq(u),
                eq(AuditoriaService.ACCION_CUENTA_DESACTIVADA),
                eq(AuditoriaService.ENTIDAD_USUARIO),
                eq(5),
                any());
    }

    @Test
    void perfilControllerDesactivarInvalidaSesionYRedirigeALogin() {
        UsuarioService mockUsuarios = mock(UsuarioService.class);
        PerfilController controller = new PerfilController(mockUsuarios);
        Authentication auth = new UsernamePasswordAuthenticationToken("pedro@piura.pe", "n/a");
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();

        String vista = controller.desactivarCuenta(auth, request, response, flash);

        assertEquals("redirect:/login?desactivada", vista);
        assertTrue(session.isInvalid());
        assertNotNull(response.getCookie("JSESSIONID"));
        assertEquals(0, response.getCookie("JSESSIONID").getMaxAge());
        verify(mockUsuarios).desactivarCuenta("pedro@piura.pe");
    }

    @Test
    void perfilControllerDesactivarBloqueadoRedirigeConFlashError() {
        UsuarioService mockUsuarios = mock(UsuarioService.class);
        doThrow(new ReglaNegocioException("Eres el único administrador de: Mango"))
                .when(mockUsuarios).desactivarCuenta("rosa@piura.pe");
        PerfilController controller = new PerfilController(mockUsuarios);
        Authentication auth = new UsernamePasswordAuthenticationToken("rosa@piura.pe", "n/a");
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();

        String vista = controller.desactivarCuenta(auth, request, response, flash);

        assertEquals("redirect:/perfil", vista);
        assertFalse(session.isInvalid());
        assertEquals("Eres el único administrador de: Mango", flash.getFlashAttributes().get("error"));
    }

    // ==================== C2.2 · Auditoría en uso y Actividad ====================

    @Test
    void accesoServiceAuditaAsignarYQuitar() {
        AccesoService accesoService = new AccesoService(
                usuarioCultivoRepo, usuarioRepo, rolRepo, cultivoRepo, auditoriaMock);
        Cultivo c = cultivo(20, "Uva Piura");
        Usuario u = usuario(7, "Colab", "colab@piura.pe", "Clave1234");
        Rol rolColab = rol(AccesoService.ROL_COLABORADOR);
        UsuarioCultivo existente = acceso(u, c, rolColab);

        when(cultivoRepo.findById(20)).thenReturn(Optional.of(c));
        when(usuarioRepo.findByCorreo("colab@piura.pe")).thenReturn(Optional.of(u));
        when(rolRepo.findByNombreRolIgnoreCase("colaborador")).thenReturn(Optional.of(rolColab));
        when(usuarioCultivoRepo.findByCultivoIdCultivoAndUsuarioIdUsuario(20, 7))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existente));
        when(usuarioCultivoRepo.save(any(UsuarioCultivo.class))).thenAnswer(inv -> inv.getArgument(0));

        accesoService.asignar(20, "colab@piura.pe", "colaborador", "admin@piura.pe");
        accesoService.quitar(20, "colab@piura.pe", "admin@piura.pe");

        verify(auditoriaMock).registrarPorCorreo(
                eq("admin@piura.pe"),
                eq(AuditoriaService.ACCION_ACCESO_ASIGNADO),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                eq(20),
                contains("colab@piura.pe"));
        verify(auditoriaMock).registrarPorCorreo(
                eq("admin@piura.pe"),
                eq(AuditoriaService.ACCION_ACCESO_REVOCADO),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                eq(20),
                contains("colab@piura.pe"));
    }

    @Test
    void umbralServiceAuditaActualizarYEliminar() {
        UmbralService umbralService = new UmbralService(
                umbralRepo, cultivoRepo, tipoSensorRepo, alertasService, auditoriaMock);
        Cultivo c = cultivo(30, "Mango Valle");
        TipoSensor tipo = new TipoSensor();
        tipo.setIdTipoSensor(1);
        tipo.setNombreTipo("humedad_suelo");
        Umbral umbral = new Umbral();
        umbral.setIdUmbral(99);
        umbral.setCultivo(c);
        umbral.setTipoSensor(tipo);

        when(cultivoRepo.findById(30)).thenReturn(Optional.of(c));
        when(tipoSensorRepo.findById(1)).thenReturn(Optional.of(tipo));
        when(umbralRepo.findByCultivoIdCultivoAndTipoSensorIdTipoSensor(30, 1)).thenReturn(Optional.empty());
        when(umbralRepo.save(any(Umbral.class))).thenReturn(umbral);
        when(umbralRepo.findById(99)).thenReturn(Optional.of(umbral));

        umbralService.guardar(30, new UmbralForm(1, new BigDecimal("25"), new BigDecimal("75")), "admin@piura.pe");
        umbralService.eliminar(30, 99, "admin@piura.pe");

        verify(auditoriaMock).registrarPorCorreo(
                eq("admin@piura.pe"),
                eq(AuditoriaService.ACCION_UMBRAL_ACTUALIZADO),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                eq(30),
                contains("humedad_suelo"));
        verify(auditoriaMock).registrarPorCorreo(
                eq("admin@piura.pe"),
                eq(AuditoriaService.ACCION_UMBRAL_ELIMINADO),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                eq(30),
                contains("humedad_suelo"));
    }

    @Test
    void auditoriaServiceListaActividadConYSinDispositivos() {
        AuditoriaService service = new AuditoriaService(auditoriaRepo, usuarioRepo, cultivoRepo);
        Cultivo sinNodos = cultivo(40, "Sin Nodos");
        Cultivo conNodos = cultivo(41, "Con Nodos");
        DispositivoIoT nodo = new DispositivoIoT();
        nodo.setIdDispositivo(501);
        conNodos.getDispositivos().add(nodo);

        Auditoria ev1 = new Auditoria();
        ev1.setAccion(AuditoriaService.ACCION_CULTIVO_CREADO);
        when(cultivoRepo.findById(40)).thenReturn(Optional.of(sinNodos));
        when(auditoriaRepo.buscarActividadCultivo(40)).thenReturn(List.of(ev1));

        when(cultivoRepo.findById(41)).thenReturn(Optional.of(conNodos));
        when(auditoriaRepo.buscarActividadCultivoConDispositivos(41, Set.of(501))).thenReturn(List.of(ev1));

        assertEquals(1, service.listarActividadCultivo(40).size());
        assertEquals(1, service.listarActividadCultivo(41).size());
        verify(auditoriaRepo).buscarActividadCultivo(40);
        verify(auditoriaRepo).buscarActividadCultivoConDispositivos(41, Set.of(501));
    }

    @Test
    void actividadControllerExigePreAuthorizePuedeAdministrar() throws NoSuchMethodException {
        Method metodo = ActividadController.class.getMethod("lista", Integer.class, org.springframework.ui.Model.class);
        PreAuthorize pre = metodo.getAnnotation(PreAuthorize.class);
        assertNotNull(pre);
        assertEquals("@permisos.puedeAdministrar(#id, authentication)", pre.value());

        CultivoService mockCultivos = mock(CultivoService.class);
        Cultivo c = cultivo(77, "Limón Chulucanas");
        when(mockCultivos.buscar(77)).thenReturn(c);
        when(auditoriaMock.listarActividadCultivo(77)).thenReturn(List.of());

        ActividadController controller = new ActividadController(mockCultivos, auditoriaMock);
        ExtendedModelMap model = new ExtendedModelMap();
        String vista = controller.lista(77, model);

        assertEquals("actividad/lista", vista);
        assertEquals(c, model.get("cultivo"));
        assertNotNull(model.get("eventos"));
    }

    @Test
    void cultivoControllerExportarAuditaReporteExportado() throws Exception {
        CultivoService mockCultivos = mock(CultivoService.class);
        when(mockCultivos.listarPara("admin@piura.pe")).thenReturn(List.of(cultivo(1, "Mango")));
        CultivoController controller = new CultivoController(
                mockCultivos, mock(NodoService.class), mock(SimuladorService.class),
                mock(PermisosCultivo.class), auditoriaMock);
        Authentication auth = new UsernamePasswordAuthenticationToken("admin@piura.pe", "n/a");

        var respuesta = controller.exportar(auth);

        assertEquals(200, respuesta.getStatusCode().value());
        verify(auditoriaMock).registrarPorCorreo(
                eq("admin@piura.pe"),
                eq(AuditoriaService.ACCION_REPORTE_EXPORTADO),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                eq(null),
                contains("1 cultivo"));
    }

    // ==================== C2.3 · Cabecera CSP ====================

    @Test
    void politicaCspPermiteRecursosNecesariosYBloqueaFramesYFormulariosExternos() {
        String csp = SecurityConfig.POLITICA_CSP;
        assertTrue(csp.contains("default-src 'self'"));
        assertTrue(csp.contains("script-src 'self' 'unsafe-inline' https://unpkg.com"));
        assertTrue(csp.contains("style-src 'self' 'unsafe-inline' https://fonts.googleapis.com https://unpkg.com"));
        assertTrue(csp.contains("font-src 'self' https://fonts.gstatic.com"));
        assertTrue(csp.contains("img-src 'self' data: https://*.tile.openstreetmap.org https://unpkg.com"));
        assertTrue(csp.contains("connect-src 'self'"));
        assertTrue(csp.contains("frame-ancestors 'none'"));
        assertTrue(csp.contains("base-uri 'self'"));
        assertTrue(csp.contains("form-action 'self'"));
    }

    // ==================== C3.1 · Corrección IDOR/BOLA en asignarDispositivo ====================

    @Test
    void asignarDispositivoBloqueaIdorDeNodoDeOtroUsuario() {
        CultivoService cultivoService = crearCultivoService();
        Cultivo cultivoAtacante = cultivo(100, "Cultivo Atacante");
        Cultivo cultivoVictima = cultivo(200, "Cultivo Víctima");
        DispositivoIoT nodoAjeno = new DispositivoIoT();
        nodoAjeno.setIdDispositivo(55);

        Usuario atacante = usuario(10, "Atacante", "atacante@piura.pe", "Clave1234");
        UsuarioCultivo accesoAtacante = acceso(atacante, cultivoAtacante, rol(AccesoService.ROL_ADMINISTRADOR));

        when(cultivoRepo.findById(100)).thenReturn(Optional.of(cultivoAtacante));
        when(dispositivoRepo.findById(55)).thenReturn(Optional.of(nodoAjeno));
        when(cultivoRepo.findByDispositivosIdDispositivo(55)).thenReturn(List.of(cultivoVictima));
        when(usuarioCultivoRepo.findByUsuarioCorreo("atacante@piura.pe")).thenReturn(List.of(accesoAtacante));

        ReglaNegocioException exAjeno = assertThrows(ReglaNegocioException.class,
                () -> cultivoService.asignarDispositivo(100, 55, "atacante@piura.pe"));

        // Mismo mensaje para nodo inexistente: no revela si el ID existe
        when(dispositivoRepo.findById(999)).thenReturn(Optional.empty());
        ReglaNegocioException exInexistente = assertThrows(ReglaNegocioException.class,
                () -> cultivoService.asignarDispositivo(100, 999, "atacante@piura.pe"));

        assertTrue(exAjeno.getMessage().contains("No tienes permiso para asignar el nodo #55"));
        assertTrue(exInexistente.getMessage().contains("No tienes permiso para asignar el nodo #999"));
        assertFalse(cultivoAtacante.getDispositivos().contains(nodoAjeno));
        verify(alertasService, never()).invalidarCacheUmbrales(anyInt());
    }

    @Test
    void asignarDispositivoPermiteNodoLibreYNodoDeOtroCultivoPropio() {
        CultivoService cultivoService = crearCultivoService();
        Cultivo cultivoA = cultivo(101, "Cultivo A");
        Cultivo cultivoB = cultivo(102, "Cultivo B");
        DispositivoIoT nodoLibre = new DispositivoIoT();
        nodoLibre.setIdDispositivo(60);
        DispositivoIoT nodoPropio = new DispositivoIoT();
        nodoPropio.setIdDispositivo(61);

        Usuario dueno = usuario(11, "Dueño", "dueno@piura.pe", "Clave1234");
        UsuarioCultivo ucA = acceso(dueno, cultivoA, rol(AccesoService.ROL_ADMINISTRADOR));
        UsuarioCultivo ucB = acceso(dueno, cultivoB, rol(AccesoService.ROL_ADMINISTRADOR));

        when(cultivoRepo.findById(101)).thenReturn(Optional.of(cultivoA));
        when(cultivoRepo.findById(102)).thenReturn(Optional.of(cultivoB));
        when(dispositivoRepo.findById(60)).thenReturn(Optional.of(nodoLibre));
        when(dispositivoRepo.findById(61)).thenReturn(Optional.of(nodoPropio));
        when(cultivoRepo.findByDispositivosIdDispositivo(60)).thenReturn(List.of());
        when(cultivoRepo.findByDispositivosIdDispositivo(61)).thenReturn(List.of(cultivoA));
        when(usuarioCultivoRepo.findByUsuarioCorreo("dueno@piura.pe")).thenReturn(List.of(ucA, ucB));

        cultivoService.asignarDispositivo(101, 60, "dueno@piura.pe");
        cultivoService.asignarDispositivo(102, 61, "dueno@piura.pe");

        assertTrue(cultivoA.getDispositivos().contains(nodoLibre));
        assertTrue(cultivoB.getDispositivos().contains(nodoPropio));
        verify(auditoriaMock, times(2)).registrarPorCorreo(
                eq("dueno@piura.pe"),
                eq(AuditoriaService.ACCION_NODO_ASIGNADO),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                anyInt(),
                any());
    }

    // ==================== C3.2 · Validación O(1) de tokens Bearer ====================

    @Test
    void tokenEstructuradoSeValidaEnO1SinEscanearTodosLosDispositivos() {
        NodoTokenService nodoTokenService = new NodoTokenService(encoder, dispositivoRepo);
        TokenNodoService tokenNodoService = new TokenNodoService(dispositivoRepo, encoder);

        DispositivoIoT nodo = new DispositivoIoT();
        nodo.setIdDispositivo(42);
        when(dispositivoRepo.save(any(DispositivoIoT.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dispositivoRepo.findById(42)).thenReturn(Optional.of(nodo));

        String token = nodoTokenService.asignarToken(nodo);

        assertTrue(token.startsWith("ap_42_"));
        assertEquals(43, token.substring("ap_42_".length()).length());
        assertTrue(token.length() <= 72);
        assertEquals(Optional.of(42), NodoTokenService.extraerIdNodo(token));

        // Token válido de nodo activo -> VALIDO en O(1)
        ResultadoValidacion ok = tokenNodoService.validar(token);
        assertEquals(EstadoValidacion.VALIDO, ok.estado());
        assertEquals(42, ok.idDispositivo());

        // Token válido de nodo inactivo -> NODO_INACTIVO
        nodo.marcarInactivo();
        ResultadoValidacion inactivo = tokenNodoService.validar(token);
        assertEquals(EstadoValidacion.NODO_INACTIVO, inactivo.estado());
        assertEquals(42, inactivo.idDispositivo());

        // Token con secreto alterado -> INVALIDO en O(1)
        ResultadoValidacion secretoMalo = tokenNodoService.validar("ap_42_" + "A".repeat(43));
        assertEquals(EstadoValidacion.INVALIDO, secretoMalo.estado());
        assertNull(secretoMalo.idDispositivo());

        // Token con formato inválido / basura -> rechazado sin tocar BD
        ResultadoValidacion basura = tokenNodoService.validar("token-aleatorio-sin-prefijo");
        assertEquals(EstadoValidacion.INVALIDO, basura.estado());

        // NUNCA debe escanear todos los dispositivos
        verify(dispositivoRepo, never()).findByTokenHashIsNotNull();
    }

    @Test
    void verificarTokenRechazaRapidoTokenDeOtroNodoSinConsultarBd() {
        NodoTokenService nodoTokenService = new NodoTokenService(encoder, dispositivoRepo);
        String tokenOtroNodo = "ap_99_" + "B".repeat(43);

        assertFalse(nodoTokenService.verificar(42, tokenOtroNodo));
        verify(dispositivoRepo, never()).findById(any());
    }

    // ==================== Helpers ====================

    private CultivoService crearCultivoService() {
        return new CultivoService(
                cultivoRepo, dispositivoRepo, usuarioRepo, usuarioCultivoRepo,
                rolRepo, sensorRepo, tipoSensorRepo, alertasService,
                new NodoTokenService(encoder, dispositivoRepo), auditoriaMock);
    }

    private Usuario usuario(Integer id, String nombre, String correo, String clavePlana) {
        Usuario u = new Usuario();
        u.setIdUsuario(id);
        u.setNombre(nombre);
        u.setCorreo(correo);
        u.setContrasena(encoder.encode(clavePlana));
        u.setEstado("activo");
        return u;
    }

    private Cultivo cultivo(Integer id, String nombre) {
        Cultivo c = new Cultivo();
        c.setIdCultivo(id);
        c.setNombre(nombre);
        c.setTipoCultivo("mango");
        return c;
    }

    private Rol rol(String nombre) {
        Rol r = new Rol();
        r.setNombreRol(nombre);
        return r;
    }

    private UsuarioCultivo acceso(Usuario u, Cultivo c, Rol r) {
        UsuarioCultivo uc = new UsuarioCultivo();
        uc.setUsuario(u);
        uc.setCultivo(c);
        uc.setRol(r);
        return uc;
    }
}
