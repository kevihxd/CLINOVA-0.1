package com.clinova.repository;

import com.clinova.entity.ThListadoComplemento;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ThListadoComplementoRepository extends JpaRepository<ThListadoComplemento, Long> {
    Optional<ThListadoComplemento> findByDocumento(String documento);
}
