package com.clinova.repository;

import com.clinova.entity.SigIndicador;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SigIndicadorRepository extends JpaRepository<SigIndicador, Long> {

    @EntityGraph(attributePaths = {"mediciones"})
    List<SigIndicador> findAllByOrderByAnioDescProcesoAscCodigoAsc();

    @EntityGraph(attributePaths = {"mediciones"})
    @Override
    Optional<SigIndicador> findById(Long id);
}
