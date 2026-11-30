package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.dto.cart.AddToCartRequest;
import com.hakitahu.bookstore.dto.cart.CartDTO;
import com.hakitahu.bookstore.dto.cart.SyncCartRequest;
import com.hakitahu.bookstore.entity.User;

public interface CartService {
    CartDTO getCartForUser(User user);
    CartDTO addToCart(User user, AddToCartRequest request);
    CartDTO updateQuantity(User user, Integer cartItemId, Integer quantity);
    CartDTO removeItem(User user, Integer cartItemId);
    void clearCart(User user);
    CartDTO syncCart(User user, SyncCartRequest request);
}
