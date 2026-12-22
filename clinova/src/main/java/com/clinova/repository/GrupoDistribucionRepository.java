package com.clinova.repository;

import com.clinova.entity.GrupoDistribucion;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface GrupoDistribucionRepository extends JpaRepository<GrupoDistribucion, Long> {
    Optional<GrupoDistribucion> findByNombreIgnoreCase(String nombre);
    boolean existsByNombreIgnoreCase(String nombre);

    @EntityGraph(attributePaths = {"integrantes", "cargos"})
    @Query("SELECT DISTINCT g FROM GrupoDistribucion g WHERE g.activo = true OR g.activo IS NULL")
    List<GrupoDistribucion> findAllActiveWithMembers();
}
