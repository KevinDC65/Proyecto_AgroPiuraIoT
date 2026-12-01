-- =====================================================================
-- AgroPiura IoT - Datos de demostración realistas de la región Piura (E1)
--
-- Carga catálogos, cuentas demo, 4 cultivos reales de Piura con
-- coordenadas válidas, 4 nodos IoT (3 en línea y 1 sin conexión),
-- 16 sensores, 16 umbrales agronómicos (MIDAGRI/FAO), 30 días de
-- lecturas generadas con generate_series (cada 2 horas), episodios de
-- alerta abiertos/cerrados, notificaciones y alertas de nodo.
--
-- Requisitos:
--   1. Base de datos creada con database/esquema.sql (PostgreSQL 15+).
--   2. Script 100 % idempotente: puede ejecutarse varias veces, antes o
--      después de arrancar la aplicación (DataSeeder), sin duplicar filas
--      ni violar restricciones únicas (incluida uq_lecturas_sensor_fecha).
--
-- Ejecución:
--   psql -h localhost -U postgres -d agropiura -v ON_ERROR_STOP=1 -f database/datos-demo.sql
--
-- Cuentas demo incluidas (coinciden con docs/10-usuarios-de-prueba.md;
-- SOLO para entorno local/demostración, nunca en producción):
--   - admin@agropiura.com       / AgroAdmin2026  (administrador de los 4 cultivos)
--   - colaborador@agropiura.com / AgroColab2026  (colaborador en Mango y Limón)
--   - usuario@agropiura.com     / AgroUser2026   (sin cultivos, prueba de aislamiento)
--
-- Tokens de nodos demo:
--   Se siembran hashes BCrypt de referencia; debido a la validación O(1) con formato
--   estructurado `ap_<idNodo>_<secreto>` (C3), para enviar telemetría en vivo contra
--   `POST /api/telemetria` regenera el token una vez desde `/cultivos/{id}` (botón
--   "Regenerar token") para obtener un Bearer válido ligado al ID generado.
-- =====================================================================

BEGIN;

SET search_path TO public;

-- ---------------------------------------------------------------------
-- 1. Catálogos base (roles y tipo_sensor), idempotentes con DataSeeder
-- ---------------------------------------------------------------------
INSERT INTO public.roles (nombre_rol)
VALUES ('administrador'), ('colaborador')
ON CONFLICT (nombre_rol) DO NOTHING;

INSERT INTO public.tipo_sensor (nombre_tipo, unidad_medida)
SELECT v.nombre_tipo, v.unidad_medida
FROM (VALUES
    ('humedad_suelo', '%'),
    ('temperatura_ambiente', '°C'),
    ('humedad_ambiente', '%'),
    ('ph_suelo', 'pH')
) AS v(nombre_tipo, unidad_medida)
WHERE NOT EXISTS (
    SELECT 1
    FROM public.tipo_sensor ts
    WHERE ts.nombre_tipo = v.nombre_tipo
);

-- ---------------------------------------------------------------------
-- 2. Usuarios de demostración (hashes BCrypt generados con Spring Security)
-- ---------------------------------------------------------------------
INSERT INTO public.usuarios (
    nombre, correo, contrasena, estado, fecha_registro, intentos_fallidos, bloqueado_hasta
)
VALUES
    (
        'Administrador Demo',
        'admin@agropiura.com',
        '$2a$10$s2yKtDt.5yPdm3MPWCa03u1DuYB6T9W6DXN7JeTN/F77/zTG8C4GO',
        'activo',
        CURRENT_DATE - 35,
        0,
        NULL
    ),
    (
        'Colaborador Demo',
        'colaborador@agropiura.com',
        '$2a$10$bXeP9uFWKeE69fC3XE9NXu/lYDY4LiAMTfbohnkyXsXswtTLfKFbq',
        'activo',
        CURRENT_DATE - 30,
        0,
        NULL
    ),
    (
        'Usuario Estándar Demo',
        'usuario@agropiura.com',
        '$2a$10$V0g/E5npHJibPr.UnmuL/.1w4kOkKkyVZqkwk5t7h5qhtPqM4zDB6',
        'activo',
        CURRENT_DATE - 20,
        0,
        NULL
    )
ON CONFLICT (correo) DO NOTHING;

