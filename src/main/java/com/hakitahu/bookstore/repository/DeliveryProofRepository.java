package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.DeliveryProof;
import com.hakitahu.bookstore.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DeliveryProofRepository extends JpaRepository<DeliveryProof, Integer> {
    List<DeliveryProof> findByOrderOrderByCreatedAtDesc(Order order);
}
