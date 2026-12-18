package com.clinova.repository;

import com.clinova.entity.Postulacion;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface PostulacionRepository extends JpaRepository<Postulacion, Long> {
    List<Postulacion> findByVacante_IdOrderByFechaPostulacionDesc(Long vacanteId);
    List<Postulacion> findByVacante_IdAndEstadoOrderByFechaPostulacionDesc(Long vacanteId, String estado);
    List<Postulacion> findByEstadoOrderByFechaPostulacionDesc(String estado);
    long countByVacante_Id(Long vacanteId);
    long countByVacante_IdAndEstado(Long vacanteId, String estado);
    boolean existsByVacante_IdAndNumeroDocumentoIgnoreCase(Long vacanteId, String numeroDocumento);
    boolean existsByVacante_IdAndCorreoIgnoreCase(Long vacanteId, String correo);

    @Query("SELECT p FROM Postulacion p JOIN FETCH p.vacante WHERE p.id = :id")
    Optional<Postulacion> findByIdWithVacante(@Param("id") Long id);

    @Query("SELECT p FROM Postulacion p JOIN FETCH p.vacante v LEFT JOIN FETCH v.cargo LEFT JOIN FETCH v.sede WHERE p.estado = 'EN_BANCO' ORDER BY v.fechaCierreReal DESC, p.fechaPostulacion DESC")
    List<Postulacion> findAllEnBancoWithVacante();
}
