package com.clinova.repository;

import com.clinova.entity.HojaVida;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface HojaVidaRepository extends JpaRepository<HojaVida, Long> {
    Optional<HojaVida> findByCedula(String cedula);
    Optional<HojaVida> findByUsuario_Id(Long usuarioId);
    Optional<HojaVida> findByKawakId(Long kawakId);

    // IMPORTANTE: solo 1 colección List (cargos) en EntityGraph para evitar MultipleBagFetchException.
    // sedes se carga eficientemente vía @BatchSize(size = 200).
    @EntityGraph(attributePaths = {"cargos", "usuario", "usuario.cargo"})
    @Query("""
        SELECT DISTINCT h FROM HojaVida h
        LEFT JOIN h.usuario u
        WHERE LOWER(h.cedula) = LOWER(:query)
           OR LOWER(h.cedula) LIKE LOWER(CONCAT(:query, '%'))
           OR LOWER(CONCAT(COALESCE(h.nombres, ''), ' ', COALESCE(h.apellidos, ''))) LIKE LOWER(CONCAT('%', :query, '%'))
           OR LOWER(h.nombres) LIKE LOWER(CONCAT('%', :query, '%'))
           OR LOWER(h.apellidos) LIKE LOWER(CONCAT('%', :query, '%'))
           OR (u IS NOT NULL AND LOWER(u.username) = LOWER(:query))
        ORDER BY h.id DESC
    """)
    List<HojaVida> buscarPorCedulaONombre(@Param("query") String query, Pageable pageable);

    default List<HojaVida> buscarPorCedulaONombre(String query) {
        return buscarPorCedulaONombre(query, Pageable.ofSize(10));
    }

    /**
     * Carga todas las hojas de vida con usuario y cargos en 1 query + sedes en batch (@BatchSize).
     * Evita MultipleBagFetchException y evita N+1.
     */
    @EntityGraph(attributePaths = {"cargos", "usuario", "usuario.cargo"})
    @Query("SELECT DISTINCT h FROM HojaVida h ORDER BY h.id DESC")
    List<HojaVida> findAllWithDetails();
}