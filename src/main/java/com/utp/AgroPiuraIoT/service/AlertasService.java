package com.utp.AgroPiuraIoT.service;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.utp.AgroPiuraIoT.exception.RecursoNoEncontradoException;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.RangoFisico;
import com.utp.AgroPiuraIoT.model.entity.Alerta;
import com.utp.AgroPiuraIoT.model.entity.Lectura;
import com.utp.AgroPiuraIoT.model.entity.NotificacionUsuario;
import com.utp.AgroPiuraIoT.model.entity.Umbral;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.model.entity.UsuarioCultivo;
import com.utp.AgroPiuraIoT.repository.AlertaRepository;
import com.utp.AgroPiuraIoT.repository.CultivoRepository;
import com.utp.AgroPiuraIoT.repository.NotificacionUsuarioRepository;
import com.utp.AgroPiuraIoT.repository.UmbralRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioCultivoRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Motor de alertas por episodio y severidad (RF-05, B1, B2, A3): al llegar una lectura, la
 * compara contra todos los umbrales configurados para la variable del sensor (incluidos nodos
 * compartidos N:M entre cultivos):
 * <ul>
 *   <li>Descarta valores físicamente imposibles ({@link RangoFisico}) antes de abrir alertas.</li>
 *   <li>Ignora lecturas atrasadas respecto a episodios posteriores (ya cerrados o abiertos más
 *       recientes) para no reabrir incidentes pasados ni cerrar episodios actuales (A3).</li>
 *   <li>Si está fuera de rango y ya existe un episodio abierto para el mismo umbral y
 *       dirección (por debajo/por encima), actualiza el episodio (valor extremo, cantidad
 *       de lecturas y severidad) sin duplicar alertas ni notificaciones.</li>
 *   <li>Si vuelve al rango permitido, cierra automáticamente los episodios abiertos.</li>
 *   <li>Calcula la severidad ({@code leve}, {@code moderada}, {@code critica}) según la
 *       desviación respecto al ancho del rango y escala de nivel si el episodio supera la
 *       duración configurada.</li>
 *   <li>Registra atención con responsable, fecha, comentario opcional y auditoría (B2).</li>
 * </ul>
 * <p>
 * Los umbrales por dispositivo se resuelven con un cache de <strong>Guava</strong>
 * (expira a los 5 minutos) que se invalida al cambiar umbrales o asignaciones de nodos.
 */
@Service
public class AlertasService {

    public static final String ACCION_ALERTA_ATENDIDA = "ALERTA_ATENDIDA";
    public static final String ENTIDAD_ALERTA = "alerta";
    public static final int MAX_COMENTARIO = 500;

    private static final Logger log = LoggerFactory.getLogger(AlertasService.class);
    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    private final AlertaRepository alertas;
    private final NotificacionUsuarioRepository notificaciones;
    private final UsuarioCultivoRepository accesos;
    private final UsuarioRepository usuarios;
    private final AuditoriaService auditoria;

    private final BigDecimal porcentajeModerada;
    private final BigDecimal porcentajeCritica;
    private final long minutosEscalamiento;

    /** Cache de umbrales por id de dispositivo: consulta cara que apenas cambia. */
    private final LoadingCache<Integer, List<Umbral>> umbralesPorDispositivo;

    @Autowired
    public AlertasService(
            AlertaRepository alertas,
            UmbralRepository umbrales,
            CultivoRepository cultivos,
            NotificacionUsuarioRepository notificaciones,
            UsuarioCultivoRepository accesos,
            UsuarioRepository usuarios,
            AuditoriaService auditoria,
            @Value("${agro.alertas.severidad.porcentaje-moderada:10}") BigDecimal porcentajeModerada,
            @Value("${agro.alertas.severidad.porcentaje-critica:25}") BigDecimal porcentajeCritica,
            @Value("${agro.alertas.severidad.minutos-escalamiento:60}") long minutosEscalamiento) {
        this.alertas = alertas;
        this.notificaciones = notificaciones;
        this.accesos = accesos;
        this.usuarios = usuarios;
        this.auditoria = auditoria;
        this.porcentajeModerada = porcentajeModerada;
        this.porcentajeCritica = porcentajeCritica;
        this.minutosEscalamiento = minutosEscalamiento;
        this.umbralesPorDispositivo = CacheBuilder.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(Duration.ofMinutes(5))
                .build(CacheLoader.from(idDispositivo ->
                        cultivos.findByDispositivosIdDispositivo(idDispositivo).stream()
                                .flatMap(c -> umbrales.findByCultivoIdCultivo(c.getIdCultivo()).stream())
                                .toList()));
    }

