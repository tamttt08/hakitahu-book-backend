package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.Order;
import com.hakitahu.bookstore.entity.OrderStatusHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderStatusHistoryRepository extends JpaRepository<OrderStatusHistory, Integer> {
    List<OrderStatusHistory> findByOrderOrderByChangedAtDesc(Order order);
}
