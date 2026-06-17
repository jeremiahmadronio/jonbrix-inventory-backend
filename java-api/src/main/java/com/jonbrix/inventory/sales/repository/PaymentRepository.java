package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Long> {
}
