package com.utp.AgroPiuraIoT;

import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.CultivoForm;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.repository.LecturaRepository;
import com.utp.AgroPiuraIoT.repository.SensorRepository;
import com.utp.AgroPiuraIoT.repository.TipoSensorRepository;
import com.utp.AgroPiuraIoT.service.CultivoService;
import com.utp.AgroPiuraIoT.service.HistoricoService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Transactional
class HistoricoServiceTest {

    @Autowired
    private HistoricoService historico;

    @Autowired
    private CultivoService cultivos;

    @Autowired
    private SensorRepository sensores;

    @Autowired
    private LecturaRepository lecturas;

    @Autowired
    private TipoSensorRepository tipos;

    private Cultivo prepararConLecturas() {
        Cultivo cultivo = cultivos.guardar(new CultivoForm(
                "Maíz - Parcela E", "maiz", "Chulucanas",
                new BigDecimal("2.00"), null, null));
        cultivos.registrarDispositivo(cultivo.getIdCultivo());
        cultivo = cultivos.buscar(cultivo.getIdCultivo());

        TipoSensor tipoHumedad = tipos.findAll().stream()
                .filter(t -> t.getNombreTipo().equals("humedad_suelo"))
                .findFirst().orElseThrow();
        Sensor sensor = new Sensor();
        sensor.setDispositivo(cultivo.getDispositivos().iterator().next());
        sensor.setTipoSensor(tipoHumedad);
        sensor = sensores.save(sensor);

        registrar(sensor, "30", LocalDateTime.now().minusDays(3));
        registrar(sensor, "45", LocalDateTime.now().minusDays(1));
        registrar(sensor, "60", LocalDateTime.now());
        return cultivo;
    }

    private void registrar(Sensor sensor, String valor, LocalDateTime fechaHora) {
        Lectura lectura = sensor.registrarLectura(new BigDecimal(valor));
        lectura.setFechaHora(fechaHora);
        lecturas.save(lectura);
    }

    /**
     * Cultivo con {@code deHoy} lecturas de hoy (a mediodía, una por minuto hacia atrás, con
     * valor 0, 1, 2... de la más reciente a la más antigua) y {@code antiguas} lecturas de
     * hace 5 días. Las horas fijas evitan que la prueba dependa de la hora en que se ejecuta.
     */
    private Cultivo prepararConMuchasLecturas(int deHoy, int antiguas) {
        Cultivo cultivo = cultivos.guardar(new CultivoForm(
                "Maíz - Parcela P", "maiz", "Chulucanas",
                new BigDecimal("2.00"), null, null));
        cultivos.registrarDispositivo(cultivo.getIdCultivo());
        cultivo = cultivos.buscar(cultivo.getIdCultivo());

        TipoSensor tipoHumedad = tipos.findAll().stream()
                .filter(t -> t.getNombreTipo().equals("humedad_suelo"))
                .findFirst().orElseThrow();
        Sensor sensor = new Sensor();
        sensor.setDispositivo(cultivo.getDispositivos().iterator().next());
        sensor.setTipoSensor(tipoHumedad);
        sensor = sensores.save(sensor);

        LocalDateTime hoyAlMediodia = LocalDate.now().atTime(12, 0);
        LocalDateTime antesAlMediodia = LocalDate.now().minusDays(5).atTime(12, 0);
        for (int i = 0; i < deHoy; i++) {
            registrar(sensor, String.valueOf(i), hoyAlMediodia.minusMinutes(i));
        }
        for (int i = 0; i < antiguas; i++) {
            registrar(sensor, String.valueOf(1000 + i), antesAlMediodia.minusMinutes(i));
        }
        return cultivo;
    }

    @Test
    void filtraLecturasPorRangoDeFechas() {
        Cultivo cultivo = prepararConLecturas();
        LocalDate hoy = LocalDate.now();

        List<Lectura> ultimasDos = historico.consultar(cultivo.getIdCultivo(),
                hoy.minusDays(1), hoy);

        assertEquals(2, ultimasDos.size());
    }

    @Test
    void sinFechasDevuelveTodoElHistorico() {
        Cultivo cultivo = prepararConLecturas();

        List<Lectura> todas = historico.consultar(cultivo.getIdCultivo(), null, null);

        assertEquals(3, todas.size());
    }

