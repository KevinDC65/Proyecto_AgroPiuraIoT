package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.controller.HistoricoController;
import com.utp.AgroPiuraIoT.controller.ReporteController;
import com.utp.AgroPiuraIoT.model.dto.DashboardResumen;
import com.utp.AgroPiuraIoT.model.dto.DashboardResumen.CultivoEstado;
import com.utp.AgroPiuraIoT.model.dto.ResumenVariable;
import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.repository.AlertaRepository;
import com.utp.AgroPiuraIoT.repository.CultivoRepository;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.service.AuditoriaService;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.DashboardService;
import com.utp.AgroPiuraIoT.service.HistoricoService;
import com.utp.AgroPiuraIoT.service.NodoService;
import com.utp.AgroPiuraIoT.service.ReporteService;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.ui.ConcurrentModel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verificación matemática determinista de los indicadores de gestión (D2) y
 * optimización de consultas / reporte auditado (D3), sin requerir base de datos.
 */
@ExtendWith(MockitoExtension.class)
class IndicadoresD2D3Test {

    @Mock
    private CultivoRepository cultivoRepository;
    @Mock
    private LecturaRepository lecturaRepository;
    @Mock
    private AlertaRepository alertaRepository;
    @Mock
    private UmbralRepository umbralRepository;
    @Mock
    private NodoService nodoService;
    @Mock
    private CultivoService cultivoService;
    @Mock
    private AuditoriaService auditoriaService;

    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 11, 20, 12, 0);

    @Test
    void dashboardCalculaTresKpisConPrecisionYConsultasEnLote() {
        DashboardService service = new DashboardService(
                cultivoRepository, lecturaRepository, alertaRepository, umbralRepository, nodoService);

        TipoSensor tipoHumedad = tipo(1, "humedad_suelo", "%");
        TipoSensor tipoTemp = tipo(2, "temperatura_ambiente", "°C");
        TipoSensor tipoPh = tipo(3, "ph_suelo", "pH");

        // Dispositivos:
        // #10 activo en línea (Cultivo 1)
        // #11 activo sin conexión (Cultivo 1)
        // #12 inactivo (Cultivo 1 - NO entra al denominador de disponibilidad)
        // #20 activo en línea (Cultivo 2)
        DispositivoIoT d10 = dispositivo(10, DispositivoIoT.ESTADO_ACTIVO, AHORA.minusMinutes(5));
        DispositivoIoT d11 = dispositivo(11, DispositivoIoT.ESTADO_ACTIVO, AHORA.minusHours(3));
        DispositivoIoT d12 = dispositivo(12, DispositivoIoT.ESTADO_INACTIVO, AHORA.minusMinutes(2));
        DispositivoIoT d20 = dispositivo(20, DispositivoIoT.ESTADO_ACTIVO, AHORA.minusMinutes(10));

        Cultivo mango = cultivo(1, "Mango Chulucanas", Set.of(d10, d11, d12));
        Cultivo limon = cultivo(2, "Limón Tambogrande", Set.of(d20));

        when(cultivoRepository.buscarPorUsuario("prod@piura.pe")).thenReturn(List.of(mango, limon));
        when(nodoService.estaEnLinea(d10, AHORA)).thenReturn(true);
        when(nodoService.estaEnLinea(d11, AHORA)).thenReturn(false);
        when(nodoService.estaEnLinea(d12, AHORA)).thenReturn(false);
        when(nodoService.estaEnLinea(d20, AHORA)).thenReturn(true);

        // Umbrales: Mango solo tiene humedad [35, 80] (NO tiene pH); Limón solo tiene temperatura [15, 32]
        Umbral uMangoHum = umbral(100, mango, tipoHumedad, "35", "80");
        Umbral uLimonTemp = umbral(101, limon, tipoTemp, "15", "32");
        when(umbralRepository.findByCultivoIdCultivoIn(List.of(1, 2))).thenReturn(List.of(uMangoHum, uLimonTemp));

        // Alertas abiertas: 1 en Mango, 0 en Limón
        when(alertaRepository.contarPorCultivosYEstado(List.of(1, 2), Alerta.ESTADO_ABIERTA))
                .thenReturn(List.<Object[]>of(new Object[]{1, 1L}));

        // Alertas cerradas: 45 min y 135 min -> promedio exacto = 90.0 min ("1 h 30 min")
        Alerta cerr1 = alertaCerrada(uMangoHum, AHORA.minusDays(2), AHORA.minusDays(2).plusMinutes(45));
        Alerta cerr2 = alertaCerrada(uLimonTemp, AHORA.minusDays(1), AHORA.minusDays(1).plusMinutes(135));
        Alerta abiertaIgnorada = new Alerta();
        abiertaIgnorada.setEstado(Alerta.ESTADO_ABIERTA);
        abiertaIgnorada.setFechaAlerta(AHORA.minusHours(1));
        when(alertaRepository.buscarCerradasPorCultivos(List.of(1, 2)))
                .thenReturn(List.of(cerr1, cerr2, abiertaIgnorada));

        Sensor s10Hum = sensor(101, d10, tipoHumedad);
        Sensor s10Ph = sensor(102, d10, tipoPh);
        Sensor s20Temp = sensor(201, d20, tipoTemp);

        // Últimas lecturas (en lote)
        Lectura ultMangoHum = lectura(1, s10Hum, "50.00", AHORA.minusMinutes(5));
        Lectura ultLimonTemp = lectura(2, s20Temp, "28.50", AHORA.minusMinutes(10));
        when(lecturaRepository.buscarUltimasPorDispositivos(anyCollection()))
                .thenReturn(List.of(ultMangoHum, ultLimonTemp));

        // Lecturas últimos 7 días:
        // Mango: 3 humedad en rango (40, 50, 80) + 1 humedad fuera (20) + 2 pH sin umbral (ignoradas) => 3/4 = 75.0%
        // Limón: 2 temperatura en rango (25, 28.5) => 2/2 = 100.0%
        // Global: (3 + 2) / (4 + 2) = 5/6 = 83.3%
        when(lecturaRepository.buscarPorDispositivosDesde(anyCollection(), eq(AHORA.minusDays(7))))
                .thenReturn(List.of(
                        lectura(10, s10Hum, "40.00", AHORA.minusDays(3)),
                        lectura(11, s10Hum, "50.00", AHORA.minusDays(2)),
                        lectura(12, s10Hum, "80.00", AHORA.minusDays(1)),
                        lectura(13, s10Hum, "20.00", AHORA.minusHours(6)),
                        lectura(14, s10Ph, "6.50", AHORA.minusDays(1)),
                        lectura(15, s10Ph, "9.00", AHORA.minusHours(2)),
                        lectura(16, s20Temp, "25.00", AHORA.minusDays(2)),
                        lectura(17, s20Temp, "28.50", AHORA.minusMinutes(10))
                ));

        DashboardResumen resumen = service.resumen("prod@piura.pe", AHORA);

        // KPI 1: % en rango 7d
        assertEquals(new BigDecimal("83.3"), resumen.porcentajeEnRango7d());
        // KPI 2: Tiempo medio de cierre de alertas
        assertEquals(new BigDecimal("90.0"), resumen.tiempoMedioCierreMinutos());
        assertEquals("1 h 30 min", resumen.tiempoMedioCierreTexto());
        // KPI 3: Disponibilidad de nodos (2 en línea de 3 activos = 66.7%; total asignados = 4)
        assertEquals(2L, resumen.nodosEnLinea());
        assertEquals(3L, resumen.nodosActivos());
        assertEquals(4L, resumen.nodosTotal());
        assertEquals(new BigDecimal("66.7"), resumen.disponibilidadNodos());

        // Estado por cultivo
        assertEquals(2, resumen.cultivos().size());
        CultivoEstado estadoMango = resumen.cultivos().get(0);
        assertEquals("ALERTA", estadoMango.estado());
        assertEquals(new BigDecimal("75.0"), estadoMango.porcentajeEnRango7d());
        assertEquals(1, estadoMango.nodosEnLinea());
        assertEquals(2, estadoMango.nodosActivos());
        assertEquals(3, estadoMango.nodosTotal());
        assertEquals(new BigDecimal("50.0"), estadoMango.disponibilidadNodos());

        CultivoEstado estadoLimon = resumen.cultivos().get(1);
        assertEquals("NORMAL", estadoLimon.estado());
        assertEquals(new BigDecimal("100.0"), estadoLimon.porcentajeEnRango7d());
        assertEquals(new BigDecimal("100.0"), estadoLimon.disponibilidadNodos());

        // Verificación D3: exactamente 1 consulta por lote de cada tipo (sin N+1)
        verify(alertaRepository, times(1)).contarPorCultivosYEstado(anyCollection(), eq(Alerta.ESTADO_ABIERTA));
        verify(alertaRepository, times(1)).buscarCerradasPorCultivos(anyCollection());
        verify(umbralRepository, times(1)).findByCultivoIdCultivoIn(anyCollection());
        verify(lecturaRepository, times(1)).buscarUltimasPorDispositivos(anyCollection());
        verify(lecturaRepository, times(1)).buscarPorDispositivosDesde(anyCollection(), eq(AHORA.minusDays(7)));
        verify(alertaRepository, never()).countByUmbralCultivoIdCultivoAndEstado(any(), any());
        verify(lecturaRepository, never()).findFirstBySensorIdSensorOrderByFechaHoraDesc(any());
    }

    @Test
    void dashboardSinDatosDevuelveNullsYSinDatos() {
        DashboardService service = new DashboardService(
                cultivoRepository, lecturaRepository, alertaRepository, umbralRepository, nodoService);

        when(cultivoRepository.buscarPorUsuario("nuevo@piura.pe")).thenReturn(List.of());

        DashboardResumen resumen = service.resumen("nuevo@piura.pe", AHORA);

        assertEquals(0L, resumen.cultivosActivos());
        assertNull(resumen.porcentajeEnRango7d());
        assertNull(resumen.tiempoMedioCierreMinutos());
        assertEquals("Sin datos", resumen.tiempoMedioCierreTexto());
        assertNull(resumen.disponibilidadNodos());
        verify(lecturaRepository, never()).buscarUltimasPorDispositivos(anyCollection());
    }

    @Test
    void formateoDuracionCubreTodosLosRangos() {
        assertEquals("Sin datos", DashboardService.formatearDuracionMinutos(null));
        assertEquals("< 1 min", DashboardService.formatearDuracionMinutos(new BigDecimal("0.5")));
        assertEquals("42 min", DashboardService.formatearDuracionMinutos(new BigDecimal("42.0")));
        assertEquals("1 h", DashboardService.formatearDuracionMinutos(new BigDecimal("60.0")));
        assertEquals("1 h 30 min", DashboardService.formatearDuracionMinutos(new BigDecimal("90.0")));
        assertEquals("1 d 1 h", DashboardService.formatearDuracionMinutos(new BigDecimal("1500.0")));
    }

    @Test
    void tendenciaClasificaSubeBajaEstableYSinReferencia() {
        var sube = HistoricoService.calcularTendencia(new BigDecimal("55.00"), new BigDecimal("50.00"));
        assertEquals(ResumenVariable.TENDENCIA_SUBE, sube.tendencia());
        assertEquals(new BigDecimal("10.0"), sube.deltaPorcentaje());

        var baja = HistoricoService.calcularTendencia(new BigDecimal("27.00"), new BigDecimal("30.00"));
        assertEquals(ResumenVariable.TENDENCIA_BAJA, baja.tendencia());
        assertEquals(new BigDecimal("-10.0"), baja.deltaPorcentaje());

        var estable = HistoricoService.calcularTendencia(new BigDecimal("50.80"), new BigDecimal("50.00"));
        assertEquals(ResumenVariable.TENDENCIA_ESTABLE, estable.tendencia());
        assertEquals(new BigDecimal("1.6"), estable.deltaPorcentaje());

        var limiteExacto = HistoricoService.calcularTendencia(new BigDecimal("51.00"), new BigDecimal("50.00"));
        assertEquals(ResumenVariable.TENDENCIA_ESTABLE, limiteExacto.tendencia());
        assertEquals(new BigDecimal("2.0"), limiteExacto.deltaPorcentaje());

        var sinRef = HistoricoService.calcularTendencia(new BigDecimal("50.00"), null);
        assertEquals(ResumenVariable.TENDENCIA_SIN_REFERENCIA, sinRef.tendencia());
        assertNull(sinRef.deltaPorcentaje());
    }

    @Test
    void historicoCargarVistaEliminaDobleConsultaYCalculaTendenciaEnMemoriaSinFiltro() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository);

        DispositivoIoT d = dispositivo(5, DispositivoIoT.ESTADO_ACTIVO, AHORA);
        TipoSensor hum = tipo(1, "humedad_suelo", "%");
        TipoSensor temp = tipo(2, "temperatura_ambiente", "°C");
        TipoSensor ph = tipo(3, "ph_suelo", "pH");
        TipoSensor cond = tipo(4, "conductividad", "mS/cm");

        Sensor sHum = sensor(1, d, hum);
        Sensor sTemp = sensor(2, d, temp);
        Sensor sPh = sensor(3, d, ph);
        Sensor sCond = sensor(4, d, cond);

        // Últimos 7 días vs 7 días previos (todo dentro del histórico sin filtro):
        // humedad: previa=40 -> actual=50 (+25.0% SUBE)
        // temp:    previa=30 -> actual=24 (-20.0% BAJA)
        // ph:      previa=6.50 -> actual=6.55 (+0.8% ESTABLE)
        // cond:    sin lecturas en semana previa (SIN_REFERENCIA)
        List<Lectura> todas = List.of(
                lectura(1, sHum, "50.00", AHORA.minusDays(1)),
                lectura(2, sHum, "40.00", AHORA.minusDays(10)),
                lectura(3, sTemp, "24.00", AHORA.minusDays(2)),
                lectura(4, sTemp, "30.00", AHORA.minusDays(9)),
                lectura(5, sPh, "6.55", AHORA.minusDays(1)),
                lectura(6, sPh, "6.50", AHORA.minusDays(8)),
                lectura(7, sCond, "1.20", AHORA.minusDays(1))
        );

        when(lecturaRepository.buscarPorCultivo(10)).thenReturn(todas);
        when(umbralRepository.findByCultivoIdCultivo(10)).thenReturn(List.of());

        HistoricoService.VistaHistorico vista = service.cargarVista(10, null, null, AHORA);

        assertEquals(7, vista.puntos().size());
        assertEquals(4, vista.resumen().size());

        ResumenVariable rCond = buscarPorVariable(vista.resumen(), "conductividad");
        assertEquals(ResumenVariable.TENDENCIA_SIN_REFERENCIA, rCond.tendencia());
        assertNull(rCond.deltaPorcentaje());

        ResumenVariable rHum = buscarPorVariable(vista.resumen(), "humedad_suelo");
        assertEquals(ResumenVariable.TENDENCIA_SUBE, rHum.tendencia());
        assertEquals(new BigDecimal("25.0"), rHum.deltaPorcentaje());
        assertEquals("↑ Sube", rHum.etiquetaTendencia());

        ResumenVariable rPh = buscarPorVariable(vista.resumen(), "ph_suelo");
        assertEquals(ResumenVariable.TENDENCIA_ESTABLE, rPh.tendencia());
        assertEquals("→ Estable", rPh.etiquetaTendencia());

        ResumenVariable rTemp = buscarPorVariable(vista.resumen(), "temperatura_ambiente");
        assertEquals(ResumenVariable.TENDENCIA_BAJA, rTemp.tendencia());
        assertEquals(new BigDecimal("-20.0"), rTemp.deltaPorcentaje());
        assertEquals("↓ Baja", rTemp.etiquetaTendencia());

        // D3: exactamente UNA consulta de lecturas y UNA de umbrales (sin doble consulta)
        verify(lecturaRepository, times(1)).buscarPorCultivo(10);
        verify(umbralRepository, times(1)).findByCultivoIdCultivo(10);
        verify(lecturaRepository, never()).buscarPorCultivoYRango(any(), any(), any());
    }

    @Test
    void historicoConRangoConsultaVentanaPreviaDeSieteDias() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository);

        DispositivoIoT d = dispositivo(5, DispositivoIoT.ESTADO_ACTIVO, AHORA);
        TipoSensor hum = tipo(1, "humedad_suelo", "%");
        Sensor sHum = sensor(1, d, hum);

        LocalDate desde = LocalDate.of(2026, 11, 10);
        LocalDate hasta = LocalDate.of(2026, 11, 16);

        when(lecturaRepository.buscarPorCultivoYRango(10, desde.atStartOfDay(), hasta.atTime(LocalTime.MAX)))
                .thenReturn(List.of(lectura(1, sHum, "60.00", LocalDateTime.of(2026, 11, 12, 10, 0))));
        when(lecturaRepository.buscarPorCultivoYRango(
                10, desde.minusDays(7).atStartOfDay(), desde.minusDays(1).atTime(LocalTime.MAX)))
                .thenReturn(List.of(lectura(2, sHum, "50.00", LocalDateTime.of(2026, 11, 5, 10, 0))));
        when(umbralRepository.findByCultivoIdCultivo(10)).thenReturn(List.of());

        List<ResumenVariable> resumen = service.resumen(10, desde, hasta, AHORA);

        assertEquals(1, resumen.size());
        assertEquals(ResumenVariable.TENDENCIA_SUBE, resumen.get(0).tendencia());
        assertEquals(new BigDecimal("20.0"), resumen.get(0).deltaPorcentaje());
    }

    @Test
    void historicoControllerUsaCargarVistaSinDobleConsulta() {
        HistoricoService mockHistorico = mock(HistoricoService.class);
        HistoricoController controller = new HistoricoController(mockHistorico, cultivoService);

        Cultivo cultivo = cultivo(7, "Banano Sullana", Set.of());
        when(cultivoService.buscar(7)).thenReturn(cultivo);
        when(mockHistorico.cargarVista(7, null, null))
                .thenReturn(new HistoricoService.VistaHistorico(List.of(), List.of(), List.of(), List.of()));

        ConcurrentModel model = new ConcurrentModel();
        String vista = controller.vista(7, null, null, model);

        assertEquals("historico/lista", vista);
        verify(mockHistorico, times(1)).cargarVista(7, null, null);
        verify(mockHistorico, never()).puntos(any(), any(), any());
        verify(mockHistorico, never()).resumen(any(), any(), any());
    }

    @Test
    void reporteServiceGeneraExcelYRegistraAuditoriaYControllerExigePermiso() throws Exception {
        HistoricoService historicoReal = new HistoricoService(lecturaRepository, umbralRepository);
        ReporteService reporteService = new ReporteService(
                cultivoService, historicoReal, lecturaRepository, alertaRepository, nodoService, auditoriaService);
        ReporteController controller = new ReporteController(reporteService);

        Cultivo cultivo = cultivo(10, "Mango San Lorenzo", Set.of());
        when(cultivoService.buscar(10)).thenReturn(cultivo);
        when(lecturaRepository.buscarPorCultivo(10)).thenReturn(List.of());
        when(umbralRepository.findByCultivoIdCultivo(10)).thenReturn(List.of());
        when(alertaRepository.findByUmbralCultivoIdCultivoOrderByFechaAlertaDesc(10)).thenReturn(List.of());

        Authentication auth = mock(Authentication.class);
        when(auth.getName()).thenReturn("admin@agropiura.com");

        ResponseEntity<byte[]> respuesta = controller.reporteCultivo(10, null, null, auth);

        assertEquals(200, respuesta.getStatusCode().value());
        assertNotNull(respuesta.getBody());
        assertTrue(respuesta.getBody().length > 0);
        assertTrue(respuesta.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION)
                .contains("reporte-cultivo-10.xlsx"));

        verify(auditoriaService, times(1)).registrarPorCorreo(
                eq("admin@agropiura.com"),
                eq(ReporteService.ACCION_REPORTE_EXPORTADO),
                eq(ReporteService.ENTIDAD_CULTIVO),
                eq(10),
                any());

        // Verificar que el endpoint declara @PreAuthorize("@permisos.puedeVer(#idCultivo, authentication)")
        Method metodo = ReporteController.class.getMethod(
                "reporteCultivo", Integer.class, LocalDate.class, LocalDate.class, Authentication.class);
        PreAuthorize pre = metodo.getAnnotation(PreAuthorize.class);
        assertNotNull(pre);
        assertEquals("@permisos.puedeVer(#idCultivo, authentication)", pre.value());
    }

    @Test
    void constructoresDeCompatibilidadSiguenFuncionando() {
        CultivoEstado estadoLegacy = new CultivoEstado(
                1, "Mango", new BigDecimal("50"), new BigDecimal("28"),
                "NORMAL", null, null, "EN_LINEA", 1, 2);
        assertEquals(new BigDecimal("50.0"), estadoLegacy.disponibilidadNodos());
        assertNull(estadoLegacy.porcentajeEnRango7d());

        DashboardResumen resumenLegacy = new DashboardResumen(
                1, 0, new BigDecimal("50"), new BigDecimal("28"),
                "hace 5 min", 1, 2, List.of(estadoLegacy));
        assertEquals(new BigDecimal("50.0"), resumenLegacy.disponibilidadNodos());
        assertEquals("Sin datos", resumenLegacy.tiempoMedioCierreTexto());

        ResumenVariable varLegacy = new ResumenVariable(
                "humedad_suelo", "%", new BigDecimal("30"), new BigDecimal("60"),
                new BigDecimal("45"), 3, 0);
        assertEquals(ResumenVariable.TENDENCIA_SIN_REFERENCIA, varLegacy.tendencia());
        assertNull(varLegacy.deltaPorcentaje());
    }

    private static ResumenVariable buscarPorVariable(List<ResumenVariable> lista, String nombre) {
        return lista.stream()
                .filter(r -> nombre.equals(r.variable()))
                .findFirst()
                .orElseThrow();
    }

    private static Cultivo cultivo(Integer id, String nombre, Set<DispositivoIoT> dispositivos) {
        Cultivo c = new Cultivo();
        c.setIdCultivo(id);
        c.setNombre(nombre);
        c.setTipoCultivo("mango");
        c.setUbicacion("Piura");
        c.setDispositivos(new LinkedHashSet<>(dispositivos));
        return c;
    }

    private static DispositivoIoT dispositivo(Integer id, String estado, LocalDateTime ultimaConexion) {
        DispositivoIoT d = new DispositivoIoT();
        d.setIdDispositivo(id);
        d.setEstado(estado);
        d.setUltimaConexion(ultimaConexion);
        return d;
    }

    private static TipoSensor tipo(Integer id, String nombre, String unidad) {
        TipoSensor t = new TipoSensor();
        t.setIdTipoSensor(id);
        t.setNombreTipo(nombre);
        t.setUnidadMedida(unidad);
        return t;
    }

    private static Sensor sensor(Integer id, DispositivoIoT d, TipoSensor t) {
        Sensor s = new Sensor();
        s.setIdSensor(id);
        s.setDispositivo(d);
        s.setTipoSensor(t);
        return s;
    }

    private static Lectura lectura(Integer id, Sensor s, String valor, LocalDateTime fecha) {
        Lectura l = new Lectura();
        l.setIdLectura(id);
        l.setSensor(s);
        l.setValor(new BigDecimal(valor));
        l.setFechaHora(fecha);
        return l;
    }

    private static Umbral umbral(Integer id, Cultivo c, TipoSensor t, String min, String max) {
        Umbral u = new Umbral();
        u.setIdUmbral(id);
        u.setCultivo(c);
        u.setTipoSensor(t);
        u.setValorMinimo(new BigDecimal(min));
        u.setValorMaximo(new BigDecimal(max));
        return u;
    }

    private static Alerta alertaCerrada(Umbral u, LocalDateTime apertura, LocalDateTime cierre) {
        Alerta a = new Alerta();
        a.setUmbral(u);
        a.setEstado(Alerta.ESTADO_CERRADA);
        a.setFechaAlerta(apertura);
        a.setFechaCierre(cierre);
        a.setSeveridad(Alerta.SEVERIDAD_MODERADA);
        a.setDireccion(Alerta.DIRECCION_BAJO);
        return a;
    }
}
