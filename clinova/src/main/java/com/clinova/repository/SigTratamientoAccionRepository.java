package com.clinova.repository;

import com.clinova.entity.SigTratamientoAccion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SigTratamientoAccionRepository extends JpaRepository<SigTratamientoAccion, Long> {

    List<SigTratamientoAccion> findAllByOrderByAnioDescTipoAccionAscConsecutivoAsc();

    @Query("SELECT COALESCE(MAX(a.consecutivo), 0) FROM SigTratamientoAccion a WHERE a.tipoAccion = :tipo AND a.anio = :anio")
    Integer findMaxConsecutivoByTipoAndAnio(@Param("tipo") String tipo, @Param("anio") Integer anio);
}