    public AlertasService(
            AlertaRepository alertas,
            UmbralRepository umbrales,
            CultivoRepository cultivos,
            NotificacionUsuarioRepository notificaciones,
            UsuarioCultivoRepository accesos,
            BigDecimal porcentajeModerada,
            BigDecimal porcentajeCritica,
            long minutosEscalamiento) {
        this(alertas, umbrales, cultivos, notificaciones, accesos, null, null,
                porcentajeModerada, porcentajeCritica, minutosEscalamiento);
    }

    /**
     * Punto único de evaluación de lecturas (simulador y API de telemetría).
     * Evalúa todos los umbrales coincidentes del nodo (incluidos nodos compartidos N:M).
     *
     * @return el primer episodio abierto o actualizado si la lectura está fuera de rango,
     *         o vacío si el valor es físicamente imposible, es una lectura atrasada,
     *         no hay umbral o la lectura volvió dentro de rango.
     */
    @Transactional
    public Optional<Alerta> evaluar(Lectura lectura) {
        if (lectura == null || lectura.getSensor() == null
                || lectura.getSensor().getDispositivo() == null
                || lectura.getSensor().getTipoSensor() == null
                || lectura.getValor() == null) {
            return Optional.empty();
        }

        // Guardia defensiva (B3): un valor físicamente imposible nunca abre alerta agronómica.
        String nombreTipo = lectura.getSensor().getTipoSensor().getNombreTipo();
        if (!RangoFisico.esPosible(nombreTipo, lectura.getValor())) {
            log.warn("Lectura {} descartada por rango físico en motor de alertas: {}={} fuera de límites",
                    lectura.getIdLectura(), nombreTipo, lectura.getValor());
            return Optional.empty();
        }

        Integer idDispositivo = lectura.getSensor().getDispositivo().getIdDispositivo();
        Integer idTipoSensor = lectura.getSensor().getTipoSensor().getIdTipoSensor();

        List<Umbral> umbralesDispositivo;
        try {
            umbralesDispositivo = umbralesPorDispositivo.getUnchecked(idDispositivo);
        } catch (RuntimeException e) {
            throw new IllegalStateException("No se pudieron cargar los umbrales del dispositivo "
                    + idDispositivo, e);
        }

        List<Umbral> coincidentes = umbralesDispositivo.stream()
                .filter(u -> u.getTipoSensor() != null
                        && idTipoSensor.equals(u.getTipoSensor().getIdTipoSensor()))
                .toList();

        if (coincidentes.isEmpty()) {
            return Optional.empty();
        }

        LocalDateTime fechaLectura = lectura.getFechaHora() != null
                ? lectura.getFechaHora()
                : LocalDateTime.now();

        Optional<Alerta> primeraGenerada = Optional.empty();
        for (Umbral umbral : coincidentes) {
            Optional<Alerta> resultado = evaluarParaUmbral(lectura, umbral, fechaLectura);
            if (primeraGenerada.isEmpty() && resultado.isPresent()) {
                primeraGenerada = resultado;
            }
        }
        return primeraGenerada;
    }

