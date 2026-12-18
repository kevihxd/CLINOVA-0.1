package com.clinova.repository;

import com.clinova.entity.PlantillaCorreo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PlantillaCorreoRepository extends JpaRepository<PlantillaCorreo, Long> {
    Optional<PlantillaCorreo> findByNombreIgnoreCase(String nombre);
}
