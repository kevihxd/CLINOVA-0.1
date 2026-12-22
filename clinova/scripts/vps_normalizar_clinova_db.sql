-- ============================================================================
-- CLINOVA - NORMALIZACION, INTEGRIDAD E INDICES DE clinova_db (IDEMPOTENTE)
-- Ejecutar siempre previo respaldo: mysqldump -> /opt/clinova/backups/
-- Patron VPS:
--   sudo docker exec -i clinova-mysql mysql -u root -p'Clinova2026' clinova_db < vps_normalizar_clinova_db.sql
-- ============================================================================

SET NAMES utf8mb4;
SET @prev_safe = @@SQL_SAFE_UPDATES;
SET SQL_SAFE_UPDATES = 0;

-- ----------------------------------------------------------------------------
-- 1. LIMPIEZA DE INTEGRIDAD REFERENCIAL Y DUPLICADOS
-- ----------------------------------------------------------------------------

-- 1.1 Eliminar filas huerfanas en hojas_vida_cargos (421 detectadas)
DELETE hvc FROM hojas_vida_cargos hvc
LEFT JOIN hojas_vida h ON h.id = hvc.hoja_vida_id
LEFT JOIN cargos c ON c.id = hvc.cargo_id
WHERE h.id IS NULL OR c.id IS NULL;

-- 1.2 Deduplicar pares repetidos (hoja_vida_id, cargo_id) en hojas_vida_cargos (42 detectados)
START TRANSACTION;
CREATE TEMPORARY TABLE tmp_hvc_dedup AS
SELECT DISTINCT hoja_vida_id, cargo_id FROM hojas_vida_cargos;
DELETE FROM hojas_vida_cargos;
INSERT INTO hojas_vida_cargos (hoja_vida_id, cargo_id)
SELECT hoja_vida_id, cargo_id FROM tmp_hvc_dedup;
DROP TEMPORARY TABLE tmp_hvc_dedup;
COMMIT;

-- 1.3 Eliminar filas huerfanas en documentos_historial (14 detectadas)
DELETE dh FROM documentos_historial dh
LEFT JOIN documentos d ON d.id = dh.documento_id
WHERE d.id IS NULL;

-- ----------------------------------------------------------------------------
-- 2. MIGRAR COLUMNAS VARCHAR(500) A TEXT (REGLA INNODB 65.535 BYTES)
-- ----------------------------------------------------------------------------
ALTER TABLE documentos MODIFY COLUMN ruta_archivo_local TEXT NULL;
ALTER TABLE hojas_vida MODIFY COLUMN foto_url TEXT NULL;
ALTER TABLE soportes MODIFY COLUMN ruta_archivo TEXT NOT NULL;
ALTER TABLE experiencia_laboral MODIFY COLUMN funciones TEXT NULL;
ALTER TABLE postulaciones MODIFY COLUMN ruta_archivo_privado TEXT NOT NULL;
ALTER TABLE apoyo_terapeutico_adjuntos MODIFY COLUMN ruta_almacenamiento TEXT NOT NULL;

-- ----------------------------------------------------------------------------
-- 3. INDICES FALTANTES Y ELIMINACION DE INDICES REDUNDANTES (IDEMPOTENTE)
-- ----------------------------------------------------------------------------
DROP PROCEDURE IF EXISTS clinova_ensure_index;
DROP PROCEDURE IF EXISTS clinova_drop_index;

DELIMITER $$
CREATE PROCEDURE clinova_ensure_index(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64),
    IN p_ddl TEXT
)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND INDEX_NAME = p_index
    ) THEN
        SET @sql_stmt = p_ddl;
        PREPARE stmt FROM @sql_stmt;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

CREATE PROCEDURE clinova_drop_index(
    IN p_table VARCHAR(64),
    IN p_index VARCHAR(64)
)
BEGIN
    IF EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE()
          AND TABLE_NAME = p_table
          AND INDEX_NAME = p_index
    ) THEN
        SET @sql_stmt = CONCAT('ALTER TABLE `', p_table, '` DROP INDEX `', p_index, '`');
        PREPARE stmt FROM @sql_stmt;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$
DELIMITER ;

-- Restriccion unica en hojas_vida_cargos para impedir futuros duplicados
CALL clinova_ensure_index('hojas_vida_cargos', 'uq_hvc_hv_cargo',
    'ALTER TABLE hojas_vida_cargos ADD UNIQUE KEY uq_hvc_hv_cargo (hoja_vida_id, cargo_id)');