    private Optional<Alerta> evaluarParaUmbral(Lectura lectura, Umbral umbral, LocalDateTime fechaLectura) {
        List<Alerta> abiertas = alertas.findByUmbralIdUmbralAndEstado(
                umbral.getIdUmbral(), Alerta.ESTADO_ABIERTA);

        // Protección contra lecturas atrasadas (A3): no alterar estado si ya existe un episodio
        // abierto posterior o un episodio cerrado después de la fecha de esta lectura.
        if (esLecturaAtrasada(umbral, abiertas, fechaLectura)) {
            log.debug("Lectura atrasada ({}) ignorada para transición de estado en umbral {}",
                    fechaLectura, umbral.getIdUmbral());
            return Optional.empty();
        }

        if (!lectura.estaFueraDeRango(umbral)) {
            cerrarEpisodios(abiertas, fechaLectura);
            return Optional.empty();
        }

        String direccion = determinarDireccion(lectura.getValor(), umbral);

        // Si cambió directamente a la dirección opuesta, cerrar el episodio previo.
        Alerta episodioMismaDireccion = null;
        for (Alerta abierta : abiertas) {
            if (direccion.equalsIgnoreCase(abierta.getDireccion())) {
                episodioMismaDireccion = abierta;
            } else {
                abierta.cerrar(fechaLectura);
                alertas.save(abierta);
                log.info("Episodio {} cerrado por cambio de dirección en umbral {}",
                        abierta.getIdAlerta(), umbral.getIdUmbral());
            }
        }

        if (episodioMismaDireccion != null) {
            BigDecimal extremoProyectado = calcularExtremo(
                    episodioMismaDireccion.getValorExtremo(), lectura.getValor(), direccion);
            String severidad = calcularSeveridad(
                    extremoProyectado, umbral, direccion,
                    episodioMismaDireccion.getFechaAlerta(), fechaLectura);
            episodioMismaDireccion.registrarLecturaEnEpisodio(lectura.getValor(), severidad, umbral);
            Alerta actualizada = alertas.save(episodioMismaDireccion);
            log.debug("Episodio {} actualizado: lecturas={}, extremo={}, severidad={}",
                    actualizada.getIdAlerta(), actualizada.getCantidadLecturas(),
                    actualizada.getValorExtremo(), actualizada.getSeveridad());
            return Optional.of(actualizada);
        }

        String severidadInicial = calcularSeveridad(
                lectura.getValor(), umbral, direccion, fechaLectura, fechaLectura);
        Alerta nueva = alertas.save(Alerta.abrirEpisodio(lectura, umbral, direccion, severidadInicial));
        notificar(accesos.findByCultivoIdCultivo(umbral.getCultivo().getIdCultivo()), nueva);
        log.warn("Episodio {} abierto (severidad={}, direccion={}) para lectura {} (valor {})",
                nueva.getIdAlerta(), nueva.getSeveridad(), direccion,
                lectura.getIdLectura(), lectura.getValor());
        return Optional.of(nueva);
    }

    private boolean esLecturaAtrasada(Umbral umbral, List<Alerta> abiertas, LocalDateTime fechaLectura) {
        for (Alerta abierta : abiertas) {
            if (abierta.getFechaAlerta() != null && abierta.getFechaAlerta().isAfter(fechaLectura)) {
                return true;
            }
        }
        List<Alerta> cerradas = alertas.findByUmbralIdUmbralAndEstado(
                umbral.getIdUmbral(), Alerta.ESTADO_CERRADA);
        for (Alerta cerrada : cerradas) {
            if (cerrada.getFechaCierre() != null && cerrada.getFechaCierre().isAfter(fechaLectura)) {
                return true;
            }
            if (cerrada.getFechaCierre() == null
                    && cerrada.getFechaAlerta() != null
                    && cerrada.getFechaAlerta().isAfter(fechaLectura)) {
                return true;
            }
        }
        return false;
    }

    /** Invalida el cache de umbrales cuando se actualiza la configuración. */
    public void invalidarCacheUmbrales(Integer idDispositivo) {
        if (idDispositivo != null) {
            umbralesPorDispositivo.invalidate(idDispositivo);
            log.debug("Cache de umbrales invalidado para dispositivo {}", idDispositivo);
        }
    }

    @Transactional(readOnly = true)
    public List<Alerta> listar(Integer idCultivo) {
        return alertas.findByUmbralCultivoIdCultivoOrderByFechaAlertaDesc(idCultivo);
    }

    /** Alertas de los cultivos a los que el usuario tiene acceso. */
    @Transactional(readOnly = true)
    public List<Alerta> listarPara(String correo) {
        return alertas.buscarPorUsuario(correo);
    }

