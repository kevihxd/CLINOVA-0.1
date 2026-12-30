package com.clinova.repository;

import com.clinova.entity.Soporte;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SoporteRepository extends JpaRepository<Soporte, Long> {
    List<Soporte> findByHojaVidaId(Long hojaVidaId);
    List<Soporte> findByHojaVidaIdOrderByIdDesc(Long hojaVidaId);

    @Query("SELECT s FROM Soporte s WHERE s.hojaVida.id = :hojaVidaId ORDER BY CASE WHEN s.orden IS NULL THEN 1 ELSE 0 END ASC, s.orden ASC, s.id DESC")
    List<Soporte> findByHojaVidaIdOrdenado(@Param("hojaVidaId") Long hojaVidaId);

    @Query("SELECT MIN(s.orden) FROM Soporte s WHERE s.hojaVida.id = :hojaVidaId AND s.tipoDocumento = :tipoDocumento AND s.orden IS NOT NULL")
    Integer findMinOrdenByHojaVidaIdAndTipoDocumento(@Param("hojaVidaId") Long hojaVidaId, @Param("tipoDocumento") String tipoDocumento);

    @Query("SELECT s FROM Soporte s WHERE s.hojaVida.id = :hojaVidaId AND s.tipoDocumento = :tipoDocumento ORDER BY CASE WHEN s.orden IS NULL THEN 1 ELSE 0 END ASC, s.orden ASC, s.id DESC")
    List<Soporte> findByHojaVidaIdAndTipoDocumentoOrdenado(@Param("hojaVidaId") Long hojaVidaId, @Param("tipoDocumento") String tipoDocumento);

    @Query("SELECT s FROM Soporte s LEFT JOIN FETCH s.hojaVida WHERE s.id = :id")
    Optional<Soporte> findByIdWithHojaVida(@Param("id") Long id);

    @Query("SELECT s.hojaVida.id, UPPER(s.tipoDocumento) FROM Soporte s WHERE s.hojaVida IS NOT NULL AND s.tipoDocumento IS NOT NULL AND (s.estado IS NULL OR UPPER(s.estado) <> 'RECHAZADO')")
    List<Object[]> findAllHojaVidaIdAndTipoDocumentoActivos();
}