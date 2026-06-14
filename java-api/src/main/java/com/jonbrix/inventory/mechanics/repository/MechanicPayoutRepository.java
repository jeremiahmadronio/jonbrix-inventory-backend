package com.jonbrix.inventory.mechanics.repository;

import com.jonbrix.inventory.mechanics.model.MechanicPayout;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface MechanicPayoutRepository extends JpaRepository<MechanicPayout, Long> {

    List<MechanicPayout> findByMechanicMechanicIdOrderByPayoutDateDesc(Long mechanicId);
}
