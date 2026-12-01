package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.controller.AlertaController;
import com.utp.AgroPiuraIoT.controller.CultivoController;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.integration.clima.OpenWeatherCliente;
import com.utp.AgroPiuraIoT.model.dto.CultivoForm;
import com.utp.AgroPiuraIoT.model.dto.PronosticoLluvia;
import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.NotificacionUsuario;
import com.utp.AgroPiuraIoT.model.entity.PlantillaUmbral;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.model.entity.UsuarioCultivo;
import com.utp.AgroPiuraIoT.port.ClienteClima;
import com.utp.AgroPiuraIoT.repository.AlertaRepository;
import com.utp.AgroPiuraIoT.repository.CultivoRepository;
import com.utp.AgroPiuraIoT.repository.NotificacionUsuarioRepository;
import com.utp.AgroPiuraIoT.repository.PlantillaUmbralRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioCultivoRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioRepository;
import com.utp.AgroPiuraIoT.security.PermisosCultivo;
import com.utp.AgroPiuraIoT.service.AlertasService;
import com.utp.AgroPiuraIoT.service.AuditoriaService;
import com.utp.AgroPiuraIoT.service.ClimaService;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.NodoService;
import com.utp.AgroPiuraIoT.service.PlantillaUmbralService;
import com.utp.AgroPiuraIoT.service.RecomendacionService;
import com.utp.AgroPiuraIoT.service.RecomendacionService.Direccion;
import com.utp.AgroPiuraIoT.service.SimuladorService;
import com.utp.AgroPiuraIoT.util.NormalizadorCultivo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias sin base de datos (Mockito) para B2 (plantillas de umbrales,
 * recomendaciones con aviso de lluvia y atención con responsable) y mejoras del
 * motor agronómico (guardia física B3, nodos compartidos N:M y lecturas atrasadas A3).
 */
@ExtendWith(MockitoExtension.class)
class MotorAgronomicoB2A3UnitTest {

    @Mock private PlantillaUmbralRepository plantillaRepo;
    @Mock private UmbralRepository umbralRepo;
    @Mock private AlertaRepository alertaRepo;
    @Mock private CultivoRepository cultivoRepo;
    @Mock private NotificacionUsuarioRepository notificacionRepo;
    @Mock private UsuarioCultivoRepository accesoRepo;
    @Mock private UsuarioRepository usuarioRepo;
    @Mock private AuditoriaService auditoriaService;

    private AlertasService alertasService;

    @BeforeEach
    void setUp() {
        alertasService = new AlertasService(
                alertaRepo,
                umbralRepo,
                cultivoRepo,
                notificacionRepo,
                accesoRepo,
                usuarioRepo,
                auditoriaService,
                BigDecimal.valueOf(10),
                BigDecimal.valueOf(25),
                60L);
    }

    // ==================== 1. Plantillas de umbrales (B2) ====================

    @ParameterizedTest
    @CsvSource({
            "Mango Kent, mango",
            "Limón, limon",
            "Plátano, banano",
            "Arroz, arroz",
            "Papa, papa"
    })
    @DisplayName("PlantillaUmbralService aplica plantillas para los 5 cultivos con fuentes MIDAGRI/FAO y audita")
    void aplicaPlantillaParaLosCincoCultivosYAudita(String tipoIngresado, String claveCanonica) {
        assertEquals(claveCanonica, NormalizadorCultivo.normalizar(tipoIngresado));

        TipoSensor temp = tipoSensor(2, "temperatura_ambiente", "°C");
        TipoSensor humAmb = tipoSensor(3, "humedad_ambiente", "%");
        TipoSensor ph = tipoSensor(4, "ph_suelo", "pH");

        List<PlantillaUmbral> filas = List.of(
                plantilla(claveCanonica, temp, "16", "32", "MIDAGRI Ficha Técnica"),
                plantilla(claveCanonica, humAmb, "65", "100", "MIDAGRI Ficha Técnica"),
                plantilla(claveCanonica, ph, "5.5", "7.5", "FAO Ecocrop"));

        Cultivo cultivo = cultivo(10, "Parcela " + tipoIngresado, tipoIngresado, "Piura");
        DispositivoIoT nodo = new DispositivoIoT();
        nodo.setIdDispositivo(50);
        cultivo.getDispositivos().add(nodo);

        AlertasService mockAlertas = mock(AlertasService.class);
        PlantillaUmbralService service = new PlantillaUmbralService(
                plantillaRepo, umbralRepo, mockAlertas, auditoriaService);

        when(plantillaRepo.findByTipoCultivoOrderByTipoSensorNombreTipo(claveCanonica)).thenReturn(filas);
        when(umbralRepo.findByCultivoIdCultivo(10)).thenReturn(List.of());

        int creados = service.aplicar(cultivo, "admin@agropiura.com");

        assertEquals(3, creados);
        verify(umbralRepo).saveAll(anyCollection());
        verify(mockAlertas).invalidarCacheUmbrales(50);
        verify(auditoriaService).registrarPorCorreo(
                eq("admin@agropiura.com"),
                eq(PlantillaUmbralService.ACCION_PLANTILLA_APLICADA),
                eq(AuditoriaService.ENTIDAD_CULTIVO),
                eq(10),
                contains(claveCanonica));
    }

