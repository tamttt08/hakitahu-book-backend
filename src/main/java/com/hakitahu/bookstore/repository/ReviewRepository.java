package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ReviewRepository extends JpaRepository<Review, Integer> {
    boolean existsByOrderDetail_OrderDetailId(Integer orderDetailId);
    List<Review> findByOrderDetail_Book_BookIdAndStatusTrueOrderByCreatedAtDesc(Integer bookId);
    List<Review> findAllByOrderByCreatedAtDesc();
    List<Review> findByUser_UserId(Integer userId);

    @Query("SELECT r.orderDetail.book.bookId, AVG(CAST(r.rating AS double)), COUNT(r) FROM Review r WHERE r.status = true GROUP BY r.orderDetail.book.bookId")
    List<Object[]> findBookRatingSummaries();
}