    /** Página de alertas (50 por página) para los cultivos del usuario (D1). */
    @Transactional(readOnly = true)
    public Page<Alerta> listarParaPaginado(String correo, int pagina) {
        int paginaSegura = Math.max(0, pagina);
        Page<Alerta> resultado = alertas.buscarPorUsuarioPaginado(
                correo, PageRequest.of(paginaSegura, HistoricoService.TAMANO_PAGINA));
        if (resultado.getTotalPages() > 0 && paginaSegura >= resultado.getTotalPages()) {
            return alertas.buscarPorUsuarioPaginado(
                    correo, PageRequest.of(resultado.getTotalPages() - 1, HistoricoService.TAMANO_PAGINA));
        }
        return resultado;
    }

    /** Cuenta los episodios actualmente abiertos en los cultivos del usuario. */
    @Transactional(readOnly = true)
    public long contarAbiertasPorUsuario(String correo) {
        return alertas.contarAbiertasPorUsuario(correo);
    }

    /** Sobrecarga mantenida por compatibilidad con pruebas existentes. */
    @Transactional
    public void marcarAtendida(Integer idAlerta) {
        marcarAtendida(idAlerta, null, null);
    }

    /**
     * Marca una alerta como atendida registrando responsable, fecha y comentario
     * opcional (máx. 500 caracteres), y registra el evento {@code ALERTA_ATENDIDA}
     * en la tabla de auditoría (B2).
     */
    @Transactional
    public void marcarAtendida(Integer idAlerta, String correoUsuario, String comentario) {
        String comentarioLimpio = (comentario == null || comentario.isBlank()) ? null : comentario.trim();
        if (comentarioLimpio != null && comentarioLimpio.length() > MAX_COMENTARIO) {
            throw new ReglaNegocioException(
                    "El comentario no puede superar los " + MAX_COMENTARIO + " caracteres");
        }
        Alerta alerta = alertas.findById(idAlerta)
                .orElseThrow(() -> new RecursoNoEncontradoException("Alerta", idAlerta));
        if (alerta.isAtendida()) {
            return; // idempotente
        }
        Usuario responsable = null;
        if (usuarios != null && correoUsuario != null && !correoUsuario.isBlank()) {
            responsable = usuarios.findByCorreo(correoUsuario.trim().toLowerCase()).orElse(null);
        }
        alerta.marcarAtendida(responsable, LocalDateTime.now(), comentarioLimpio);
        alertas.save(alerta);

        if (auditoria != null) {
            String detalle = comentarioLimpio != null
                    ? "Alerta #" + idAlerta + " atendida: " + comentarioLimpio
                    : "Alerta #" + idAlerta + " marcada como atendida";
            auditoria.registrarPorCorreo(correoUsuario, ACCION_ALERTA_ATENDIDA, ENTIDAD_ALERTA,
                    idAlerta, detalle);
        }
        log.info("Alerta {} marcada como atendida por {}", idAlerta,
                correoUsuario != null ? correoUsuario : "sistema");
    }

    /** Notificaciones no leídas del usuario indicado (por correo). */
    @Transactional(readOnly = true)
    public List<NotificacionUsuario> notificacionesDe(String correo) {
        return notificaciones.findByUsuarioCorreoAndLeidoFalseOrderByIdNotificacionDesc(correo);
    }

    @Transactional(readOnly = true)
    public long contarNoLeidas(String correo) {
        return notificaciones.countByUsuarioCorreoAndLeidoFalse(correo);
    }

    /**
     * Marca una notificación como leída. Si no pertenece al usuario se responde
     * como inexistente, para no revelar notificaciones ajenas.
     */
    @Transactional
    public void marcarLeida(Integer idNotificacion, String correo) {
        NotificacionUsuario notificacion = notificaciones.findById(idNotificacion)
                .filter(n -> n.getUsuario().getCorreo().equals(correo))
                .orElseThrow(() -> new RecursoNoEncontradoException("Notificación", idNotificacion));
        notificacion.marcarLeida();
        notificaciones.save(notificacion);
    }