    @Test
    @DisplayName("PlantillaUmbralService es idempotente y no sobrescribe umbrales ya configurados")
    void aplicarPlantillaNoSobrescribeUmbralesExistentes() {
        TipoSensor temp = tipoSensor(2, "temperatura_ambiente", "°C");
        TipoSensor ph = tipoSensor(4, "ph_suelo", "pH");
        Cultivo cultivo = cultivo(11, "Parcela Mango", "mango", "Tambogrande");

        Umbral existente = umbral(100, cultivo, temp, "18", "30");
        when(plantillaRepo.findByTipoCultivoOrderByTipoSensorNombreTipo("mango")).thenReturn(List.of(
                plantilla("mango", temp, "16", "32", "MIDAGRI Ficha N° 08"),
                plantilla("mango", ph, "5.5", "7.5", "MIDAGRI Ficha N° 08")));
        when(umbralRepo.findByCultivoIdCultivo(11)).thenReturn(List.of(existente));

        PlantillaUmbralService service = new PlantillaUmbralService(
                plantillaRepo, umbralRepo, alertasService, auditoriaService);

        int creados = service.aplicar(cultivo, "admin@agropiura.com");

        assertEquals(1, creados);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Umbral>> captor = ArgumentCaptor.forClass(List.class);
        verify(umbralRepo).saveAll(captor.capture());
        assertEquals(1, captor.getValue().size());
        assertEquals("ph_suelo", captor.getValue().get(0).getTipoSensor().getNombreTipo());
    }

    @Test
    @DisplayName("PlantillaUmbralService devuelve 0 y no audita para cultivos sin plantilla")
    void cultivoSinPlantillaNoCreaUmbralesNiAudita() {
        Cultivo uva = cultivo(12, "Parcela Uva", "uva", "Piura");
        when(plantillaRepo.findByTipoCultivoOrderByTipoSensorNombreTipo("uva")).thenReturn(List.of());

        PlantillaUmbralService service = new PlantillaUmbralService(
                plantillaRepo, umbralRepo, alertasService, auditoriaService);

        int creados = service.aplicar(uva, "admin@agropiura.com");

        assertEquals(0, creados);
        verify(umbralRepo, never()).saveAll(any());
        verify(auditoriaService, never()).registrarPorCorreo(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("El recurso plantillas-umbral.csv contiene exactamente 15 filas válidas con fuentes MIDAGRI/FAO")
    void csvDePlantillasTieneQuinceFilasConFuentesReales() throws Exception {
        ClassPathResource csv = new ClassPathResource("plantillas-umbral.csv");
        int filas = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(csv.getInputStream(), StandardCharsets.UTF_8))) {
            String header = reader.readLine();
            assertNotNull(header);
            String linea;
            while ((linea = reader.readLine()) != null) {
                if (linea.isBlank()) {
                    continue;
                }
                String[] cols = linea.split(";", -1);
                assertTrue(cols.length >= 6);
                assertFalse(cols[4].isBlank(), "Toda plantilla debe citar fuente");
                assertTrue(cols[4].contains("MIDAGRI") || cols[4].contains("FAO"),
                        "Fuente esperada MIDAGRI o FAO: " + cols[4]);
                filas++;
            }
        }
        assertEquals(15, filas);
    }

    // ==================== 2. Recomendaciones y pronóstico de lluvia (B2) ====================

