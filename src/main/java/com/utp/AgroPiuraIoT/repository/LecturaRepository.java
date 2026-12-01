package com.utp.AgroPiuraIoT.repository;

import com.utp.AgroPiuraIoT.model.entity.Lectura;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LecturaRepository extends JpaRepository<Lectura, Integer> {

    List<Lectura> findBySensorIdSensorOrderByFechaHoraDesc(Integer idSensor);

    /** Última lectura del sensor (LIMIT 1): no carga todo el histórico. */
    Optional<Lectura> findFirstBySensorIdSensorOrderByFechaHoraDesc(Integer idSensor);

    /**
     * Lecturas del cultivo indicado (el dispositivo del sensor debe estar
     * asignado a ese cultivo). Ordenadas de la más reciente a la más antigua.
     */
    @Query("""
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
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

    /**
     * Una página de las lecturas del cultivo en el rango [desde, hasta], de la más
     * reciente a la más antigua (D1). El desempate por id mantiene un orden estable
     * entre páginas cuando dos lecturas comparten fecha y hora. La consulta de conteo
     * se declara aparte porque la principal usa JOIN FETCH.
     */
    @Query(value = """
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.tipoSensor
            WHERE s.dispositivo IN (
                SELECT d FROM Cultivo c JOIN c.dispositivos d WHERE c.idCultivo = :idCultivo
            )
            AND l.fechaHora >= :desde
            AND l.fechaHora <= :hasta
            ORDER BY l.fechaHora DESC, l.idLectura DESC
            """,
            countQuery = """
            SELECT COUNT(l) FROM Lectura l
            JOIN l.sensor s
            WHERE s.dispositivo IN (
                SELECT d FROM Cultivo c JOIN c.dispositivos d WHERE c.idCultivo = :idCultivo
            )
            AND l.fechaHora >= :desde
            AND l.fechaHora <= :hasta
            """)
    Page<Lectura> paginarPorCultivoYRango(@Param("idCultivo") Integer idCultivo,
                                          @Param("desde") LocalDateTime desde,
                                          @Param("hasta") LocalDateTime hasta,
                                          Pageable paginacion);
}
