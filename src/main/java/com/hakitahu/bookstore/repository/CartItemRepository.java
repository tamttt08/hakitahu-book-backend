package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.entity.Cart;
import com.hakitahu.bookstore.entity.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Integer> {
    Optional<CartItem> findByCartAndBook(Cart cart, Book book);
    List<CartItem> findByCart(Cart cart);
    void deleteByCart(Cart cart);
}
