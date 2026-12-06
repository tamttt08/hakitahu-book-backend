package com.hakitahu.bookstore.controller;

import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.UserRepository;
import com.hakitahu.bookstore.service.StockReceiptService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stock-receipts")
@CrossOrigin(origins = "http://localhost:5173")
public class StockReceiptController {

    private final StockReceiptService stockReceiptService;
    private final UserRepository userRepository;

    public StockReceiptController(StockReceiptService stockReceiptService, UserRepository userRepository) {
        this.stockReceiptService = stockReceiptService;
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

    // 1. Lấy lịch sử tất cả phiếu nhập kho (Admin)
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> getAllReceipts() {
        return ResponseEntity.ok(stockReceiptService.getAllReceipts());
    }

    // 2. Tạo phiếu nhập kho mới và tự động cộng tồn kho cho sách (Admin)
    @SuppressWarnings("unchecked")
    @PostMapping
    public ResponseEntity<?> createReceipt(Authentication authentication, @RequestBody Map<String, Object> body) {
        User admin = getCurrentUser(authentication);
        if (admin == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            String note = body.get("note") != null ? body.get("note").toString() : null;
            List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
            return ResponseEntity.ok(stockReceiptService.createReceipt(admin, note, items));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
