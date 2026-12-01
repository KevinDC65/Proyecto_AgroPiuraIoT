package com.utp.AgroPiuraIoT.repository;

import com.utp.AgroPiuraIoT.model.entity.Auditoria;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuditoriaRepository extends JpaRepository<Auditoria, Integer> {

    List<Auditoria> findByUsuarioIdUsuarioOrderByFechaDesc(Integer idUsuario);

    List<Auditoria> findByEntidadAndIdEntidadOrderByFechaDesc(String entidad, Integer idEntidad);

    List<Auditoria> findByAccionOrderByFechaDesc(String accion);

    /** Actividad de un cultivo cuando no tiene nodos asignados; carga el usuario por open-in-view=false. */
    @Query("""
            SELECT a FROM Auditoria a
            LEFT JOIN FETCH a.usuario
            WHERE a.entidad = 'cultivo' AND a.idEntidad = :idCultivo
            ORDER BY a.fecha DESC, a.id DESC
            """)
    List<Auditoria> buscarActividadCultivo(@Param("idCultivo") Integer idCultivo);

    /** Actividad de un cultivo incluyendo los eventos de sus dispositivos IoT. */
    @Query("""
            SELECT a FROM Auditoria a
            LEFT JOIN FETCH a.usuario
            WHERE (a.entidad = 'cultivo' AND a.idEntidad = :idCultivo)
               OR (a.entidad = 'dispositivo' AND a.idEntidad IN :idsDispositivos)
            ORDER BY a.fecha DESC, a.id DESC
            """)
    List<Auditoria> buscarActividadCultivoConDispositivos(
            @Param("idCultivo") Integer idCultivo,
            @Param("idsDispositivos") Collection<Integer> idsDispositivos);
}
