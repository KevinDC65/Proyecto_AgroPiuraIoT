package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.controller.HistoricoController;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.LecturaPunto;
import com.utp.AgroPiuraIoT.model.dto.ResumenVariable;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.repository.AlertaRepository;
import com.utp.AgroPiuraIoT.repository.LecturaDiariaProyeccion;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.HistoricoService;
import com.utp.AgroPiuraIoT.service.ValidadorCoordenadasPiura;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.ui.ConcurrentModel;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias deterministas (sin BD) para D1: paginación del histórico (50 filas),
 * agregación diaria en rangos largos, paginación de alertas y validación de coordenadas Piura.
 */
@ExtendWith(MockitoExtension.class)
class HistoricoEscalableD1UnitTest {

    @Mock
    private LecturaRepository lecturaRepository;
    @Mock
    private UmbralRepository umbralRepository;
    @Mock
    private CultivoService cultivoService;

    private static final LocalDateTime AHORA = LocalDateTime.of(2026, 11, 20, 12, 0);

    // -------------------------------------------------------------------------
    // 1. Paginación del histórico (50 filas por página + conservación de filtros)
    // -------------------------------------------------------------------------

    @Test
    void paginaHistoricoConTamano50EnPagina0YPagina1YConservaFiltros() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository);
        TipoSensor hum = tipo(1, "humedad_suelo", "%");
        Sensor sensor = sensor(10, hum);
        Umbral umbral = umbral(1, hum, "35", "80");

        LocalDate desde = LocalDate.of(2026, 11, 10);
        LocalDate hasta = LocalDate.of(2026, 11, 15);
        LocalDateTime inicio = desde.atStartOfDay();
        LocalDateTime fin = hasta.atTime(LocalTime.MAX);

        Lectura l0 = lectura(100, sensor, "28.00", LocalDateTime.of(2026, 11, 15, 10, 0));
        Lectura l1 = lectura(50, sensor, "52.00", LocalDateTime.of(2026, 11, 12, 10, 0));

        when(umbralRepository.findByCultivoIdCultivo(5)).thenReturn(List.of(umbral));
        when(lecturaRepository.paginarPorCultivoYRango(5, inicio, fin, PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of(l0), PageRequest.of(0, 50), 120));
        when(lecturaRepository.paginarPorCultivoYRango(5, inicio, fin, PageRequest.of(1, 50)))
                .thenReturn(new PageImpl<>(List.of(l1), PageRequest.of(1, 50), 120));

        Page<LecturaPunto> pag0 = service.pagina(5, desde, hasta, 0);
        Page<LecturaPunto> pag1 = service.pagina(5, desde, hasta, 1);

        assertEquals(0, pag0.getNumber());
        assertEquals(3, pag0.getTotalPages());
        assertEquals(120L, pag0.getTotalElements());
        assertTrue(pag0.getContent().get(0).fueraDeRango(), "28% está bajo el mínimo de 35%");

        assertEquals(1, pag1.getNumber());
        assertEquals(52.0, pag1.getContent().get(0).valor(), 0.001);
        assertFalse(pag1.getContent().get(0).fueraDeRango(), "52% está dentro del umbral [35, 80]");

        verify(lecturaRepository, never()).paginarPorCultivo(any(), any());
    }

    @Test
    void paginaNegativaSeNormalizaACeroYPaginaExcedidaAjustaAUltima() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository);
        TipoSensor hum = tipo(1, "humedad_suelo", "%");
        Sensor sensor = sensor(10, hum);
        Lectura l = lectura(1, sensor, "48.00", AHORA);

        when(umbralRepository.findByCultivoIdCultivo(7)).thenReturn(List.of());
        when(lecturaRepository.paginarPorCultivo(7, PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of(l), PageRequest.of(0, 50), 120));
        when(lecturaRepository.paginarPorCultivo(7, PageRequest.of(99, 50)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(99, 50), 120));
        when(lecturaRepository.paginarPorCultivo(7, PageRequest.of(2, 50)))
                .thenReturn(new PageImpl<>(List.of(l), PageRequest.of(2, 50), 120));

        Page<LecturaPunto> negativa = service.pagina(7, null, null, -4);
        Page<LecturaPunto> excedida = service.pagina(7, null, null, 99);

        assertEquals(0, negativa.getNumber());
        assertEquals(2, excedida.getNumber());
        assertEquals(1, excedida.getContent().size());
    }

    @Test
    void paginaRechazaRangoInvertido() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository);
        LocalDate hoy = LocalDate.of(2026, 11, 20);

        assertThrows(ReglaNegocioException.class,
                () -> service.pagina(1, hoy, hoy.minusDays(1), 0));
    }

    @Test
    void controllerNormalizaPaginaNegativaYExponeAtributosDePaginacionYAgregacion() {
        HistoricoService mockHistorico = mock(HistoricoService.class);
        HistoricoController controller = new HistoricoController(mockHistorico, cultivoService);

        Cultivo cultivo = new Cultivo();
        cultivo.setIdCultivo(9);
        cultivo.setNombre("Mango Tambogrande");

        LocalDate desde = LocalDate.of(2026, 10, 1);
        LocalDate hasta = LocalDate.of(2026, 11, 15);
        LecturaPunto punto = new LecturaPunto("2026-11-15", "humedad_suelo", 52.0, "%", false, 45.0, 60.0, 24L);
        Page<LecturaPunto> pagina = new PageImpl<>(List.of(punto), PageRequest.of(1, 50), 120);

        when(cultivoService.buscar(9)).thenReturn(cultivo);
        when(mockHistorico.getDiasAgregacionDiaria()).thenReturn(14L);
        when(mockHistorico.cargarVista(9, desde, hasta, 1))
                .thenReturn(new HistoricoService.VistaHistorico(
                        List.of(punto), List.of(), List.of(), List.of(), pagina, true));
        when(mockHistorico.cargarVista(9, desde, hasta))
                .thenReturn(new HistoricoService.VistaHistorico(
                        List.of(punto), List.of(), List.of(), List.of(),
                        new PageImpl<>(List.of(punto), PageRequest.of(0, 50), 120), true));

        ConcurrentModel modelPag1 = new ConcurrentModel();
        String vista1 = controller.vista(9, desde, hasta, 1, modelPag1);

        assertEquals("historico/lista", vista1);
        assertEquals(desde, modelPag1.getAttribute("desde"));
        assertEquals(hasta, modelPag1.getAttribute("hasta"));
        assertEquals(Boolean.TRUE, modelPag1.getAttribute("agregacionDiaria"));
        assertEquals(14L, modelPag1.getAttribute("diasAgregacionDiaria"));
        assertEquals(pagina, modelPag1.getAttribute("paginaLecturas"));

        ConcurrentModel modelNeg = new ConcurrentModel();
        controller.vista(9, desde, hasta, -5, modelNeg);
        verify(mockHistorico, times(1)).cargarVista(9, desde, hasta);
    }

    // -------------------------------------------------------------------------
    // 2. Agregación diaria en BD para rangos largos (> diasAgregacionDiaria)
    // -------------------------------------------------------------------------

    @Test
    void agregacionDiariaActivadaCuandoRangoSupera14DiasSinCargarLecturasIndividuales() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository, 14L);

        LocalDate desde = LocalDate.of(2026, 10, 15);
        LocalDate hasta = LocalDate.of(2026, 11, 15); // 31 días > 14
        LocalDateTime inicio = desde.atStartOfDay();
        LocalDateTime fin = hasta.atTime(LocalTime.MAX);

        TipoSensor hum = tipo(1, "humedad_suelo", "%");
        Umbral umbral = umbral(1, hum, "40", "75");
        Sensor sensor = sensor(10, hum);

        LecturaDiariaProyeccion diaPrevio = proyeccion(
                LocalDate.of(2026, 11, 5), 1, "humedad_suelo", "%", "40.00", "35.00", "45.00", 20L);
        LecturaDiariaProyeccion diaReciente = proyeccion(
                LocalDate.of(2026, 11, 14), 1, "humedad_suelo", "%", "50.00", "42.00", "58.00", 20L);
        LecturaDiariaProyeccion diaBajo = proyeccion(
                LocalDate.of(2026, 10, 20), 1, "humedad_suelo", "%", "30.00", "25.00", "35.00", 10L);

        when(umbralRepository.findByCultivoIdCultivo(3)).thenReturn(List.of(umbral));
        when(lecturaRepository.paginarPorCultivoYRango(3, inicio, fin, PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(
                        List.of(lectura(1, sensor, "50.00", LocalDateTime.of(2026, 11, 14, 9, 0))),
                        PageRequest.of(0, 50), 50));
        when(lecturaRepository.buscarAgregadoDiario(3, inicio, fin))
                .thenReturn(List.of(diaBajo, diaPrevio, diaReciente));

        HistoricoService.VistaHistorico vista = service.cargarVista(3, desde, hasta, 0, AHORA);

        assertTrue(vista.agregacionDiaria(), "rango de 31 días debe activar agregación diaria");
        assertEquals(3, vista.puntos().size());

        LecturaPunto primero = vista.puntos().get(0);
        assertEquals("2026-10-20", primero.fechaHora());
        assertEquals(30.0, primero.valor(), 0.001);
        assertEquals(25.0, primero.minimo(), 0.001);
        assertEquals(35.0, primero.maximo(), 0.001);
        assertEquals(10L, primero.cantidad());
        assertTrue(primero.fueraDeRango(), "promedio diario 30% está bajo mínimo 40%");

        assertEquals(1, vista.resumen().size());
        ResumenVariable resumen = vista.resumen().get(0);
        assertEquals(new BigDecimal("25.00"), resumen.minimo());
        assertEquals(new BigDecimal("58.00"), resumen.maximo());
        // Promedio ponderado: (30*10 + 40*20 + 50*20) / 50 = 2100 / 50 = 42.00
        assertEquals(new BigDecimal("42.00"), resumen.promedio());
        assertEquals(50L, resumen.total());
        assertEquals(ResumenVariable.TENDENCIA_SUBE, resumen.tendencia());

        // Escalabilidad D1: NO carga todas las lecturas individuales en memoria Java
        verify(lecturaRepository, times(1)).buscarAgregadoDiario(3, inicio, fin);
        verify(lecturaRepository, never()).buscarPorCultivo(any());
        verify(lecturaRepository, never()).buscarPorCultivoYRango(any(), any(), any());
    }

    @Test
    void agregacionDiariaDesactivadaParaRangoCortoHasta14Dias() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository, 14L);

        LocalDate desde = LocalDate.of(2026, 11, 1);
        LocalDate hasta = LocalDate.of(2026, 11, 15); // exactamente 14 días (≤ 14)
        LocalDateTime inicio = desde.atStartOfDay();
        LocalDateTime fin = hasta.atTime(LocalTime.MAX);

        TipoSensor hum = tipo(1, "humedad_suelo", "%");
        Sensor sensor = sensor(10, hum);
        Lectura l = lectura(1, sensor, "55.00", LocalDateTime.of(2026, 11, 10, 8, 30));

        when(umbralRepository.findByCultivoIdCultivo(4)).thenReturn(List.of());
        when(lecturaRepository.paginarPorCultivoYRango(4, inicio, fin, PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of(l), PageRequest.of(0, 50), 1));
        when(lecturaRepository.buscarPorCultivoYRango(4, inicio, fin)).thenReturn(List.of(l));
        when(lecturaRepository.buscarPorCultivoYRango(
                4, desde.minusDays(7).atStartOfDay(), desde.minusDays(1).atTime(LocalTime.MAX)))
                .thenReturn(List.of());

        HistoricoService.VistaHistorico vista = service.cargarVista(4, desde, hasta, 0, AHORA);

        assertFalse(vista.agregacionDiaria(), "rango de 14 días no debe activar agregación diaria");
        assertEquals(1, vista.puntos().size());
        assertEquals("2026-11-10 08:30", vista.puntos().get(0).fechaHora());
        verify(lecturaRepository, never()).buscarAgregadoDiario(any(), any(), any());
    }

    @Test
    void agregacionDiariaSeActivaSinFiltroSiLecturasAbarcanMasDeLosDiasConfigurados() {
        HistoricoService service = new HistoricoService(lecturaRepository, umbralRepository, 7L);

        TipoSensor temp = tipo(2, "temperatura_ambiente", "°C");
        Sensor sensor = sensor(20, temp);
        Lectura antigua = lectura(1, sensor, "24.00", AHORA.minusDays(20));
        Lectura reciente = lectura(2, sensor, "29.00", AHORA);

        LecturaDiariaProyeccion p1 = proyeccion(
                AHORA.minusDays(20).toLocalDate(), 2, "temperatura_ambiente", "°C", "24.00", "24.00", "24.00", 1L);
        LecturaDiariaProyeccion p2 = proyeccion(
                AHORA.toLocalDate(), 2, "temperatura_ambiente", "°C", "29.00", "29.00", "29.00", 1L);

        when(umbralRepository.findByCultivoIdCultivo(8)).thenReturn(List.of());
        when(lecturaRepository.paginarPorCultivo(8, PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of(reciente, antigua), PageRequest.of(0, 50), 2));
        when(lecturaRepository.buscarPorCultivo(8)).thenReturn(List.of(reciente, antigua));
        when(lecturaRepository.buscarAgregadoDiario(eq(8), any(), any())).thenReturn(List.of(p1, p2));

        HistoricoService.VistaHistorico vista = service.cargarVista(8, null, null, 0, AHORA);

        assertTrue(vista.agregacionDiaria());
        assertEquals(2, vista.puntos().size());
        verify(lecturaRepository, times(1)).buscarAgregadoDiario(eq(8), any(), any());
    }

    // -------------------------------------------------------------------------
    // 3. Paginación de alertas en AlertaRepository (firma lista para B2)
    // -------------------------------------------------------------------------

    @Test
    void alertaRepositoryDeclaraConsultaPaginadaPorUsuario() throws Exception {
        Method metodo = AlertaRepository.class.getMethod(
                "buscarPorUsuarioPaginado", String.class, Pageable.class);
        assertEquals(Page.class, metodo.getReturnType());
    }

    // -------------------------------------------------------------------------
    // 4. ValidadorCoordenadasPiura (región Piura + par completo + nulos opcionales)
    // -------------------------------------------------------------------------

    @Test
    void validadorPiuraAceptaCiudadesDePiuraYNulos() {
        ValidadorCoordenadasPiura validador = new ValidadorCoordenadasPiura();

        // Coordenadas opcionales (ambas nulas)
        assertDoesNotThrow(() -> validador.validar(null, null));
        // Tambogrande
        assertDoesNotThrow(() -> validador.validar(new BigDecimal("-4.9269"), new BigDecimal("-80.3447")));
        // Chulucanas
        assertDoesNotThrow(() -> validador.validar(new BigDecimal("-5.0925"), new BigDecimal("-80.1625")));
        // Sullana
        assertDoesNotThrow(() -> validador.validar(new BigDecimal("-4.9039"), new BigDecimal("-80.6853")));
        // Catacaos
        assertDoesNotThrow(() -> validador.validar(new BigDecimal("-5.2667"), new BigDecimal("-80.6833")));
        // Límites exactos
        assertDoesNotThrow(() -> validador.validar(new BigDecimal("-6.35"), new BigDecimal("-81.35")));
        assertDoesNotThrow(() -> validador.validar(new BigDecimal("-4.05"), new BigDecimal("-79.20")));
    }

    @Test
    void validadorPiuraRechazaLimaBogotaYCoordenadaIncompleta() {
        ValidadorCoordenadasPiura validador = new ValidadorCoordenadasPiura();

        // Lima
        ReglaNegocioException exLima = assertThrows(ReglaNegocioException.class,
                () -> validador.validar(new BigDecimal("-12.0464"), new BigDecimal("-77.0428")));
        assertTrue(exLima.getMessage().contains("Piura"));

        // Bogotá
        ReglaNegocioException exBogota = assertThrows(ReglaNegocioException.class,
                () -> validador.validar(new BigDecimal("4.7110"), new BigDecimal("-74.0721")));
        assertTrue(exBogota.getMessage().contains("Piura"));

        // Latitud sola sin longitud
        ReglaNegocioException exSoloLat = assertThrows(ReglaNegocioException.class,
                () -> validador.validar(new BigDecimal("-5.10"), null));
        assertEquals(ValidadorCoordenadasPiura.MENSAJE_PAR_INCOMPLETO, exSoloLat.getMessage());

        // Longitud sola sin latitud
        ReglaNegocioException exSoloLon = assertThrows(ReglaNegocioException.class,
                () -> validador.validar(null, new BigDecimal("-80.63")));
        assertEquals(ValidadorCoordenadasPiura.MENSAJE_PAR_INCOMPLETO, exSoloLon.getMessage());

        // Errores detallados por campo
        Map<String, String> soloLatFuera = validador.erroresPorCampo(
                new BigDecimal("-12.05"), new BigDecimal("-80.63"));
        assertEquals(Set.of("latitud"), soloLatFuera.keySet());

        Map<String, String> soloLonFuera = validador.erroresPorCampo(
                new BigDecimal("-5.10"), new BigDecimal("-77.04"));
        assertEquals(Set.of("longitud"), soloLonFuera.keySet());
    }

    // -------------------------------------------------------------------------
    // Helpers de datos de prueba
    // -------------------------------------------------------------------------

    private static TipoSensor tipo(Integer id, String nombre, String unidad) {
        TipoSensor t = new TipoSensor();
        t.setIdTipoSensor(id);
        t.setNombreTipo(nombre);
        t.setUnidadMedida(unidad);
        return t;
    }

    private static Sensor sensor(Integer id, TipoSensor tipo) {
        DispositivoIoT d = new DispositivoIoT();
        d.setIdDispositivo(1);
        Sensor s = new Sensor();
        s.setIdSensor(id);
        s.setDispositivo(d);
        s.setTipoSensor(tipo);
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

    private static Umbral umbral(Integer id, TipoSensor tipo, String min, String max) {
        Umbral u = new Umbral();
        u.setIdUmbral(id);
        u.setTipoSensor(tipo);
        u.setValorMinimo(new BigDecimal(min));
        u.setValorMaximo(new BigDecimal(max));
        return u;
    }

    private static LecturaDiariaProyeccion proyeccion(LocalDate dia,
                                                      Integer idTipoSensor,
                                                      String nombreTipo,
                                                      String unidadMedida,
                                                      String promedio,
                                                      String minimo,
                                                      String maximo,
                                                      Long cantidad) {
        return new LecturaDiariaProyeccion() {
            @Override public LocalDate getDia() { return dia; }
            @Override public Integer getIdTipoSensor() { return idTipoSensor; }
            @Override public String getNombreTipo() { return nombreTipo; }
            @Override public String getUnidadMedida() { return unidadMedida; }
            @Override public BigDecimal getPromedio() { return new BigDecimal(promedio); }
            @Override public BigDecimal getMinimo() { return new BigDecimal(minimo); }
            @Override public BigDecimal getMaximo() { return new BigDecimal(maximo); }
            @Override public Long getCantidad() { return cantidad; }
        };
    }
}
