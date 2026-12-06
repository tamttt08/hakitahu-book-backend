package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.StockReceiptDetail;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StockReceiptDetailRepository extends JpaRepository<StockReceiptDetail, Integer> {
    List<StockReceiptDetail> findByReceipt_ReceiptId(Integer receiptId);
}