    @ParameterizedTest
    @CsvSource({
            "humedad_suelo, BAJA",
            "humedad_suelo, ALTA",
            "temperatura_ambiente, BAJA",
            "temperatura_ambiente, ALTA",
            "humedad_ambiente, BAJA",
            "humedad_ambiente, ALTA",
            "ph_suelo, BAJA",
            "ph_suelo, ALTA"
    })
    @DisplayName("RecomendacionService entrega texto específico para las 8 combinaciones variable/dirección")
    void recomendacionEspecificaParaLasOchoCombinaciones(String variable, Direccion direccion) {
        ClimaService clima = new ClimaService(ubicacion -> Optional.empty(), 30);
        RecomendacionService service = new RecomendacionService(
                new ClassPathResource("recomendaciones.properties"), clima);

        String rec = service.para(variable, direccion);
        String generica = service.para("variable_desconocida", direccion);

        assertNotNull(rec);
        assertFalse(rec.isBlank());
        assertNotEquals(generica, rec, "Debe existir recomendación específica para " + variable + "." + direccion);
    }

    @Test
    @DisplayName("RecomendacionService añade aviso de lluvia en humedad_suelo baja si hay pronóstico positivo y funciona sin API key")
    void recomendacionAgregaAvisoLluviaSoloConPronosticoPositivo() {
        Cultivo cultivo = cultivo(20, "Mango Tambogrande", "mango", "Tambogrande");
        TipoSensor humSuelo = tipoSensor(1, "humedad_suelo", "%");
        Umbral u = umbral(201, cultivo, humSuelo, "30", "70");
        Lectura l = lectura(301, sensor(10, 1, humSuelo), "18", LocalDateTime.of(2026, 12, 1, 9, 0));
        Alerta alerta = Alerta.abrirEpisodio(l, u, Alerta.DIRECCION_BAJO, Alerta.SEVERIDAD_MODERADA);

        // Con pronóstico de lluvia >= umbral
        ClienteClima conLluvia = new ClienteClima() {
            @Override
            public Optional<com.utp.AgroPiuraIoT.model.dto.ClimaActual> obtener(String ubicacion) {
                return Optional.empty();
            }

            @Override
            public Optional<PronosticoLluvia> pronostico(String ubicacion) {
                return Optional.of(new PronosticoLluvia(true, 0.8, "Lluvia probable"));
            }
        };
        RecomendacionService recConLluvia = new RecomendacionService(
                new ClassPathResource("recomendaciones.properties"), new ClimaService(conLluvia, 30));
        String textoConLluvia = recConLluvia.para(alerta);
        assertTrue(textoConLluvia.toLowerCase().contains("lluvia"),
                "Debe incluir aviso de lluvia: " + textoConLluvia);

        // Sin API key (OpenWeatherCliente real sin clave -> degradación elegante)
        OpenWeatherCliente sinApiKey = new OpenWeatherCliente("", "https://api.openweathermap.org/data/2.5", 0.5, 5000);
        assertTrue(sinApiKey.obtener("Piura").isEmpty());
        assertTrue(sinApiKey.pronostico("Piura").isEmpty());

        RecomendacionService recSinLluvia = new RecomendacionService(
                new ClassPathResource("recomendaciones.properties"), new ClimaService(sinApiKey, 30));
        String textoSinLluvia = recSinLluvia.para(alerta);
        assertFalse(textoSinLluvia.toLowerCase().contains("pronostica lluvia"),
                "No debe avisar lluvia sin pronóstico: " + textoSinLluvia);
    }

    // ==================== 3. Atención con responsable y auditoría (B2) ====================

    @Test
    @DisplayName("marcarAtendida guarda usuarioAtencion, fechaAtencion, comentario y audita ALERTA_ATENDIDA")
    void marcarAtendidaGuardaResponsableFechaComentarioYAudita() {
        Usuario responsable = new Usuario();
        responsable.setIdUsuario(7);
        responsable.setNombre("Ing. Ana Piura");
        responsable.setCorreo("ana@agropiura.com");

        Alerta alerta = new Alerta();
        alerta.setIdAlerta(99);
        alerta.setAtendida(false);

        when(alertaRepo.findById(99)).thenReturn(Optional.of(alerta));
        when(usuarioRepo.findByCorreo("ana@agropiura.com")).thenReturn(Optional.of(responsable));
        when(alertaRepo.save(any(Alerta.class))).thenAnswer(inv -> inv.getArgument(0));

        alertasService.marcarAtendida(99, "ana@agropiura.com", "  Se activó riego por goteo 30 min  ");

        assertTrue(alerta.isAtendida());
        assertEquals(responsable, alerta.getUsuarioAtencion());
        assertNotNull(alerta.getFechaAtencion());
        assertEquals("Se activó riego por goteo 30 min", alerta.getComentario());
        verify(alertaRepo).save(alerta);
        verify(auditoriaService).registrarPorCorreo(
                eq("ana@agropiura.com"),
                eq("ALERTA_ATENDIDA"),
                eq("alerta"),
                eq(99),
                contains("riego por goteo"));
    }

