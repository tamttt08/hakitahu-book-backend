package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.DeliveryHistory;
import com.hakitahu.bookstore.entity.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface DeliveryHistoryRepository extends JpaRepository<DeliveryHistory, Integer> {
    List<DeliveryHistory> findByOrderOrderByUpdatedAtDesc(Order order);
}
