package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Spring Data repository for {@link Payment}. */
@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
}
