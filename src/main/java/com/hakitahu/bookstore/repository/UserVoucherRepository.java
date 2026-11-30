package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.entity.UserVoucher;
import com.hakitahu.bookstore.entity.Voucher;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserVoucherRepository extends JpaRepository<UserVoucher, Integer> {
    boolean existsByUserAndVoucher(User user, Voucher voucher);
    Optional<UserVoucher> findByUserAndVoucher(User user, Voucher voucher);
}