    @Test
    @DisplayName("marcarAtendida rechaza comentarios mayores a 500 caracteres sin modificar la alerta")
    void marcarAtendidaRechazaComentarioMayorA500Caracteres() {
        String muyLargo = "x".repeat(501);

        ReglaNegocioException ex = assertThrows(ReglaNegocioException.class,
                () -> alertasService.marcarAtendida(99, "ana@agropiura.com", muyLargo));

        assertTrue(ex.getMessage().contains("500"));
        verify(alertaRepo, never()).save(any());
        verify(auditoriaService, never()).registrarPorCorreo(any(), any(), any(), any(), any());
    }

    // ==================== 4. Guardia física (B3), N:M y lecturas atrasadas (A3) ====================

    @Test
    @DisplayName("AlertasService.evaluar descarta valores físicamente imposibles (pH 20, -50 °C)")
    void evaluarDescartaValoresFisicamenteImposibles() {
        TipoSensor ph = tipoSensor(4, "ph_suelo", "pH");
        TipoSensor temp = tipoSensor(2, "temperatura_ambiente", "°C");

        Lectura phImposible = lectura(401, sensor(10, 1, ph), "20", LocalDateTime.now());
        Lectura tempImposible = lectura(402, sensor(11, 1, temp), "-50", LocalDateTime.now());

        assertTrue(alertasService.evaluar(phImposible).isEmpty());
        assertTrue(alertasService.evaluar(tempImposible).isEmpty());

        verify(cultivoRepo, never()).findByDispositivosIdDispositivo(anyInt());
        verify(alertaRepo, never()).save(any());
    }

    @Test
    @DisplayName("AlertasService.evaluar evalúa todos los cultivos vinculados a un nodo compartido N:M")
    void evaluarNodoCompartidoAbreAlertasEnAmbosCultivos() {
        TipoSensor humSuelo = tipoSensor(1, "humedad_suelo", "%");
        Cultivo cultivoA = cultivo(1, "Mango A", "mango", "Tambogrande");
        Cultivo cultivoB = cultivo(2, "Limón B", "limon", "Chulucanas");
        Umbral umbralA = umbral(10, cultivoA, humSuelo, "30", "70");
        Umbral umbralB = umbral(20, cultivoB, humSuelo, "40", "80");

        when(cultivoRepo.findByDispositivosIdDispositivo(77)).thenReturn(List.of(cultivoA, cultivoB));
        when(umbralRepo.findByCultivoIdCultivo(1)).thenReturn(List.of(umbralA));
        when(umbralRepo.findByCultivoIdCultivo(2)).thenReturn(List.of(umbralB));
        when(alertaRepo.findByUmbralIdUmbralAndEstado(anyInt(), any())).thenReturn(List.of());

        Usuario userA = new Usuario();
        userA.setIdUsuario(101);
        Usuario userB = new Usuario();
        userB.setIdUsuario(102);
        UsuarioCultivo ucA = new UsuarioCultivo();
        ucA.setUsuario(userA);
        UsuarioCultivo ucB = new UsuarioCultivo();
        ucB.setUsuario(userB);
        when(accesoRepo.findByCultivoIdCultivo(1)).thenReturn(List.of(ucA));
        when(accesoRepo.findByCultivoIdCultivo(2)).thenReturn(List.of(ucB));

        AtomicInteger ids = new AtomicInteger(1000);
        when(alertaRepo.save(any(Alerta.class))).thenAnswer(inv -> {
            Alerta a = inv.getArgument(0);
            if (a.getIdAlerta() == null) {
                a.setIdAlerta(ids.incrementAndGet());
            }
            return a;
        });

        Lectura lectura = lectura(500, sensor(1, 77, humSuelo), "25", LocalDateTime.of(2026, 12, 1, 10, 0));

        Optional<Alerta> resultado = alertasService.evaluar(lectura);

        assertTrue(resultado.isPresent());
        ArgumentCaptor<Alerta> captor = ArgumentCaptor.forClass(Alerta.class);
        verify(alertaRepo, times(2)).save(captor.capture());
        Set<Integer> cultivosAlertados = Set.of(
                captor.getAllValues().get(0).getUmbral().getCultivo().getIdCultivo(),
                captor.getAllValues().get(1).getUmbral().getCultivo().getIdCultivo());
        assertEquals(Set.of(1, 2), cultivosAlertados);
        verify(notificacionRepo, times(2)).save(any(NotificacionUsuario.class));
    }

