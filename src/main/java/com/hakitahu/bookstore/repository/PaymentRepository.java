package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.Order;
import com.hakitahu.bookstore.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PaymentRepository extends JpaRepository<Payment, Integer> {
    Optional<Payment> findByOrder(Order order);
    Optional<Payment> findByOrder_OrderId(Integer orderId);
    Optional<Payment> findByTransactionCode(String transactionCode);
}
