package com.clinova.repository;

import com.clinova.entity.SigRiesgoAmfe;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface SigRiesgoAmfeRepository extends JpaRepository<SigRiesgoAmfe, Long> {
    List<SigRiesgoAmfe> findAllByOrderByAnioDescProcesoAscIdAsc();
}
