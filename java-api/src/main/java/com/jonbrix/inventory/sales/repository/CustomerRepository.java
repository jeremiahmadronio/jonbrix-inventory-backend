package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Spring Data repository for {@link Customer}. */
@Repository
public interface CustomerRepository extends JpaRepository<Customer, Long> {
}
