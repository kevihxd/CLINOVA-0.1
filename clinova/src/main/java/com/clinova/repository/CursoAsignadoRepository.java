package com.clinova.repository;

import com.clinova.entity.CursoAsignado;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CursoAsignadoRepository extends JpaRepository<CursoAsignado, Long> {
    List<CursoAsignado> findByUsuarioId(Long usuarioId);
    List<CursoAsignado> findByHojaVidaId(Long hojaVidaId);

    @Query("SELECT hv.id, u.id, UPPER(cm.nombre), UPPER(ca.estado) FROM CursoAsignado ca LEFT JOIN ca.hojaVida hv LEFT JOIN ca.usuario u JOIN ca.cursoMaestro cm WHERE ca.estado IS NOT NULL")
    List<Object[]> findAllResumenCursos();
}