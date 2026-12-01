package com.utp.AgroPiuraIoT.repository;

import com.utp.AgroPiuraIoT.model.entity.Lectura;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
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

    /**
     * Una página de las lecturas del cultivo ordenadas de la más reciente a la más
     * antigua, con desempate por id para mantener un orden estable entre páginas (D1).
     */
    @Query(value = """
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.dispositivo
            JOIN FETCH s.tipoSensor
            WHERE s.dispositivo IN (
                SELECT d FROM Cultivo c JOIN c.dispositivos d WHERE c.idCultivo = :idCultivo
            )
            ORDER BY l.fechaHora DESC, l.idLectura DESC
            """,
            countQuery = """
            SELECT COUNT(l) FROM Lectura l
            JOIN l.sensor s
            WHERE s.dispositivo IN (
                SELECT d FROM Cultivo c JOIN c.dispositivos d WHERE c.idCultivo = :idCultivo
            )
            """)
    Page<Lectura> paginarPorCultivo(@Param("idCultivo") Integer idCultivo, Pageable paginacion);

    /**
     * Una página de las lecturas del cultivo en el rango [desde, hasta], de la más
     * reciente a la más antigua (D1). El desempate por id mantiene un orden estable
     * entre páginas cuando dos lecturas comparten fecha y hora. La consulta de conteo
     * se declara aparte porque la principal usa JOIN FETCH.
     */
    @Query(value = """
            SELECT l FROM Lectura l
            JOIN FETCH l.sensor s
            JOIN FETCH s.dispositivo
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

    /**
     * Agregación diaria en PostgreSQL mediante {@code date_trunc('day', l.fecha_hora)}
     * por día y tipo de sensor (D1). Evita cargar miles de lecturas individuales en Java
     * cuando el rango consultado supera el umbral de días configurado.
     */
    @Query(value = """
            SELECT
                CAST(date_trunc('day', l.fecha_hora) AS date) AS dia,
                ts.id_tipo_sensor AS idTipoSensor,
                ts.nombre_tipo AS nombreTipo,
                ts.unidad_medida AS unidadMedida,
                ROUND(AVG(l.valor), 2) AS promedio,
                MIN(l.valor) AS minimo,
                MAX(l.valor) AS maximo,
                COUNT(l.id_lectura) AS cantidad
            FROM lecturas l
            JOIN sensores s ON s.id_sensor = l.id_sensor
            JOIN tipo_sensor ts ON ts.id_tipo_sensor = s.id_tipo_sensor
            WHERE s.id_dispositivo IN (
                SELECT cd.id_dispositivo FROM cultivo_dispositivo cd WHERE cd.id_cultivo = :idCultivo
            )
            AND l.fecha_hora >= :desde
            AND l.fecha_hora <= :hasta
            GROUP BY date_trunc('day', l.fecha_hora), ts.id_tipo_sensor, ts.nombre_tipo, ts.unidad_medida
            ORDER BY dia ASC, ts.nombre_tipo ASC
            """, nativeQuery = true)
    List<LecturaDiariaProyeccion> buscarAgregadoDiario(@Param("idCultivo") Integer idCultivo,
                                                       @Param("desde") LocalDateTime desde,
                                                       @Param("hasta") LocalDateTime hasta);
}
