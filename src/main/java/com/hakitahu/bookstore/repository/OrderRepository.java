package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.Order;
import com.hakitahu.bookstore.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderRepository extends JpaRepository<Order, Integer> {
    List<Order> findByUserOrderByOrderDateDesc(User user);
    List<Order> findAllByOrderByOrderDateDesc();
    List<Order> findByShipper_UserIdOrderByOrderDateDesc(Integer shipperId);
}
