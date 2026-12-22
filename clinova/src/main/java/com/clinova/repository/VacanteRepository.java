package com.clinova.repository;

import com.clinova.entity.Vacante;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface VacanteRepository extends JpaRepository<Vacante, Long> {
    @EntityGraph(attributePaths = {"cargo", "sede"})
    List<Vacante> findAllByOrderByFechaCreacionDesc();

    @EntityGraph(attributePaths = {"cargo", "sede"})
    List<Vacante> findByEstadoOrderByFechaCreacionDesc(String estado);

    @EntityGraph(attributePaths = {"cargo", "sede"})
    @Override
    Optional<Vacante> findById(Long id);
}