    @Test
    @DisplayName("Lectura atrasada (A3) no reabre episodio ya cerrado ni cierra un episodio posterior")
    void lecturaAtrasadaNoReabreEpisodioCerradoNiCierraEpisodioPosterior() {
        TipoSensor humSuelo = tipoSensor(1, "humedad_suelo", "%");
        Cultivo cultivo = cultivo(5, "Arroz", "arroz", "Piura");
        Umbral umbral = umbral(55, cultivo, humSuelo, "30", "70");

        when(cultivoRepo.findByDispositivosIdDispositivo(88)).thenReturn(List.of(cultivo));
        when(umbralRepo.findByCultivoIdCultivo(5)).thenReturn(List.of(umbral));

        // Caso 1: episodio cerrado a las 10:30, llega lectura atrasada fuera de rango de las 10:15
        Alerta cerrada = new Alerta();
        cerrada.setIdAlerta(700);
        cerrada.setEstado(Alerta.ESTADO_CERRADA);
        cerrada.setFechaAlerta(LocalDateTime.of(2026, 12, 1, 10, 0));
        cerrada.setFechaCierre(LocalDateTime.of(2026, 12, 1, 10, 30));

        when(alertaRepo.findByUmbralIdUmbralAndEstado(55, Alerta.ESTADO_ABIERTA)).thenReturn(List.of());
        when(alertaRepo.findByUmbralIdUmbralAndEstado(55, Alerta.ESTADO_CERRADA)).thenReturn(List.of(cerrada));

        Lectura atrasadaFueraRango = lectura(601, sensor(2, 88, humSuelo), "15",
                LocalDateTime.of(2026, 12, 1, 10, 15));
        assertTrue(alertasService.evaluar(atrasadaFueraRango).isEmpty());
        verify(alertaRepo, never()).save(any());

        // Caso 2: episodio abierto a las 11:00, llega lectura atrasada en rango de las 10:50
        Alerta abiertaPosterior = new Alerta();
        abiertaPosterior.setIdAlerta(701);
        abiertaPosterior.setEstado(Alerta.ESTADO_ABIERTA);
        abiertaPosterior.setFechaAlerta(LocalDateTime.of(2026, 12, 1, 11, 0));

        when(alertaRepo.findByUmbralIdUmbralAndEstado(55, Alerta.ESTADO_ABIERTA))
                .thenReturn(List.of(abiertaPosterior));

        Lectura atrasadaEnRango = lectura(602, sensor(2, 88, humSuelo), "50",
                LocalDateTime.of(2026, 12, 1, 10, 50));
        assertTrue(alertasService.evaluar(atrasadaEnRango).isEmpty());
        assertEquals(Alerta.ESTADO_ABIERTA, abiertaPosterior.getEstado());
        assertNull(abiertaPosterior.getFechaCierre());
        verify(alertaRepo, never()).save(any());
    }

    // ==================== 5. Controladores (CultivoController & AlertaController) ====================

    @Test
    @DisplayName("CultivoController informa cuántos umbrales y fuente se aplicaron al crear con plantilla")
    void cultivoControllerMuestraFlashConCantidadYFuenteDePlantilla() {
        CultivoService mockCultivos = mock(CultivoService.class);
        CultivoController controller = new CultivoController(
                mockCultivos, mock(NodoService.class), mock(SimuladorService.class),
                mock(PermisosCultivo.class), auditoriaService);

        CultivoForm form = new CultivoForm("Mango Sur", "mango", "Chulucanas",
                new BigDecimal("3.0"), null, null);
        Cultivo creado = cultivo(42, "Mango Sur", "mango", "Chulucanas");
        when(mockCultivos.crear(form, "admin@agropiura.com", true))
                .thenReturn(new CultivoService.ResultadoCreacion(creado, 3, "MIDAGRI Ficha N° 08"));

        Authentication auth = new UsernamePasswordAuthenticationToken("admin@agropiura.com", "n/a");
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();

        String vista = controller.crear(form, new BeanPropertyBindingResult(form, "form"),
                true, auth, new ExtendedModelMap(), flash);

        assertEquals("redirect:/cultivos/42", vista);
        String mensaje = String.valueOf(flash.getFlashAttributes().get("mensaje"));
        assertTrue(mensaje.contains("3 umbrales"));
        assertTrue(mensaje.contains("MIDAGRI"));
    }