-- Indices faltantes de alto impacto en consultas frecuentes
CALL clinova_ensure_index('actas', 'idx_actas_fecha',
    'CREATE INDEX idx_actas_fecha ON actas (fecha)');
CALL clinova_ensure_index('actas', 'idx_actas_proceso',
    'CREATE INDEX idx_actas_proceso ON actas (proceso(100))');
CALL clinova_ensure_index('actas', 'idx_actas_estado',
    'CREATE INDEX idx_actas_estado ON actas (estado(40))');
CALL clinova_ensure_index('actas_historial', 'idx_actas_hist_acta_id',
    'CREATE INDEX idx_actas_hist_acta_id ON actas_historial (acta_id)');
CALL clinova_ensure_index('hojas_vida_historial', 'idx_hv_hist_hv_id',
    'CREATE INDEX idx_hv_hist_hv_id ON hojas_vida_historial (hoja_vida_id)');
CALL clinova_ensure_index('comentarios_acta', 'idx_com_acta_id',
    'CREATE INDEX idx_com_acta_id ON comentarios_acta (acta_id)');
CALL clinova_ensure_index('curso_asignado', 'idx_curso_asig_usuario',
    'CREATE INDEX idx_curso_asig_usuario ON curso_asignado (usuario_id)');

-- Eliminar 2 indices redundantes en usuarios (ya cubiertos por llaves UNIQUE)
CALL clinova_drop_index('usuarios', 'idx_usu_persona_id');
CALL clinova_drop_index('usuarios', 'idx_usu_username');

DROP PROCEDURE IF EXISTS clinova_ensure_index;
DROP PROCEDURE IF EXISTS clinova_drop_index;

-- ----------------------------------------------------------------------------
-- 4. UNIFICACION DE CHARSET / COLLATION A utf8mb4_unicode_ci
--    (Se excluye actas aqui para no copiar 4.67 GB antes de desinflar base64;
--     actas se convierte inmediatamente despues del script Python.)
-- ----------------------------------------------------------------------------
ALTER DATABASE clinova_db CHARACTER SET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

SET FOREIGN_KEY_CHECKS = 0;
ALTER TABLE actas_historial CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE analisis_contexto CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE cargos CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE categorias_soporte CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE comentarios_acta CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE curso_asignado CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE curso_maestro CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE cursos CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE documentos CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE documentos_historial CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE educacion CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE experiencia_laboral CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE file_folder_map CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE hojas_vida CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE hojas_vida_historial CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE incapacidades CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE objetos CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE parte_interesada CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE perfiles_cargo CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE permisos CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE personas CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE plantilla_correo CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE plantillas CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE registro_vacuna CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE requisito_legal CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE sedes CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE soportes CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE sync_logs CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE tipos_documento CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE usuarios CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
ALTER TABLE vacuna CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
SET FOREIGN_KEY_CHECKS = 1;

-- ----------------------------------------------------------------------------
-- 5. ACTUALIZAR ESTADISTICAS DEL OPTIMIZADOR DE MYSQL 8.0
-- ----------------------------------------------------------------------------
ANALYZE TABLE documentos, documentos_historial, hojas_vida, hojas_vida_cargos,
              hojas_vida_historial, soportes, usuarios, personas, cargos,
              actas, actas_historial, curso_asignado;

SET SQL_SAFE_UPDATES = @prev_safe;

-- Verificacion final
SELECT 'hojas_vida_cargos_huerfanos' AS chequeo, COUNT(*) AS total
FROM hojas_vida_cargos hvc
LEFT JOIN hojas_vida h ON h.id = hvc.hoja_vida_id
LEFT JOIN cargos c ON c.id = hvc.cargo_id
WHERE h.id IS NULL OR c.id IS NULL
UNION ALL
SELECT 'hojas_vida_cargos_duplicados', COUNT(*)
FROM (SELECT hoja_vida_id, cargo_id FROM hojas_vida_cargos GROUP BY hoja_vida_id, cargo_id HAVING COUNT(*) > 1) t
UNION ALL
SELECT 'doc_historial_huerfano', COUNT(*)
FROM documentos_historial dh LEFT JOIN documentos d ON d.id = dh.documento_id WHERE d.id IS NULL;
