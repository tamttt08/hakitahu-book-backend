package com.hakitahu.bookstore.controller;

import com.hakitahu.bookstore.dto.cart.AddToCartRequest;
import com.hakitahu.bookstore.dto.cart.CartDTO;
import com.hakitahu.bookstore.dto.cart.SyncCartRequest;
import com.hakitahu.bookstore.dto.cart.UpdateCartItemRequest;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.UserRepository;
import com.hakitahu.bookstore.service.CartService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/cart")
@CrossOrigin(origins = "http://localhost:5173")
public class CartController {

    private final CartService cartService;
    private final UserRepository userRepository;

    public CartController(CartService cartService, UserRepository userRepository) {
        this.cartService = cartService;
        this.userRepository = userRepository;
    }

    private User getCurrentUser(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return null;
        }
        String principal = authentication.getName();
        return userRepository.findByUsername(principal)
                .or(() -> userRepository.findByEmail(principal))
                .orElse(null);
    }

    // 1. Lấy thông tin giỏ hàng của người dùng hiện tại
    @GetMapping
    public ResponseEntity<?> getMyCart(Authentication authentication) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập để xem giỏ hàng!"));
        }
        CartDTO cart = cartService.getCartForUser(user);
        return ResponseEntity.ok(cart);
    }

    // 2. Thêm sách vào giỏ hàng
    @PostMapping("/add")
    public ResponseEntity<?> addToCart(Authentication authentication, @RequestBody AddToCartRequest request) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập để thêm vào giỏ hàng!"));
        }
        try {
            CartDTO cart = cartService.addToCart(user, request);
            return ResponseEntity.ok(cart);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 3. Cập nhật số lượng sản phẩm trong giỏ hàng
    @PutMapping("/update/{cartItemId}")
    public ResponseEntity<?> updateQuantity(Authentication authentication,
                                            @PathVariable Integer cartItemId,
                                            @RequestBody UpdateCartItemRequest request) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            CartDTO cart = cartService.updateQuantity(user, cartItemId, request.getQuantity());
            return ResponseEntity.ok(cart);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 4. Xóa một sản phẩm khỏi giỏ hàng
    @DeleteMapping("/item/{cartItemId}")
    public ResponseEntity<?> removeItem(Authentication authentication, @PathVariable Integer cartItemId) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            CartDTO cart = cartService.removeItem(user, cartItemId);
            return ResponseEntity.ok(cart);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 5. Xóa toàn bộ giỏ hàng
    @DeleteMapping("/clear")
    public ResponseEntity<?> clearCart(Authentication authentication) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        cartService.clearCart(user);
        return ResponseEntity.ok(Map.of("message", "Đã xóa toàn bộ sản phẩm trong giỏ hàng!"));
    }

    // 6. Đồng bộ giỏ hàng từ khách (localStorage) vào database khi đăng nhập
    @PostMapping("/sync")
    public ResponseEntity<?> syncCart(Authentication authentication, @RequestBody SyncCartRequest request) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            CartDTO cart = cartService.syncCart(user, request);
            return ResponseEntity.ok(cart);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