    private void cerrarEpisodios(List<Alerta> abiertas, LocalDateTime fechaCierre) {
        for (Alerta abierta : abiertas) {
            abierta.cerrar(fechaCierre);
            alertas.save(abierta);
            log.info("Episodio {} cerrado automáticamente al volver al rango ({} lecturas)",
                    abierta.getIdAlerta(), abierta.getCantidadLecturas());
        }
    }

    private String determinarDireccion(BigDecimal valor, Umbral umbral) {
        if (umbral.getValorMinimo() != null && valor.compareTo(umbral.getValorMinimo()) < 0) {
            return Alerta.DIRECCION_BAJO;
        }
        return Alerta.DIRECCION_ALTO;
    }

    private BigDecimal calcularExtremo(BigDecimal extremoActual, BigDecimal nuevoValor, String direccion) {
        if (extremoActual == null) {
            return nuevoValor;
        }
        if (Alerta.DIRECCION_BAJO.equals(direccion)) {
            return nuevoValor.compareTo(extremoActual) < 0 ? nuevoValor : extremoActual;
        }
        return nuevoValor.compareTo(extremoActual) > 0 ? nuevoValor : extremoActual;
    }

    /**
     * Calcula la severidad según el porcentaje de desviación respecto al ancho del rango
     * y sube un nivel si el episodio lleva abierto al menos {@code minutosEscalamiento}.
     */
    String calcularSeveridad(BigDecimal valor, Umbral umbral, String direccion,
                             LocalDateTime inicioEpisodio, LocalDateTime fechaActual) {
        BigDecimal desviacion = Alerta.DIRECCION_BAJO.equals(direccion) && umbral.getValorMinimo() != null
                ? umbral.getValorMinimo().subtract(valor)
                : (umbral.getValorMaximo() != null ? valor.subtract(umbral.getValorMaximo()) : BigDecimal.ZERO);
        if (desviacion.signum() < 0) {
            desviacion = BigDecimal.ZERO;
        }

        BigDecimal ancho = calcularAnchoRango(umbral);
        BigDecimal porcentaje = desviacion.multiply(CIEN).divide(ancho, 4, RoundingMode.HALF_UP);

        String severidad;
        if (porcentaje.compareTo(porcentajeCritica) > 0) {
            severidad = Alerta.SEVERIDAD_CRITICA;
        } else if (porcentaje.compareTo(porcentajeModerada) >= 0) {
            severidad = Alerta.SEVERIDAD_MODERADA;
        } else {
            severidad = Alerta.SEVERIDAD_LEVE;
        }

        if (minutosEscalamiento > 0 && inicioEpisodio != null && fechaActual != null) {
            long minutos = Duration.between(inicioEpisodio, fechaActual).toMinutes();
            if (minutos >= minutosEscalamiento) {
                severidad = Alerta.subirSeveridad(severidad);
            }
        }
        return severidad;
    }

    private BigDecimal calcularAnchoRango(Umbral umbral) {
        if (umbral.getValorMinimo() != null && umbral.getValorMaximo() != null) {
            BigDecimal diff = umbral.getValorMaximo().subtract(umbral.getValorMinimo());
            if (diff.signum() > 0) {
                return diff;
            }
        }
        if (umbral.getTipoSensor() != null) {
            Optional<RangoFisico> fisico = RangoFisico.de(umbral.getTipoSensor().getNombreTipo());
            if (fisico.isPresent()) {
                BigDecimal ancho = fisico.get().getMaximo().subtract(fisico.get().getMinimo());
                if (ancho.signum() > 0) {
                    return ancho;
                }
            }
        }
        return BigDecimal.ONE;
    }

    private void notificar(List<UsuarioCultivo> usuariosDelCultivo, Alerta alerta) {
        for (UsuarioCultivo acceso : usuariosDelCultivo) {
            NotificacionUsuario notificacion = new NotificacionUsuario();
            notificacion.setAlerta(alerta);
            notificacion.setUsuario(acceso.getUsuario());
            notificaciones.save(notificacion);
        }
    }
}
