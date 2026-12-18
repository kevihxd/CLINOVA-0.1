package com.clinova.repository;

import com.clinova.entity.VacanteAuditoria;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface VacanteAuditoriaRepository extends JpaRepository<VacanteAuditoria, Long> {
    List<VacanteAuditoria> findByVacanteIdOrderByFechaDesc(Long vacanteId);
}
