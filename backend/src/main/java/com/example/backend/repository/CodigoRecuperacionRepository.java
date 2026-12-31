package com.example.backend.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.backend.entity.CodigoRecuperacion;

@Repository
public interface CodigoRecuperacionRepository extends JpaRepository<CodigoRecuperacion, Long> {

    Optional<CodigoRecuperacion> findFirstByCorreoOrderByFechaCreacionDesc(String correo);

    @Modifying
    @Query("DELETE FROM CodigoRecuperacion c WHERE c.correo = :correo")
    void eliminarPorCorreo(@Param("correo") String correo);

    @Modifying
    @Query("DELETE FROM CodigoRecuperacion c WHERE c.expiracion < :limite")
    int eliminarExpiradosAntesDe(@Param("limite") LocalDateTime limite);
}
