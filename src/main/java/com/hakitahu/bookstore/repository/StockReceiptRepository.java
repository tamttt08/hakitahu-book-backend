package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.StockReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StockReceiptRepository extends JpaRepository<StockReceipt, Integer> {
    List<StockReceipt> findAllByOrderByReceiptDateDesc();
}
