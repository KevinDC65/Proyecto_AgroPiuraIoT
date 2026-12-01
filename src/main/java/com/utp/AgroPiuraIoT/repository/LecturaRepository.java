package com.utp.AgroPiuraIoT.repository;

import com.utp.AgroPiuraIoT.model.entity.Lectura;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LecturaRepository extends JpaRepository<Lectura, Integer> {

    List<Lectura> findBySensorIdSensorOrderByFechaHoraDesc(Integer idSensor);

    /** Indica si el sensor ya tiene una lectura con esa fecha y hora (índice único, A3). */
    boolean existsBySensorIdSensorAndFechaHora(Integer idSensor, LocalDateTime fechaHora);

    /** Última lectura del sensor (LIMIT 1): no carga todo el histórico. */
    Optional<Lectura> findFirstBySensorIdSensorOrderByFechaHoraDesc(Integer idSensor);

    /**
     * Última lectura registrada de cada sensor de los dispositivos indicados en una sola
     * consulta (elimina el patrón N+1 en el dashboard, D3).
     */
    @Query("""
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.dispositivo
            JOIN FETCH s.tipoSensor
            WHERE s.dispositivo.idDispositivo IN :idsDispositivos
            AND l.fechaHora = (
                SELECT MAX(l2.fechaHora) FROM Lectura l2 WHERE l2.sensor = s
            )
            """)
    List<Lectura> buscarUltimasPorDispositivos(@Param("idsDispositivos") Collection<Integer> idsDispositivos);

    /**
     * Lecturas de los dispositivos indicados a partir de {@code desde} (usado en lote
     * para calcular el porcentaje de lecturas dentro de rango en 7 días, D2/D3).
     */
    @Query("""
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.dispositivo
            JOIN FETCH s.tipoSensor
            WHERE s.dispositivo.idDispositivo IN :idsDispositivos
            AND l.fechaHora >= :desde
            """)
    List<Lectura> buscarPorDispositivosDesde(@Param("idsDispositivos") Collection<Integer> idsDispositivos,
                                             @Param("desde") LocalDateTime desde);

    /**
     * Lecturas del cultivo indicado (el dispositivo del sensor debe estar
     * asignado a ese cultivo). Ordenadas de la más reciente a la más antigua.
     */
    @Query("""
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.dispositivo
            JOIN FETCH s.tipoSensor
            WHERE s.dispositivo IN (
                SELECT d FROM Cultivo c JOIN c.dispositivos d WHERE c.idCultivo = :idCultivo
            )
            ORDER BY l.fechaHora DESC
            """)
    List<Lectura> buscarPorCultivo(@Param("idCultivo") Integer idCultivo);

    /** Igual que buscarPorCultivo, limitado al rango [desde, hasta] de fecha y hora. */
    @Query("""
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.dispositivo
            JOIN FETCH s.tipoSensor
            WHERE s.dispositivo IN (
                SELECT d FROM Cultivo c JOIN c.dispositivos d WHERE c.idCultivo = :idCultivo
            )
            AND l.fechaHora >= :desde
            AND l.fechaHora <= :hasta
            ORDER BY l.fechaHora DESC
            """)
    List<Lectura> buscarPorCultivoYRango(@Param("idCultivo") Integer idCultivo,
                                         @Param("desde") LocalDateTime desde,
                                         @Param("hasta") LocalDateTime hasta);
}
