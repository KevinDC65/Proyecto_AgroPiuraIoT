package com.utp.AgroPiuraIoT.service;

import com.utp.AgroPiuraIoT.exception.RecursoNoEncontradoException;
import com.utp.AgroPiuraIoT.exception.ReglaNegocioException;
import com.utp.AgroPiuraIoT.model.dto.CultivoForm;
import com.utp.AgroPiuraIoT.model.entity.Cultivo;
import com.utp.AgroPiuraIoT.model.entity.DispositivoIoT;
import com.utp.AgroPiuraIoT.model.entity.Rol;
import com.utp.AgroPiuraIoT.model.entity.Sensor;
import com.utp.AgroPiuraIoT.model.entity.TipoSensor;
import com.utp.AgroPiuraIoT.model.entity.Usuario;
import com.utp.AgroPiuraIoT.model.entity.UsuarioCultivo;
import com.utp.AgroPiuraIoT.repository.CultivoRepository;
import com.utp.AgroPiuraIoT.repository.DispositivoIoTRepository;
import com.utp.AgroPiuraIoT.repository.RolRepository;
import com.utp.AgroPiuraIoT.repository.SensorRepository;
import com.utp.AgroPiuraIoT.repository.TipoSensorRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioCultivoRepository;
import com.utp.AgroPiuraIoT.repository.UsuarioRepository;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CRUD de cultivos y sus dispositivos (RF-02). La autorización por cultivo se
 * aplica en los controladores ({@code @permisos}); este servicio garantiza que
 * todo cultivo creado desde la web tenga un administrador.
 */
@Service
public class CultivoService {

    private static final Logger log = LoggerFactory.getLogger(CultivoService.class);

    private final CultivoRepository cultivos;
    private final DispositivoIoTRepository dispositivos;
    private final UsuarioRepository usuarios;
    private final UsuarioCultivoRepository accesos;
    private final RolRepository roles;
    private final SensorRepository sensores;
    private final TipoSensorRepository tipos;
    private final AlertasService alertas;
    private final NodoTokenService tokens;
    private final AuditoriaService auditoria;
    private final PlantillaUmbralService plantillas;
    private final ValidadorCoordenadasPiura validadorCoordenadas;

    @Autowired
    public CultivoService(CultivoRepository cultivos, DispositivoIoTRepository dispositivos,
                          UsuarioRepository usuarios, UsuarioCultivoRepository accesos,
                          RolRepository roles, SensorRepository sensores,
                          TipoSensorRepository tipos, AlertasService alertas,
                          NodoTokenService tokens, AuditoriaService auditoria,
                          PlantillaUmbralService plantillas,
                          ValidadorCoordenadasPiura validadorCoordenadas) {
        this.cultivos = cultivos;
        this.dispositivos = dispositivos;
        this.usuarios = usuarios;
        this.accesos = accesos;
        this.roles = roles;
        this.sensores = sensores;
        this.tipos = tipos;
        this.alertas = alertas;
        this.tokens = tokens;
        this.auditoria = auditoria;
        this.plantillas = plantillas;
        this.validadorCoordenadas = validadorCoordenadas != null
                ? validadorCoordenadas : new ValidadorCoordenadasPiura();
    }

    public CultivoService(CultivoRepository cultivos, DispositivoIoTRepository dispositivos,
                          UsuarioRepository usuarios, UsuarioCultivoRepository accesos,
                          RolRepository roles, SensorRepository sensores,
                          TipoSensorRepository tipos, AlertasService alertas,
                          NodoTokenService tokens, AuditoriaService auditoria,
                          PlantillaUmbralService plantillas) {
        this(cultivos, dispositivos, usuarios, accesos, roles, sensores, tipos,
                alertas, tokens, auditoria, plantillas, new ValidadorCoordenadasPiura());
    }

