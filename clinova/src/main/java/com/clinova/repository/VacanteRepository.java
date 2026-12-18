package com.clinova.repository;

import com.clinova.entity.Vacante;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VacanteRepository extends JpaRepository<Vacante, Long> {
    List<Vacante> findAllByOrderByFechaCreacionDesc();
    List<Vacante> findByEstadoOrderByFechaCreacionDesc(String estado);
}