-- ---------------------------------------------------------------------
-- 3. Cultivos de Piura, accesos, nodos, sensores, umbrales, 30 días de
--    lecturas, episodios de alerta, notificaciones y alertas de nodo
-- ---------------------------------------------------------------------
DO $$
DECLARE
    -- Referencia temporal sin zona horaria (coherente con timestamp without time zone)
    v_ahora TIMESTAMP := date_trunc('minute', LOCALTIMESTAMP);
    v_fin   TIMESTAMP := date_trunc('hour', LOCALTIMESTAMP);

    -- IDs de catálogos y usuarios
    v_rol_admin INTEGER;
    v_rol_colab INTEGER;
    v_admin_id  INTEGER;
    v_colab_id  INTEGER;

    v_tipo_hum_suelo INTEGER;
    v_tipo_temp_amb  INTEGER;
    v_tipo_hum_amb   INTEGER;
    v_tipo_ph_suelo  INTEGER;

    -- IDs de cultivos
    v_cultivo_mango  INTEGER;
    v_cultivo_limon  INTEGER;
    v_cultivo_banano INTEGER;
    v_cultivo_arroz  INTEGER;

    -- IDs de dispositivos IoT
    v_disp_mango  INTEGER;
    v_disp_limon  INTEGER;
    v_disp_banano INTEGER;
    v_disp_arroz  INTEGER;

    -- IDs de sensores (4 por dispositivo)
    v_s_mango_hs  INTEGER;
    v_s_mango_ta  INTEGER;
    v_s_mango_ha  INTEGER;
    v_s_mango_ph  INTEGER;

    v_s_limon_hs  INTEGER;
    v_s_limon_ta  INTEGER;
    v_s_limon_ha  INTEGER;
    v_s_limon_ph  INTEGER;

    v_s_banano_hs INTEGER;
    v_s_banano_ta INTEGER;
    v_s_banano_ha INTEGER;
    v_s_banano_ph INTEGER;

    v_s_arroz_hs  INTEGER;
    v_s_arroz_ta  INTEGER;
    v_s_arroz_ha  INTEGER;
    v_s_arroz_ph  INTEGER;

    -- IDs auxiliares para episodios de alerta
    v_umbral_id  INTEGER;
    v_lectura_id INTEGER;
    v_alerta_id  INTEGER;
