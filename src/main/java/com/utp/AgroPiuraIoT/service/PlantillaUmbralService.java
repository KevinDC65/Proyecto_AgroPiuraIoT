package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.PlantillaUmbral;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.repository.PlantillaUmbralRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.util.NormalizadorCultivo;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plantillas de umbrales por tipo de cultivo (B2): consulta, aplicación
 * idempotente sobre cultivos, invalidación de caché de umbrales y auditoría.
 */
@Service
public class PlantillaUmbralService {

    public static final String ACCION_PLANTILLA_APLICADA = "PLANTILLA_UMBRAL_APLICADA";

    private static final Logger log = LoggerFactory.getLogger(PlantillaUmbralService.class);

    private final PlantillaUmbralRepository plantillas;
    private final UmbralRepository umbrales;
    private final AlertasService alertas;
    private final AuditoriaService auditoria;

    @Autowired
    public PlantillaUmbralService(PlantillaUmbralRepository plantillas,
                                  UmbralRepository umbrales,
                                  AlertasService alertas,
                                  AuditoriaService auditoria) {
        this.plantillas = plantillas;
        this.umbrales = umbrales;
        this.alertas = alertas;
        this.auditoria = auditoria;
    }

    /** Plantillas de referencia para un tipo de cultivo, ya normalizado. */
    @Transactional(readOnly = true)
    public List<PlantillaUmbral> para(String tipoCultivo) {
        String tipo = NormalizadorCultivo.normalizar(tipoCultivo);
        if (tipo.isBlank()) {
            return List.of();
        }
        return plantillas.findByTipoCultivoOrderByTipoSensorNombreTipo(tipo);
    }

    /** Aplica la plantilla de manera idempotente sin actor explícito. */
    @Transactional
    public int aplicar(Cultivo cultivo) {
        return aplicar(cultivo, null);
    }

    /**
     * Copia a umbrales del cultivo las plantillas que todavía no tenga. Es
     * idempotente: si el cultivo ya tiene un umbral para esa variable, no lo
     * sobrescribe (el administrador pudo haberlo ajustado). Invalida la caché de
     * umbrales de los nodos vinculados y audita {@code PLANTILLA_UMBRAL_APLICADA}.
     *
     * @return cantidad de umbrales creados
     */
    @Transactional
    public int aplicar(Cultivo cultivo, String correoActor) {
        if (cultivo == null || cultivo.getIdCultivo() == null) {
            return 0;
        }
        List<PlantillaUmbral> disponibles = para(cultivo.getTipoCultivo());
        if (disponibles.isEmpty()) {
            log.info("No hay plantilla de umbrales para el tipo de cultivo '{}'",
                    cultivo.getTipoCultivo());
            return 0;
        }
        Set<Integer> yaConfigurados = umbrales.findByCultivoIdCultivo(cultivo.getIdCultivo())
                .stream()
                .map(u -> u.getTipoSensor().getIdTipoSensor())
                .collect(Collectors.toSet());
        List<Umbral> nuevos = new ArrayList<>();
        for (PlantillaUmbral plantilla : disponibles) {
            Integer idTipo = plantilla.getTipoSensor().getIdTipoSensor();
            if (yaConfigurados.contains(idTipo)) {
                continue;
            }
            nuevos.add(plantilla.aUmbral(cultivo));
        }
        if (!nuevos.isEmpty()) {
            umbrales.saveAll(nuevos);
            invalidarCacheDispositivos(cultivo);
            if (auditoria != null) {
                String tipoNormalizado = NormalizadorCultivo.normalizar(cultivo.getTipoCultivo());
                String fuentes = resumirFuentes(disponibles);
                String detalle = "Plantilla '" + tipoNormalizado + "' aplicada (" + nuevos.size()
                        + " umbral(es))" + (fuentes.isEmpty() ? "" : " · Fuente: " + fuentes);
                auditoria.registrarPorCorreo(
                        correoActor,
                        ACCION_PLANTILLA_APLICADA,
                        AuditoriaService.ENTIDAD_CULTIVO,
                        cultivo.getIdCultivo(),
                        detalle);
            }
        }
        log.info("Plantilla '{}' aplicada al cultivo {}: {} umbral(es) creado(s)",
                NormalizadorCultivo.normalizar(cultivo.getTipoCultivo()),
                cultivo.getIdCultivo(), nuevos.size());
        return nuevos.size();
    }

    /** Resume las fuentes agronómicas distintas de un listado de plantillas. */
    public String resumirFuentes(List<PlantillaUmbral> lista) {
        if (lista == null || lista.isEmpty()) {
            return "";
        }
        Set<String> fuentes = new LinkedHashSet<>();
        for (PlantillaUmbral p : lista) {
            if (p.getFuente() != null && !p.getFuente().isBlank()) {
                String fuente = p.getFuente().trim();
                int coma = fuente.indexOf(',');
                if (coma > 0 && fuente.length() > 80) {
                    int segundaComa = fuente.indexOf(',', coma + 1);
                    fuentes.add(segundaComa > 0 ? fuente.substring(0, segundaComa).trim() : fuente);
                } else {
                    fuentes.add(fuente);
                }
            }
        }
        return String.join("; ", fuentes);
    }

    private void invalidarCacheDispositivos(Cultivo cultivo) {
        if (alertas == null || cultivo.getDispositivos() == null) {
            return;
        }
        for (DispositivoIoT dispositivo : cultivo.getDispositivos()) {
            if (dispositivo != null && dispositivo.getIdDispositivo() != null) {
                alertas.invalidarCacheUmbrales(dispositivo.getIdDispositivo());
            }
        }
    }
}
