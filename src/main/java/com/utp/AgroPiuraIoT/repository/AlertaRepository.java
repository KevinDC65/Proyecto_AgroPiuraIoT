package com.utp.AgroPiuraIoT.repository;

import com.utp.AgroPiuraIoT.model.entity.Alerta;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AlertaRepository extends JpaRepository<Alerta, Integer> {

    List<Alerta> findByUmbralCultivoIdCultivoOrderByFechaAlertaDesc(Integer idCultivo);

    List<Alerta> findByUmbralIdUmbralAndEstado(Integer idUmbral, String estado);

    long countByUmbralCultivoIdCultivoAndAtendidaFalse(Integer idCultivo);

    long countByUmbralCultivoIdCultivoAndEstado(Integer idCultivo, String estado);

    /**
     * Cantidad de episodios por cultivo y estado en una sola consulta agrupada
     * (evita consultas por cultivo en el dashboard, D3).
     */
    @Query("""
            SELECT a.umbral.cultivo.idCultivo, COUNT(a) FROM Alerta a
            WHERE a.estado = :estado
            AND a.umbral.cultivo.idCultivo IN :idsCultivos
            GROUP BY a.umbral.cultivo.idCultivo
            """)
    List<Object[]> contarPorCultivosYEstado(@Param("idsCultivos") Collection<Integer> idsCultivos,
                                            @Param("estado") String estado);

    /**
     * Episodios cerrados con fechas de apertura y cierre de los cultivos indicados
     * (usado para el tiempo medio de cierre de alertas, D2).
     */
    @Query("""
            SELECT a FROM Alerta a
            WHERE a.estado = 'cerrada'
            AND a.fechaAlerta IS NOT NULL
            AND a.fechaCierre IS NOT NULL
            AND a.umbral.cultivo.idCultivo IN :idsCultivos
            """)
    List<Alerta> buscarCerradasPorCultivos(@Param("idsCultivos") Collection<Integer> idsCultivos);

    /** Alertas de los cultivos a los que el usuario tiene acceso, más recientes primero. */
    @Query("""
            SELECT a FROM Alerta a
            WHERE a.umbral.cultivo.idCultivo IN (
                SELECT uc.cultivo.idCultivo FROM UsuarioCultivo uc WHERE uc.usuario.correo = :correo
            )
            ORDER BY a.fechaAlerta DESC
            """)
    List<Alerta> buscarPorUsuario(@Param("correo") String correo);

    /**
     * Alertas paginadas de los cultivos a los que el usuario tiene acceso, más recientes primero
     * con desempate por id para mantener un orden estable entre páginas (D1).
     */
    @Query(value = """
            SELECT a FROM Alerta a
            JOIN FETCH a.umbral u
            JOIN FETCH u.cultivo
            JOIN FETCH u.tipoSensor
            WHERE u.cultivo.idCultivo IN (
                SELECT uc.cultivo.idCultivo FROM UsuarioCultivo uc WHERE uc.usuario.correo = :correo
            )
            ORDER BY a.fechaAlerta DESC, a.idAlerta DESC
            """,
            countQuery = """
            SELECT COUNT(a) FROM Alerta a
            WHERE a.umbral.cultivo.idCultivo IN (
                SELECT uc.cultivo.idCultivo FROM UsuarioCultivo uc WHERE uc.usuario.correo = :correo
            )
            """)
    Page<Alerta> buscarPorUsuarioPaginado(@Param("correo") String correo, Pageable pageable);

    /** Episodios de alerta abiertos en los cultivos del usuario. */
    @Query("""
            SELECT COUNT(a) FROM Alerta a
            WHERE a.estado = 'abierta'
            AND a.umbral.cultivo.idCultivo IN (
                SELECT uc.cultivo.idCultivo FROM UsuarioCultivo uc WHERE uc.usuario.correo = :correo
            )
            """)
    long contarAbiertasPorUsuario(@Param("correo") String correo);

    /** Alias histórico mantenido por compatibilidad: cuenta episodios abiertos del usuario. */
    default long contarActivasPorUsuario(String correo) {
        return contarAbiertasPorUsuario(correo);
    }
}
