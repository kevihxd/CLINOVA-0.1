package com.clinova.repository;

import com.clinova.entity.SigRiesgoAdministrativo;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SigRiesgoAdministrativoRepository extends JpaRepository<SigRiesgoAdministrativo, Long> {
    List<SigRiesgoAdministrativo> findAllByOrderByAnioDescProcesoAscIdAsc();
}
