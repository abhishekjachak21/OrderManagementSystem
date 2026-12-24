package com.example.productservice.repository;

import com.example.productservice.entity.InventoryReservation;
import com.example.productservice.entity.ReservationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface InventoryReservationRepository
        extends JpaRepository<InventoryReservation, Long> {

    Optional<InventoryReservation> findByOrderId(Long orderId);

    /**
     * Compare-and-set state transition. The WHERE clause guarantees that only
     * one concurrent caller can move a reservation out of its expected state.
     * Clearing the persistence context avoids stale managed entity values.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE InventoryReservation r
               SET r.status = :newStatus
             WHERE r.orderId = :orderId
               AND r.status = :currentStatus
            """)
    int updateReservationStatus(
            @Param("orderId") Long orderId,
            @Param("currentStatus") ReservationStatus currentStatus,
            @Param("newStatus") ReservationStatus newStatus
    );
}