    public CultivoService(CultivoRepository cultivos, DispositivoIoTRepository dispositivos,
                          UsuarioRepository usuarios, UsuarioCultivoRepository accesos,
                          RolRepository roles, SensorRepository sensores,
                          TipoSensorRepository tipos, AlertasService alertas,
                          NodoTokenService tokens, AuditoriaService auditoria) {
        this(cultivos, dispositivos, usuarios, accesos, roles, sensores, tipos,
                alertas, tokens, auditoria, null, new ValidadorCoordenadasPiura());
    }

    /** Resultado de crear un cultivo con aplicación opcional de plantilla de umbrales (B2). */
    public record ResultadoCreacion(Cultivo cultivo, int umbralesAplicados, String fuente) {
        public ResultadoCreacion(Cultivo cultivo, int umbralesAplicados) {
            this(cultivo, umbralesAplicados, null);
        }
    }

    /**
     * Nodo recién registrado junto con su token en texto plano. El token solo
     * existe aquí: se muestra una vez al administrador y no se puede recuperar.
     */
    public record NodoRegistrado(DispositivoIoT nodo, String token) {
    }

    /** Todos los cultivos (uso interno y pruebas; la web usa {@link #listarPara}). */
    @Transactional(readOnly = true)
    public List<Cultivo> listar() {
        return cultivos.findAll();
    }

    /** Cultivos a los que el usuario tiene acceso, con cualquier rol. */
    @Transactional(readOnly = true)
    public List<Cultivo> listarPara(String correo) {
        return cultivos.buscarPorUsuario(correo);
    }

    /** Ids de los cultivos que el usuario administra (para mostrar acciones en la vista). */
    @Transactional(readOnly = true)
    public Set<Integer> idsAdministradosPor(String correo) {
        return accesos.findByUsuarioCorreo(correo).stream()
                .filter(a -> a.getRol() != null && a.getRol().esAdministrador())
                .map(a -> a.getCultivo().getIdCultivo())
                .collect(Collectors.toSet());
    }