    @Test
    void aceptaRangoAbiertoConSoloUnExtremo() {
        Cultivo cultivo = prepararConLecturas();
        LocalDate hoy = LocalDate.now();

        assertEquals(2, historico.consultar(cultivo.getIdCultivo(), hoy.minusDays(1), null).size());
        assertEquals(2, historico.consultar(cultivo.getIdCultivo(), null, hoy.minusDays(1)).size());
    }

    @Test
    void rechazaRangoInvertido() {
        Cultivo cultivo = prepararConLecturas();
        LocalDate hoy = LocalDate.now();

        assertThrows(ReglaNegocioException.class,
                () -> historico.consultar(cultivo.getIdCultivo(), hoy, hoy.minusDays(2)));
    }

    @Test
    void exportaExcelDelHistorico() throws Exception {
        Cultivo cultivo = prepararConLecturas();

        byte[] archivo = historico.exportarExcel(cultivo.getIdCultivo(),
                LocalDate.now().minusDays(7), LocalDate.now());

        assertTrue(archivo.length > 0);
    }

    @Test
    void calculaResumenDelRango() {
        Cultivo cultivo = prepararConLecturas();

        var resumen = historico.resumen(cultivo.getIdCultivo(),
                LocalDate.now().minusDays(7), LocalDate.now());

        assertEquals(1, resumen.size());

        var humedad = resumen.get(0);
        assertEquals("humedad_suelo", humedad.variable());
        assertEquals(0, humedad.minimo().compareTo(new BigDecimal("30")));
        assertEquals(0, humedad.maximo().compareTo(new BigDecimal("60")));
        assertEquals(0, humedad.promedio().compareTo(new BigDecimal("45")));
        assertEquals(3L, humedad.total());
        assertEquals(0L, humedad.fueraDeRango());
    }

    // D1: la tabla del histórico se pagina en bloques de HistoricoService.TAMANO_PAGINA (50).

    @Test
    void paginaLasLecturasEnBloquesDe50DeLaMasRecienteALaMasAntigua() {
        Cultivo cultivo = prepararConMuchasLecturas(120, 0);

        var primera = historico.pagina(cultivo.getIdCultivo(), null, null, 1);
        var tercera = historico.pagina(cultivo.getIdCultivo(), null, null, 3);

        assertEquals(120, primera.getTotalElements());
        assertEquals(3, primera.getTotalPages());
        assertEquals(50, primera.getContent().size());
        assertEquals(0.0, primera.getContent().get(0).valor(), 0.001);
        assertEquals(20, tercera.getContent().size());
        assertEquals(100.0, tercera.getContent().get(0).valor(), 0.001);
    }

    @Test
    void laPaginaRespetaElFiltroDeFechas() {
        Cultivo cultivo = prepararConMuchasLecturas(60, 10);
        LocalDate hoy = LocalDate.now();

        var soloHoy = historico.pagina(cultivo.getIdCultivo(), hoy, hoy, 1);
        var todo = historico.pagina(cultivo.getIdCultivo(), null, null, 1);

        assertEquals(60, soloHoy.getTotalElements());
        assertEquals(2, soloHoy.getTotalPages());
        assertEquals(70, todo.getTotalElements());
    }

    @Test
    void unaPaginaInexistenteMuestraLaUltimaYUnaMenorQueUnoLaPrimera() {
        Cultivo cultivo = prepararConMuchasLecturas(120, 0);

        var pasada = historico.pagina(cultivo.getIdCultivo(), null, null, 99);
        var negativa = historico.pagina(cultivo.getIdCultivo(), null, null, -5);

        assertEquals(2, pasada.getNumber());
        assertEquals(20, pasada.getContent().size());
        assertEquals(0, negativa.getNumber());
        assertEquals(50, negativa.getContent().size());
    }

    @Test
    void laPaginaRechazaUnRangoInvertido() {
        Cultivo cultivo = prepararConLecturas();
        LocalDate hoy = LocalDate.now();

        assertThrows(ReglaNegocioException.class,
                () -> historico.pagina(cultivo.getIdCultivo(), hoy, hoy.minusDays(2), 1));
    }
}
