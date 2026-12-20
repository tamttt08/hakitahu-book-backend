package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.entity.UserVoucher;
import com.hakitahu.bookstore.entity.Voucher;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserVoucherRepository extends JpaRepository<UserVoucher, Integer> {
    boolean existsByUserAndVoucher(User user, Voucher voucher);
    Optional<UserVoucher> findByUserAndVoucher(User user, Voucher voucher);

    @Query("SELECT uv.voucher.voucherId FROM UserVoucher uv WHERE uv.user.userId = :userId")
    List<Integer> findUsedVoucherIdsByUserId(@Param("userId") Integer userId);
}