    @Transactional(readOnly = true)
    public Cultivo buscar(Integer id) {
        return cultivos.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("Cultivo", id));
    }

    /** Crea el cultivo sin asignar accesos (seeder y pruebas). */
    @Transactional
    public Cultivo guardar(CultivoForm form) {
        Cultivo cultivo = new Cultivo();
        aplicar(form, cultivo);
        return cultivos.save(cultivo);
    }

    /**
     * Crea el cultivo y deja a su creador como administrador: sin ello el cultivo
     * quedaría huérfano, invisible para todos y sin nadie que gestione accesos.
     */
    @Transactional
    public Cultivo crear(CultivoForm form, String correoCreador) {
        return crear(form, correoCreador, false).cultivo();
    }

    /**
     * Crea el cultivo, deja al creador como administrador, audita la creación y,
     * si se solicitó, aplica la plantilla de umbrales recomendada para su tipo (B2).
     */
    @Transactional
    public ResultadoCreacion crear(CultivoForm form, String correoCreador,
                                   boolean aplicarPlantilla) {
        Usuario creador = usuarios.findByCorreo(correoCreador)
                .orElseThrow(() -> new RecursoNoEncontradoException("Usuario", correoCreador));
        Rol administrador = roles.findByNombreRolIgnoreCase(AccesoService.ROL_ADMINISTRADOR)
                .orElseThrow(() -> new IllegalStateException("El rol administrador no está sembrado"));
        Cultivo cultivo = guardar(form);

        UsuarioCultivo acceso = new UsuarioCultivo();
        acceso.setUsuario(creador);
        acceso.setCultivo(cultivo);
        acceso.setRol(administrador);
        accesos.save(acceso);
        auditoria.registrar(
                creador,
                AuditoriaService.ACCION_CULTIVO_CREADO,
                AuditoriaService.ENTIDAD_CULTIVO,
                cultivo.getIdCultivo(),
                "Cultivo '" + cultivo.getNombre() + "' creado");

        int umbralesAplicados = 0;
        String fuente = null;
        if (aplicarPlantilla && plantillas != null) {
            umbralesAplicados = plantillas.aplicar(cultivo, correoCreador);
            if (umbralesAplicados > 0) {
                fuente = plantillas.resumirFuentes(plantillas.para(cultivo.getTipoCultivo()));
            }
        }
        log.info("Cultivo {} creado por {} (umbrales de plantilla: {})",
                cultivo.getIdCultivo(), correoCreador, umbralesAplicados);
        return new ResultadoCreacion(cultivo, umbralesAplicados, fuente);
    }

    @Transactional
    public Cultivo actualizar(Integer id, CultivoForm form) {
        return actualizar(id, form, null);
    }

    /** Actualiza los datos del cultivo y registra el cambio en auditoría (C2). */
    @Transactional
    public Cultivo actualizar(Integer id, CultivoForm form, String correoActor) {
        Cultivo cultivo = buscar(id);
        aplicar(form, cultivo);
        Cultivo guardado = cultivos.save(cultivo);
        auditoria.registrarPorCorreo(
                correoActor,
                AuditoriaService.ACCION_CULTIVO_ACTUALIZADO,
                AuditoriaService.ENTIDAD_CULTIVO,
                id,
                "Cultivo '" + guardado.getNombre() + "' actualizado");
        return guardado;
    }

    /**
     * Elimina el cultivo. Umbrales, accesos y la relación con dispositivos se
     * borran en cascada en la BD (ON DELETE CASCADE). Un nodo asignado también a
     * otro cultivo se conserva; el que se queda sin ningún cultivo se elimina con
     * sus sensores, lecturas y alertas para no dejar datos huérfanos.
     */
    @Transactional
    public void eliminar(Integer id) {
        eliminar(id, null);
    }

    /** Elimina el cultivo y registra la acción en auditoría atribuida a {@code correoActor} (C2). */
    @Transactional
    public void eliminar(Integer id, String correoActor) {
        Cultivo cultivo = buscar(id);
        String nombreCultivo = cultivo.getNombre();
        invalidarCacheUmbrales(cultivo);
        int nodosEliminados = dispositivos.eliminarExclusivosDeCultivo(id);
        cultivos.delete(cultivo);
        auditoria.registrarPorCorreo(
                correoActor,
                AuditoriaService.ACCION_CULTIVO_ELIMINADO,
                AuditoriaService.ENTIDAD_CULTIVO,
                id,
                "Cultivo '" + nombreCultivo + "' eliminado (" + nodosEliminados + " nodo(s) exclusivos)");
        log.info("Cultivo {} eliminado junto con {} nodo(s) sin otro cultivo", id, nodosEliminados);
    }

    /** Asignación interna sin verificación de propiedad de nodo (seeder y pruebas heredadas). */
    @Transactional
    public void asignarDispositivo(Integer idCultivo, Integer idDispositivo) {
        asignarDispositivoInterno(idCultivo, idDispositivo, null, false);
    }

    /**
     * Asigna un nodo existente a un cultivo verificando propiedad contra IDOR/BOLA (C3):
     * el nodo solo puede vincularse si aún no pertenece a ningún cultivo o si el usuario
     * autenticado es administrador de todos los cultivos a los que ese nodo ya pertenece.
     */
    @Transactional
    public void asignarDispositivo(Integer idCultivo, Integer idDispositivo, String correoActor) {
        if (StringUtils.isBlank(correoActor)) {
            throw new ReglaNegocioException("Se requiere un usuario autenticado para asignar nodos");
        }
        asignarDispositivoInterno(idCultivo, idDispositivo, correoActor, true);
    }

    private void asignarDispositivoInterno(Integer idCultivo, Integer idDispositivo,
                                           String correoActor, boolean verificarPropiedad) {
        if (idDispositivo == null) {
            throw new ReglaNegocioException("Indica el ID del nodo a asignar");
        }
        Cultivo cultivo = buscar(idCultivo);
        DispositivoIoT dispositivo = dispositivos.findById(idDispositivo).orElse(null);
        if (dispositivo == null) {
            if (verificarPropiedad) {
                // Mismo mensaje que nodo ajeno para no permitir enumeración de IDs de dispositivos.
                throw new ReglaNegocioException(
                        "No tienes permiso para asignar el nodo #" + idDispositivo);
            }
            throw new ReglaNegocioException("No existe un nodo con ID " + idDispositivo);
        }
        if (verificarPropiedad) {
            List<Cultivo> cultivosDelNodo = cultivos.findByDispositivosIdDispositivo(idDispositivo);
            if (!cultivosDelNodo.isEmpty()) {
                Set<Integer> administrados = idsAdministradosPor(correoActor);
                boolean administraTodos = cultivosDelNodo.stream()
                        .allMatch(c -> administrados.contains(c.getIdCultivo()));
                if (!administraTodos) {
                    log.warn("Intento bloqueado de asignar nodo {} ajeno al cultivo {} por {}",
                            idDispositivo, idCultivo, correoActor);
                    throw new ReglaNegocioException(
                            "No tienes permiso para asignar el nodo #" + idDispositivo);
                }
            }
        }
        if (!cultivo.getDispositivos().add(dispositivo)) {
            throw new ReglaNegocioException(
                    "El nodo #" + idDispositivo + " ya está asignado a este cultivo");
        }
        // Cambian los umbrales que aplican al nodo: el motor de alertas no debe usar los cacheados.
        alertas.invalidarCacheUmbrales(idDispositivo);
        auditoria.registrarPorCorreo(
                correoActor,
                AuditoriaService.ACCION_NODO_ASIGNADO,
                AuditoriaService.ENTIDAD_CULTIVO,
                idCultivo,
                "Nodo #" + idDispositivo + " asignado al cultivo " + cultivo.getNombre());
    }

    /**
     * Registra un nodo nuevo en el cultivo con un sensor por cada tipo del
     * catálogo (humedad de suelo y ambiente, temperatura, pH), como el nodo
     * ESP32 de referencia. Sin sensores el nodo no podría producir lecturas.
     */
    @Transactional
    public DispositivoIoT registrarDispositivo(Integer idCultivo) {
        return registrarNodo(idCultivo).nodo();
    }

    /**
     * Registra un nodo con un sensor por cada tipo, lo asigna al cultivo y le
     * genera su token (A1). Devuelve el token en texto plano para mostrarlo una
     * sola vez.
     */
    @Transactional
    public NodoRegistrado registrarNodo(Integer idCultivo) {
        Cultivo cultivo = buscar(idCultivo);
        DispositivoIoT dispositivo = dispositivos.save(new DispositivoIoT());
        for (TipoSensor tipo : tipos.findAll()) {
            Sensor sensor = new Sensor();
            sensor.setDispositivo(dispositivo);
            sensor.setTipoSensor(tipo);
            sensores.save(sensor);
        }
        cultivo.getDispositivos().add(dispositivo);
        String token = tokens.asignarToken(dispositivo);
        log.info("Nodo {} registrado en el cultivo {}", dispositivo.getIdDispositivo(), idCultivo);
        return new NodoRegistrado(dispositivo, token);
    }

    private void invalidarCacheUmbrales(Cultivo cultivo) {
        for (DispositivoIoT dispositivo : cultivo.getDispositivos()) {
            alertas.invalidarCacheUmbrales(dispositivo.getIdDispositivo());
        }
    }

    private void aplicar(CultivoForm form, Cultivo cultivo) {
        validadorCoordenadas.validar(form.latitud(), form.longitud());
        cultivo.setNombre(form.nombre().trim());
        cultivo.setTipoCultivo(form.tipoCultivo().trim());
        cultivo.setUbicacion(form.ubicacion() == null || form.ubicacion().isBlank()
                ? null : form.ubicacion().trim());
        cultivo.setAreaHa(form.areaHa());
        cultivo.setLatitud(form.latitud());
        cultivo.setLongitud(form.longitud());
    }
}
