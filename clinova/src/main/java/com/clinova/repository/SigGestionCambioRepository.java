package com.clinova.repository;

import com.clinova.entity.SigGestionCambio;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SigGestionCambioRepository extends JpaRepository<SigGestionCambio, Long> {
    List<SigGestionCambio> findAllByOrderByFechaElaboracionDescIdDesc();
}