    @Test
    @DisplayName("AlertaController expone recomendaciones y delega comentario y responsable al atender")
    void alertaControllerExponeRecomendacionesYAtiendeConComentario() {
        AlertasService mockAlertas = mock(AlertasService.class);
        NodoService mockNodos = mock(NodoService.class);
        RecomendacionService recService = new RecomendacionService(
                new ClassPathResource("recomendaciones.properties"),
                new ClimaService(u -> Optional.empty(), 30));

        Cultivo cultivo = cultivo(1, "Limón", "limon", "Piura");
        TipoSensor temp = tipoSensor(2, "temperatura_ambiente", "°C");
        Umbral u = umbral(10, cultivo, temp, "23", "30");
        Lectura l = lectura(100, sensor(1, 1, temp), "35", LocalDateTime.now());
        Alerta a = Alerta.abrirEpisodio(l, u, Alerta.DIRECCION_ALTO, Alerta.SEVERIDAD_MODERADA);
        a.setIdAlerta(501);
        NotificacionUsuario n = new NotificacionUsuario();
        n.setIdNotificacion(601);
        n.setAlerta(a);

        when(mockAlertas.listarParaPaginado("admin@agropiura.com", 0))
                .thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(a)));
        when(mockAlertas.notificacionesDe("admin@agropiura.com")).thenReturn(List.of(n));
        when(mockNodos.listarAlertasNodoPara("admin@agropiura.com")).thenReturn(List.of());

        AlertaController controller = new AlertaController(mockAlertas, mockNodos, recService);
        Authentication auth = new UsernamePasswordAuthenticationToken("admin@agropiura.com", "n/a");
        ExtendedModelMap model = new ExtendedModelMap();

        assertEquals("alertas/lista", controller.lista(auth, model));
        @SuppressWarnings("unchecked")
        Map<Integer, String> recs = (Map<Integer, String>) model.get("recomendaciones");
        assertNotNull(recs);
        assertTrue(recs.containsKey(501));
        assertFalse(recs.get(501).isBlank());

        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        assertEquals("redirect:/alertas", controller.marcarAtendida(501, "Revisado en campo", auth, flash));
        verify(mockAlertas).marcarAtendida(501, "admin@agropiura.com", "Revisado en campo");
    }

    // ==================== Helpers ====================

    private static TipoSensor tipoSensor(int id, String nombre, String unidad) {
        TipoSensor t = new TipoSensor();
        t.setIdTipoSensor(id);
        t.setNombreTipo(nombre);
        t.setUnidadMedida(unidad);
        return t;
    }

    private static Cultivo cultivo(int id, String nombre, String tipo, String ubicacion) {
        Cultivo c = new Cultivo();
        c.setIdCultivo(id);
        c.setNombre(nombre);
        c.setTipoCultivo(tipo);
        c.setUbicacion(ubicacion);
        return c;
    }

    private static Umbral umbral(int id, Cultivo cultivo, TipoSensor tipo, String min, String max) {
        Umbral u = new Umbral();
        u.setIdUmbral(id);
        u.setCultivo(cultivo);
        u.setTipoSensor(tipo);
        u.setValorMinimo(new BigDecimal(min));
        u.setValorMaximo(new BigDecimal(max));
        return u;
    }

    private static Sensor sensor(int idSensor, int idDispositivo, TipoSensor tipo) {
        DispositivoIoT d = new DispositivoIoT();
        d.setIdDispositivo(idDispositivo);
        Sensor s = new Sensor();
        s.setIdSensor(idSensor);
        s.setDispositivo(d);
        s.setTipoSensor(tipo);
        return s;
    }

    private static Lectura lectura(int id, Sensor sensor, String valor, LocalDateTime fecha) {
        Lectura l = new Lectura();
        l.setIdLectura(id);
        l.setSensor(sensor);
        l.setValor(new BigDecimal(valor));
        l.setFechaHora(fecha);
        return l;
    }

    private static PlantillaUmbral plantilla(String cultivo, TipoSensor tipo,
                                             String min, String max, String fuente) {
        PlantillaUmbral p = new PlantillaUmbral();
        p.setTipoCultivo(cultivo);
        p.setTipoSensor(tipo);
        p.setValorMinimo(new BigDecimal(min));
        p.setValorMaximo(new BigDecimal(max));
        p.setFuente(fuente);
        p.setUrlFuente("https://repositorio.midagri.gob.pe");
        return p;
    }
}
