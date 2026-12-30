package com.clinova.repository;

import com.clinova.entity.ThDosisVacuna;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ThDosisVacunaRepository extends JpaRepository<ThDosisVacuna, Long> {
    List<ThDosisVacuna> findAllByOrderByDocumentoAscFechaAplicacionAsc();
}