BEGIN
    -- Resolver catálogos y usuarios
    SELECT id_rol INTO v_rol_admin FROM public.roles WHERE lower(nombre_rol) = 'administrador' LIMIT 1;
    SELECT id_rol INTO v_rol_colab FROM public.roles WHERE lower(nombre_rol) = 'colaborador' LIMIT 1;

    SELECT id_usuario INTO v_admin_id FROM public.usuarios WHERE correo = 'admin@agropiura.com';
    SELECT id_usuario INTO v_colab_id FROM public.usuarios WHERE correo = 'colaborador@agropiura.com';

    SELECT id_tipo_sensor INTO v_tipo_hum_suelo FROM public.tipo_sensor WHERE nombre_tipo = 'humedad_suelo' LIMIT 1;
    SELECT id_tipo_sensor INTO v_tipo_temp_amb  FROM public.tipo_sensor WHERE nombre_tipo = 'temperatura_ambiente' LIMIT 1;
    SELECT id_tipo_sensor INTO v_tipo_hum_amb   FROM public.tipo_sensor WHERE nombre_tipo = 'humedad_ambiente' LIMIT 1;
    SELECT id_tipo_sensor INTO v_tipo_ph_suelo  FROM public.tipo_sensor WHERE nombre_tipo = 'ph_suelo' LIMIT 1;

    -- -----------------------------------------------------------------
    -- 3.1 Cultivos reales de Piura (coordenadas dentro de la región)
    -- -----------------------------------------------------------------
    SELECT id_cultivo INTO v_cultivo_mango
    FROM public.cultivo WHERE nombre = 'Fundo San Lorenzo - Mango Kent' LIMIT 1;
    IF v_cultivo_mango IS NULL THEN
        INSERT INTO public.cultivo (nombre, tipo_cultivo, ubicacion, latitud, longitud, fecha_creacion, area_ha)
        VALUES ('Fundo San Lorenzo - Mango Kent', 'Mango', 'Tambogrande, Piura', -4.927000, -80.344000, CURRENT_DATE - 35, 8.50)
        RETURNING id_cultivo INTO v_cultivo_mango;
    END IF;

    SELECT id_cultivo INTO v_cultivo_limon
    FROM public.cultivo WHERE nombre = 'Parcela Alto Piura - Limón Sutil' LIMIT 1;
    IF v_cultivo_limon IS NULL THEN
        INSERT INTO public.cultivo (nombre, tipo_cultivo, ubicacion, latitud, longitud, fecha_creacion, area_ha)
        VALUES ('Parcela Alto Piura - Limón Sutil', 'Limón', 'Chulucanas, Piura', -5.092500, -80.162500, CURRENT_DATE - 35, 5.25)
        RETURNING id_cultivo INTO v_cultivo_limon;
    END IF;

    SELECT id_cultivo INTO v_cultivo_banano
    FROM public.cultivo WHERE nombre = 'Valle del Chira - Banano Orgánico' LIMIT 1;
    IF v_cultivo_banano IS NULL THEN
        INSERT INTO public.cultivo (nombre, tipo_cultivo, ubicacion, latitud, longitud, fecha_creacion, area_ha)
        VALUES ('Valle del Chira - Banano Orgánico', 'Banano', 'Sullana, Piura', -4.903900, -80.685300, CURRENT_DATE - 35, 6.40)
        RETURNING id_cultivo INTO v_cultivo_banano;
    END IF;

    SELECT id_cultivo INTO v_cultivo_arroz
    FROM public.cultivo WHERE nombre = 'Sector Catacaos - Arroz Bajo Piura' LIMIT 1;
    IF v_cultivo_arroz IS NULL THEN
        INSERT INTO public.cultivo (nombre, tipo_cultivo, ubicacion, latitud, longitud, fecha_creacion, area_ha)
        VALUES ('Sector Catacaos - Arroz Bajo Piura', 'Arroz', 'Catacaos, Bajo Piura', -5.266700, -80.678600, CURRENT_DATE - 35, 12.00)
        RETURNING id_cultivo INTO v_cultivo_arroz;
    END IF;

    -- -----------------------------------------------------------------
    -- 3.2 Accesos en usuario_cultivo (admin en los 4; colaborador en 2)
    -- -----------------------------------------------------------------
    INSERT INTO public.usuario_cultivo (id_usuario, id_cultivo, id_rol, fecha_asignada)
    VALUES
        (v_admin_id, v_cultivo_mango,  v_rol_admin, CURRENT_DATE - 35),
        (v_admin_id, v_cultivo_limon,  v_rol_admin, CURRENT_DATE - 35),
        (v_admin_id, v_cultivo_banano, v_rol_admin, CURRENT_DATE - 35),
        (v_admin_id, v_cultivo_arroz,  v_rol_admin, CURRENT_DATE - 35),
        (v_colab_id, v_cultivo_mango,  v_rol_colab, CURRENT_DATE - 30),
        (v_colab_id, v_cultivo_limon,  v_rol_colab, CURRENT_DATE - 30)
    ON CONFLICT (id_usuario, id_cultivo) DO NOTHING;

    -- -----------------------------------------------------------------
    -- 3.3 Dispositivos IoT (3 en línea, 1 sin conexión hace > 6 horas)
    -- -----------------------------------------------------------------
    -- Mango (EN_LINEA: reportó hace 5 min)
    SELECT cd.id_dispositivo INTO v_disp_mango
    FROM public.cultivo_dispositivo cd WHERE cd.id_cultivo = v_cultivo_mango ORDER BY cd.id_dispositivo LIMIT 1;
    IF v_disp_mango IS NULL THEN
        INSERT INTO public.dispositivo_iot (estado, fecha_instalacion, token_hash, ultima_conexion)
        VALUES (
            'activo',
            CURRENT_DATE - 32,
            '$2a$10$fIBkr4sxr8RR8qZ8nuSkOusptUgUweBVPdb7.aO.mk8D5lgx.WvoW',
            v_ahora - INTERVAL '5 minutes'
        )
        RETURNING id_dispositivo INTO v_disp_mango;

        INSERT INTO public.cultivo_dispositivo (id_cultivo, id_dispositivo, fecha_asignacion)
        VALUES (v_cultivo_mango, v_disp_mango, CURRENT_DATE - 32)
        ON CONFLICT (id_cultivo, id_dispositivo) DO NOTHING;
    END IF;

    -- Limón (EN_LINEA: reportó hace 12 min)
    SELECT cd.id_dispositivo INTO v_disp_limon
    FROM public.cultivo_dispositivo cd WHERE cd.id_cultivo = v_cultivo_limon ORDER BY cd.id_dispositivo LIMIT 1;
    IF v_disp_limon IS NULL THEN
        INSERT INTO public.dispositivo_iot (estado, fecha_instalacion, token_hash, ultima_conexion)
        VALUES (
            'activo',
            CURRENT_DATE - 32,
            '$2a$10$R18J49Ui1J.QHAVunNbowengDN64piBpjWlkBduCvMKTxZXsQnJHy',
            v_ahora - INTERVAL '12 minutes'
        )
        RETURNING id_dispositivo INTO v_disp_limon;

        INSERT INTO public.cultivo_dispositivo (id_cultivo, id_dispositivo, fecha_asignacion)
        VALUES (v_cultivo_limon, v_disp_limon, CURRENT_DATE - 32)
        ON CONFLICT (id_cultivo, id_dispositivo) DO NOTHING;
    END IF;

    -- Banano (EN_LINEA: reportó hace 8 min)
    SELECT cd.id_dispositivo INTO v_disp_banano
    FROM public.cultivo_dispositivo cd WHERE cd.id_cultivo = v_cultivo_banano ORDER BY cd.id_dispositivo LIMIT 1;
    IF v_disp_banano IS NULL THEN
        INSERT INTO public.dispositivo_iot (estado, fecha_instalacion, token_hash, ultima_conexion)
        VALUES (
            'activo',
            CURRENT_DATE - 32,
            '$2a$10$2U2VVg0yEjE3ObmvhZi6aOXTmGZYHbGlO8t9zkdUq6ylQYjiZQxcG',
            v_ahora - INTERVAL '8 minutes'
        )
        RETURNING id_dispositivo INTO v_disp_banano;

        INSERT INTO public.cultivo_dispositivo (id_cultivo, id_dispositivo, fecha_asignacion)
        VALUES (v_cultivo_banano, v_disp_banano, CURRENT_DATE - 32)
        ON CONFLICT (id_cultivo, id_dispositivo) DO NOTHING;
    END IF;

    -- Arroz (SIN_CONEXION: última conexión hace 10 horas, supera umbral de 6 h)
    SELECT cd.id_dispositivo INTO v_disp_arroz
    FROM public.cultivo_dispositivo cd WHERE cd.id_cultivo = v_cultivo_arroz ORDER BY cd.id_dispositivo LIMIT 1;
    IF v_disp_arroz IS NULL THEN
        INSERT INTO public.dispositivo_iot (estado, fecha_instalacion, token_hash, ultima_conexion)
        VALUES (
            'activo',
            CURRENT_DATE - 32,
            '$2a$10$gaVnmfnIImmEWzRepzeeou56nKRuKWDT7iPatTUBgVi7/oCPvJHce',
            v_ahora - INTERVAL '10 hours'
        )
        RETURNING id_dispositivo INTO v_disp_arroz;

        INSERT INTO public.cultivo_dispositivo (id_cultivo, id_dispositivo, fecha_asignacion)
        VALUES (v_cultivo_arroz, v_disp_arroz, CURRENT_DATE - 32)
        ON CONFLICT (id_cultivo, id_dispositivo) DO NOTHING;
    END IF;

    -- Vincular dispositivos al administrador en usuario_dispositivo
    INSERT INTO public.usuario_dispositivo (id_usuario, id_dispositivo, fecha_vinculacion, estado)
    SELECT v_admin_id, d.id_disp, CURRENT_DATE - 32, 'activo'
    FROM (VALUES (v_disp_mango), (v_disp_limon), (v_disp_banano), (v_disp_arroz)) AS d(id_disp)
    WHERE NOT EXISTS (
        SELECT 1 FROM public.usuario_dispositivo ud
        WHERE ud.id_usuario = v_admin_id AND ud.id_dispositivo = d.id_disp
    );

    -- -----------------------------------------------------------------
    -- 3.4 Sensores: un sensor por cada tipo_sensor en cada dispositivo
    -- -----------------------------------------------------------------
    INSERT INTO public.sensores (id_dispositivo, id_tipo_sensor)
    SELECT d.id_disp, ts.id_tipo_sensor
    FROM (VALUES (v_disp_mango), (v_disp_limon), (v_disp_banano), (v_disp_arroz)) AS d(id_disp)
    CROSS JOIN public.tipo_sensor ts
    WHERE NOT EXISTS (
        SELECT 1 FROM public.sensores s
        WHERE s.id_dispositivo = d.id_disp AND s.id_tipo_sensor = ts.id_tipo_sensor
    );

    SELECT id_sensor INTO v_s_mango_hs  FROM public.sensores WHERE id_dispositivo = v_disp_mango  AND id_tipo_sensor = v_tipo_hum_suelo LIMIT 1;
    SELECT id_sensor INTO v_s_mango_ta  FROM public.sensores WHERE id_dispositivo = v_disp_mango  AND id_tipo_sensor = v_tipo_temp_amb  LIMIT 1;
    SELECT id_sensor INTO v_s_mango_ha  FROM public.sensores WHERE id_dispositivo = v_disp_mango  AND id_tipo_sensor = v_tipo_hum_amb   LIMIT 1;
    SELECT id_sensor INTO v_s_mango_ph  FROM public.sensores WHERE id_dispositivo = v_disp_mango  AND id_tipo_sensor = v_tipo_ph_suelo  LIMIT 1;

    SELECT id_sensor INTO v_s_limon_hs  FROM public.sensores WHERE id_dispositivo = v_disp_limon  AND id_tipo_sensor = v_tipo_hum_suelo LIMIT 1;
    SELECT id_sensor INTO v_s_limon_ta  FROM public.sensores WHERE id_dispositivo = v_disp_limon  AND id_tipo_sensor = v_tipo_temp_amb  LIMIT 1;
    SELECT id_sensor INTO v_s_limon_ha  FROM public.sensores WHERE id_dispositivo = v_disp_limon  AND id_tipo_sensor = v_tipo_hum_amb   LIMIT 1;
    SELECT id_sensor INTO v_s_limon_ph  FROM public.sensores WHERE id_dispositivo = v_disp_limon  AND id_tipo_sensor = v_tipo_ph_suelo  LIMIT 1;

    SELECT id_sensor INTO v_s_banano_hs FROM public.sensores WHERE id_dispositivo = v_disp_banano AND id_tipo_sensor = v_tipo_hum_suelo LIMIT 1;
    SELECT id_sensor INTO v_s_banano_ta FROM public.sensores WHERE id_dispositivo = v_disp_banano AND id_tipo_sensor = v_tipo_temp_amb  LIMIT 1;
    SELECT id_sensor INTO v_s_banano_ha FROM public.sensores WHERE id_dispositivo = v_disp_banano AND id_tipo_sensor = v_tipo_hum_amb   LIMIT 1;
    SELECT id_sensor INTO v_s_banano_ph FROM public.sensores WHERE id_dispositivo = v_disp_banano AND id_tipo_sensor = v_tipo_ph_suelo  LIMIT 1;

    SELECT id_sensor INTO v_s_arroz_hs  FROM public.sensores WHERE id_dispositivo = v_disp_arroz  AND id_tipo_sensor = v_tipo_hum_suelo LIMIT 1;
    SELECT id_sensor INTO v_s_arroz_ta  FROM public.sensores WHERE id_dispositivo = v_disp_arroz  AND id_tipo_sensor = v_tipo_temp_amb  LIMIT 1;
    SELECT id_sensor INTO v_s_arroz_ha  FROM public.sensores WHERE id_dispositivo = v_disp_arroz  AND id_tipo_sensor = v_tipo_hum_amb   LIMIT 1;
    SELECT id_sensor INTO v_s_arroz_ph  FROM public.sensores WHERE id_dispositivo = v_disp_arroz  AND id_tipo_sensor = v_tipo_ph_suelo  LIMIT 1;

    -- -----------------------------------------------------------------
    -- 3.5 Umbrales agronómicos por cultivo (referencia MIDAGRI / FAO)
    -- -----------------------------------------------------------------
    INSERT INTO public.umbrales (id_cultivo, id_tipo_sensor, valor_minimo, valor_maximo)
    VALUES
        -- Mango (Tambogrande)
        (v_cultivo_mango,  v_tipo_hum_suelo, 30.00,  70.00),
        (v_cultivo_mango,  v_tipo_temp_amb,  16.00,  32.00),
        (v_cultivo_mango,  v_tipo_hum_amb,   65.00, 100.00),
        (v_cultivo_mango,  v_tipo_ph_suelo,   5.50,   7.50),
        -- Limón (Chulucanas)
        (v_cultivo_limon,  v_tipo_hum_suelo, 35.00,  70.00),
        (v_cultivo_limon,  v_tipo_temp_amb,  23.00,  30.00),
        (v_cultivo_limon,  v_tipo_hum_amb,   65.00,  70.00),
        (v_cultivo_limon,  v_tipo_ph_suelo,   6.00,   7.00),
        -- Banano (Sullana)
        (v_cultivo_banano, v_tipo_hum_suelo, 45.00,  80.00),
        (v_cultivo_banano, v_tipo_temp_amb,  25.00,  30.00),
        (v_cultivo_banano, v_tipo_hum_amb,   80.00, 100.00),
        (v_cultivo_banano, v_tipo_ph_suelo,   5.00,   7.00),
        -- Arroz (Bajo Piura / Catacaos)
        (v_cultivo_arroz,  v_tipo_hum_suelo, 60.00,  95.00),
        (v_cultivo_arroz,  v_tipo_temp_amb,  20.00,  35.00),
        (v_cultivo_arroz,  v_tipo_hum_amb,   65.00, 100.00),
        (v_cultivo_arroz,  v_tipo_ph_suelo,   5.50,   7.00)
    ON CONFLICT (id_cultivo, id_tipo_sensor) DO NOTHING;

    -- -----------------------------------------------------------------
    -- 3.6 Lecturas de los últimos 30 días (cada 2 h con generate_series)
    --     Todos los valores respetan RangoFisico y uq_lecturas_sensor_fecha
    -- -----------------------------------------------------------------

    -- --- MANGO (Tambogrande) ---
    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_mango_hs) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_mango_hs,
               LEAST(100.00, GREATEST(0.00, ROUND((
                   50.0 + 9.0 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.08)
                        + 2.5 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.26)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_mango_ta) THEN
        -- Incluye episodio abierto de ola de calor en las últimas 3 lecturas (hasta 37.40 °C)
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_mango_ta,
               CASE
                   WHEN gs.ts = v_fin - INTERVAL '4 hours' THEN 34.20
                   WHEN gs.ts = v_fin - INTERVAL '2 hours' THEN 36.50
                   WHEN gs.ts = v_fin                      THEN 37.40
                   ELSE LEAST(60.00, GREATEST(-10.00, ROUND((
                       25.5 + 4.2 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                            + 1.0 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.05)
                   )::numeric, 2)))
               END,
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_mango_ha) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_mango_ha,
               LEAST(100.00, GREATEST(0.00, ROUND((
                   76.0 - 6.0 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                        + 2.0 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.04)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_mango_ph) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_mango_ph,
               LEAST(14.00, GREATEST(0.00, ROUND((
                   6.45 + 0.18 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.02)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    -- --- LIMÓN (Chulucanas) ---
    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_limon_hs) THEN
        -- Incluye episodio abierto de déficit hídrico en las últimas 3 lecturas (baja hasta 28.50 %)
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_limon_hs,
               CASE
                   WHEN gs.ts = v_fin - INTERVAL '4 hours' THEN 31.80
                   WHEN gs.ts = v_fin - INTERVAL '2 hours' THEN 29.40
                   WHEN gs.ts = v_fin                      THEN 28.50
                   ELSE LEAST(100.00, GREATEST(0.00, ROUND((
                       52.0 + 8.0 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.07 + 1.0)
                            + 2.0 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.20)
                   )::numeric, 2)))
               END,
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_limon_ta) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_limon_ta,
               LEAST(60.00, GREATEST(-10.00, ROUND((
                   26.5 + 2.4 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                        + 0.5 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.04)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_limon_ha) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_limon_ha,
               LEAST(100.00, GREATEST(0.00, ROUND((
                   67.5 - 1.5 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                        + 0.4 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.05)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_limon_ph) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_limon_ph,
               LEAST(14.00, GREATEST(0.00, ROUND((
                   6.50 + 0.15 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.018 + 0.5)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    -- --- BANANO (Sullana) ---
    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_banano_hs) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_banano_hs,
               LEAST(100.00, GREATEST(0.00, ROUND((
                   63.0 + 9.0 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.06 + 2.0)
                        + 2.0 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.18)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_banano_ta) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_banano_ta,
               LEAST(60.00, GREATEST(-10.00, ROUND((
                   27.5 + 1.6 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                        + 0.4 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.03)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_banano_ha) THEN
        -- Incluye episodio histórico cerrado hace 5 días (humedad baja hasta 78.40 %)
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_banano_ha,
               CASE
                   WHEN gs.ts = v_fin - INTERVAL '5 days'                    THEN 79.10
                   WHEN gs.ts = v_fin - INTERVAL '5 days' + INTERVAL '2 hours' THEN 78.40
                   ELSE LEAST(100.00, GREATEST(0.00, ROUND((
                       88.0 - 4.0 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                            + 1.5 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.05)
                   )::numeric, 2)))
               END,
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_banano_ph) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_banano_ph,
               LEAST(14.00, GREATEST(0.00, ROUND((
                   6.10 + 0.20 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.015 + 1.2)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin, INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    -- --- ARROZ (Catacaos, Bajo Piura) - sin lecturas en las últimas 10 h (nodo desconectado) ---
    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_arroz_hs) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_arroz_hs,
               LEAST(100.00, GREATEST(0.00, ROUND((
                   78.0 + 7.5 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.05 + 0.8)
                        + 2.0 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.15)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin - INTERVAL '10 hours', INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_arroz_ta) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_arroz_ta,
               LEAST(60.00, GREATEST(-10.00, ROUND((
                   27.8 + 4.0 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                        + 1.2 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.04)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin - INTERVAL '10 hours', INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_arroz_ha) THEN
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_arroz_ha,
               LEAST(100.00, GREATEST(0.00, ROUND((
                   79.0 - 6.0 * sin((EXTRACT(HOUR FROM gs.ts) - 8) * pi() / 12.0)
                        + 2.0 * cos((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.04)
               )::numeric, 2))),
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin - INTERVAL '10 hours', INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM public.lecturas WHERE id_sensor = v_s_arroz_ph) THEN
        -- Incluye episodio histórico cerrado hace 12 días (pH ácido hasta 5.25)
        INSERT INTO public.lecturas (id_sensor, valor, fecha_hora)
        SELECT v_s_arroz_ph,
               CASE
                   WHEN gs.ts = v_fin - INTERVAL '12 days'                     THEN 5.35
                   WHEN gs.ts = v_fin - INTERVAL '12 days' + INTERVAL '2 hours' THEN 5.25
                   ELSE LEAST(14.00, GREATEST(0.00, ROUND((
                       6.25 + 0.18 * sin((EXTRACT(EPOCH FROM gs.ts) / 3600.0) * 0.02 + 2.1)
                   )::numeric, 2)))
               END,
               gs.ts
        FROM generate_series(v_fin - INTERVAL '30 days', v_fin - INTERVAL '10 hours', INTERVAL '2 hours') AS gs(ts)
        ON CONFLICT (id_sensor, fecha_hora) DO NOTHING;
    END IF;

    -- -----------------------------------------------------------------
    -- 3.7 Episodios de alerta agronómica (2 abiertos y 2 cerrados)
    --     + notificaciones por usuario con acceso al cultivo
    -- -----------------------------------------------------------------

    -- Episodio 1: Mango - Temperatura ambiente alta (ABIERTA, CRÍTICA, no atendida)
    SELECT id_umbral INTO v_umbral_id
    FROM public.umbrales WHERE id_cultivo = v_cultivo_mango AND id_tipo_sensor = v_tipo_temp_amb;
    SELECT id_lectura INTO v_lectura_id
    FROM public.lecturas WHERE id_sensor = v_s_mango_ta AND valor > 32.00 ORDER BY fecha_hora ASC LIMIT 1;

    IF v_umbral_id IS NOT NULL AND v_lectura_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM public.alertas WHERE id_umbral = v_umbral_id AND estado = 'abierta' AND direccion = 'alto') THEN
        INSERT INTO public.alertas (
            id_lectura, id_umbral, mensaje, fecha_alerta, atendida,
            estado, severidad, direccion, valor_extremo, cantidad_lecturas, fecha_cierre
        )
        VALUES (
            v_lectura_id,
            v_umbral_id,
            'Lectura 37.40 por encima del máximo [16.00 - 32.00] (3 lecturas)',
            v_fin - INTERVAL '4 hours',
            false,
            'abierta',
            'critica',
            'alto',
            37.40,
            3,
            NULL
        )
        RETURNING id_alerta INTO v_alerta_id;

        INSERT INTO public.notificacion_usuario (id_alerta, id_usuario, leido, fecha_lectura)
        SELECT v_alerta_id, uc.id_usuario, false, NULL
        FROM public.usuario_cultivo uc
        WHERE uc.id_cultivo = v_cultivo_mango
          AND NOT EXISTS (
              SELECT 1 FROM public.notificacion_usuario nu
              WHERE nu.id_alerta = v_alerta_id AND nu.id_usuario = uc.id_usuario
          );
    END IF;

    -- Episodio 2: Limón - Humedad de suelo baja (ABIERTA, MODERADA, no atendida)
    SELECT id_umbral INTO v_umbral_id
    FROM public.umbrales WHERE id_cultivo = v_cultivo_limon AND id_tipo_sensor = v_tipo_hum_suelo;
    SELECT id_lectura INTO v_lectura_id
    FROM public.lecturas WHERE id_sensor = v_s_limon_hs AND valor < 35.00 ORDER BY fecha_hora ASC LIMIT 1;

    IF v_umbral_id IS NOT NULL AND v_lectura_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM public.alertas WHERE id_umbral = v_umbral_id AND estado = 'abierta' AND direccion = 'bajo') THEN
        INSERT INTO public.alertas (
            id_lectura, id_umbral, mensaje, fecha_alerta, atendida,
            estado, severidad, direccion, valor_extremo, cantidad_lecturas, fecha_cierre
        )
        VALUES (
            v_lectura_id,
            v_umbral_id,
            'Lectura 28.50 por debajo del mínimo [35.00 - 70.00] (3 lecturas)',
            v_fin - INTERVAL '4 hours',
            false,
            'abierta',
            'moderada',
            'bajo',
            28.50,
            3,
            NULL
        )
        RETURNING id_alerta INTO v_alerta_id;

        INSERT INTO public.notificacion_usuario (id_alerta, id_usuario, leido, fecha_lectura)
        SELECT v_alerta_id, uc.id_usuario, false, NULL
        FROM public.usuario_cultivo uc
        WHERE uc.id_cultivo = v_cultivo_limon
          AND NOT EXISTS (
              SELECT 1 FROM public.notificacion_usuario nu
              WHERE nu.id_alerta = v_alerta_id AND nu.id_usuario = uc.id_usuario
          );
    END IF;

    -- Episodio 3: Banano - Humedad ambiente baja (CERRADA, LEVE, atendida)
    SELECT id_umbral INTO v_umbral_id
    FROM public.umbrales WHERE id_cultivo = v_cultivo_banano AND id_tipo_sensor = v_tipo_hum_amb;
    SELECT id_lectura INTO v_lectura_id
    FROM public.lecturas WHERE id_sensor = v_s_banano_ha AND valor < 80.00 ORDER BY fecha_hora ASC LIMIT 1;

    IF v_umbral_id IS NOT NULL AND v_lectura_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM public.alertas WHERE id_umbral = v_umbral_id AND estado = 'cerrada' AND direccion = 'bajo') THEN
        INSERT INTO public.alertas (
            id_lectura, id_umbral, mensaje, fecha_alerta, atendida,
            estado, severidad, direccion, valor_extremo, cantidad_lecturas, fecha_cierre
        )
        VALUES (
            v_lectura_id,
            v_umbral_id,
            'Lectura 78.40 por debajo del mínimo [80.00 - 100.00] (2 lecturas)',
            v_fin - INTERVAL '5 days',
            true,
            'cerrada',
            'leve',
            'bajo',
            78.40,
            2,
            v_fin - INTERVAL '5 days' + INTERVAL '4 hours'
        )
        RETURNING id_alerta INTO v_alerta_id;

        INSERT INTO public.notificacion_usuario (id_alerta, id_usuario, leido, fecha_lectura)
        SELECT v_alerta_id, uc.id_usuario, true, v_fin - INTERVAL '5 days' + INTERVAL '4 hours'
        FROM public.usuario_cultivo uc
        WHERE uc.id_cultivo = v_cultivo_banano
          AND NOT EXISTS (
              SELECT 1 FROM public.notificacion_usuario nu
              WHERE nu.id_alerta = v_alerta_id AND nu.id_usuario = uc.id_usuario
          );
    END IF;

    -- Episodio 4: Arroz - pH de suelo bajo (CERRADA, MODERADA, atendida)
    SELECT id_umbral INTO v_umbral_id
    FROM public.umbrales WHERE id_cultivo = v_cultivo_arroz AND id_tipo_sensor = v_tipo_ph_suelo;
    SELECT id_lectura INTO v_lectura_id
    FROM public.lecturas WHERE id_sensor = v_s_arroz_ph AND valor < 5.50 ORDER BY fecha_hora ASC LIMIT 1;

    IF v_umbral_id IS NOT NULL AND v_lectura_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM public.alertas WHERE id_umbral = v_umbral_id AND estado = 'cerrada' AND direccion = 'bajo') THEN
        INSERT INTO public.alertas (
            id_lectura, id_umbral, mensaje, fecha_alerta, atendida,
            estado, severidad, direccion, valor_extremo, cantidad_lecturas, fecha_cierre
        )
        VALUES (
            v_lectura_id,
            v_umbral_id,
            'Lectura 5.25 por debajo del mínimo [5.50 - 7.00] (2 lecturas)',
            v_fin - INTERVAL '12 days',
            true,
            'cerrada',
            'moderada',
            'bajo',
            5.25,
            2,
            v_fin - INTERVAL '12 days' + INTERVAL '4 hours'
        )
        RETURNING id_alerta INTO v_alerta_id;

        INSERT INTO public.notificacion_usuario (id_alerta, id_usuario, leido, fecha_lectura)
        SELECT v_alerta_id, uc.id_usuario, true, v_fin - INTERVAL '12 days' + INTERVAL '4 hours'
        FROM public.usuario_cultivo uc
        WHERE uc.id_cultivo = v_cultivo_arroz
          AND NOT EXISTS (
              SELECT 1 FROM public.notificacion_usuario nu
              WHERE nu.id_alerta = v_alerta_id AND nu.id_usuario = uc.id_usuario
          );
    END IF;

    -- -----------------------------------------------------------------
    -- 3.8 Alertas operativas de nodo (alerta_nodo)
    -- -----------------------------------------------------------------
    -- Alerta abierta para el nodo desconectado de Arroz (Catacaos)
    IF NOT EXISTS (
        SELECT 1 FROM public.alerta_nodo
        WHERE id_dispositivo = v_disp_arroz AND id_cultivo = v_cultivo_arroz AND estado = 'abierta'
    ) THEN
        INSERT INTO public.alerta_nodo (
            id_dispositivo, id_cultivo, tipo, estado, severidad,
            mensaje, fecha_alerta, fecha_cierre, atendida
        )
        VALUES (
            v_disp_arroz,
            v_cultivo_arroz,
            'nodo_sin_conexion',
            'abierta',
            'moderada',
            'Nodo #' || v_disp_arroz || ' sin reportar lecturas hace más de 6 h',
            v_ahora - INTERVAL '4 hours',
            NULL,
            false
        );
    END IF;

    -- Alerta histórica cerrada para el nodo de Mango (reconectado tras mantenimiento)
    IF NOT EXISTS (
        SELECT 1 FROM public.alerta_nodo
        WHERE id_dispositivo = v_disp_mango AND id_cultivo = v_cultivo_mango AND estado = 'cerrada'
    ) THEN
        INSERT INTO public.alerta_nodo (
            id_dispositivo, id_cultivo, tipo, estado, severidad,
            mensaje, fecha_alerta, fecha_cierre, atendida
        )
        VALUES (
            v_disp_mango,
            v_cultivo_mango,
            'nodo_sin_conexion',
            'cerrada',
            'moderada',
            'Nodo #' || v_disp_mango || ' sin reportar lecturas hace más de 6 h',
            v_ahora - INTERVAL '9 days',
            v_ahora - INTERVAL '9 days' + INTERVAL '2 hours',
            true
        );
    END IF;

    -- -----------------------------------------------------------------
    -- 3.9 Trazas iniciales de auditoría del alta de los nodos demo
    -- -----------------------------------------------------------------
    INSERT INTO public.auditoria (id_usuario, accion, entidad, id_entidad, detalle, fecha)
    SELECT v_admin_id, 'NODO_REGISTRADO', 'dispositivo', d.id_disp,
           'Nodo #' || d.id_disp || ' registrado en cultivo #' || d.id_cult,
           v_ahora - INTERVAL '32 days'
    FROM (VALUES
        (v_disp_mango,  v_cultivo_mango),
        (v_disp_limon,  v_cultivo_limon),
        (v_disp_banano, v_cultivo_banano),
        (v_disp_arroz,  v_cultivo_arroz)
    ) AS d(id_disp, id_cult)
    WHERE NOT EXISTS (
        SELECT 1 FROM public.auditoria a
        WHERE a.accion = 'NODO_REGISTRADO'
          AND a.entidad = 'dispositivo'
          AND a.id_entidad = d.id_disp
    );
END $$;

COMMIT;
