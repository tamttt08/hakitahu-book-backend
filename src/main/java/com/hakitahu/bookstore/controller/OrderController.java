package com.hakitahu.bookstore.controller;

import com.hakitahu.bookstore.dto.order.*;
import com.hakitahu.bookstore.dto.response.UserDTO;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.UserRepository;
import com.hakitahu.bookstore.service.OrderService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
@CrossOrigin(origins = "http://localhost:5173")
public class OrderController {

    private final OrderService orderService;
    private final UserRepository userRepository;

    public OrderController(OrderService orderService, UserRepository userRepository) {
        this.orderService = orderService;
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

    // 1. Kiểm tra mã giảm giá (Voucher) trước khi đặt hàng (hỗ trợ cả GET toàn giỏ và POST theo danh sách món đang chọn)
    @GetMapping("/voucher/validate")
    public ResponseEntity<?> validateVoucherGet(Authentication authentication, @RequestParam String code) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            VoucherCheckResponse result = orderService.validateVoucherForCart(user, code);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    @PostMapping("/voucher/validate")
    public ResponseEntity<?> validateVoucherPost(Authentication authentication, @RequestBody VoucherValidateRequest request) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            VoucherCheckResponse result = orderService.validateVoucher(user, request);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 2. Đặt hàng & Thanh toán (Kiểm tra kho, khóa dữ liệu, tạo đơn + giao dịch)
    @PostMapping("/checkout")
    public ResponseEntity<?> checkout(Authentication authentication, @RequestBody CheckoutRequest request) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập để đặt hàng!"));
        }
        try {
            CheckoutResponse response = orderService.placeOrder(user, request);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 3. Nhận kết quả từ cổng thanh toán mô phỏng (VNPay / MoMo / Banking)
    @PostMapping("/payment-callback")
    public ResponseEntity<?> paymentCallback(Authentication authentication, @RequestBody PaymentCallbackRequest request) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            CheckoutResponse response = orderService.processPaymentCallback(user, request);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 3b. Xử lý kết quả trả về từ VNPay Sandbox (kiểm tra chữ ký HMAC-SHA512)
    @PostMapping("/vnpay-return")
    public ResponseEntity<?> vnPayReturn(@RequestBody Map<String, String> params) {
        try {
            return ResponseEntity.ok(orderService.processVnPayReturn(params));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // 3c. Xử lý kết quả trả về từ PayOS VietQR (kiểm tra trạng thái trực tiếp qua API PayOS)
    @PostMapping("/payos-return")
    public ResponseEntity<?> payOsReturn(@RequestBody Map<String, String> params) {
        try {
            return ResponseEntity.ok(orderService.processPayOsReturn(params));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
    @GetMapping("/{orderId}")
    public ResponseEntity<?> getOrderDetail(Authentication authentication, @PathVariable Integer orderId) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            OrderDto order = orderService.getOrderById(user, orderId);
            return ResponseEntity.ok(order);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 5. Lấy lịch sử đơn hàng của người dùng
    @GetMapping("/my-orders")
    public ResponseEntity<?> getMyOrders(Authentication authentication) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        List<OrderDto> orders = orderService.getMyOrders(user);
        return ResponseEntity.ok(orders);
    }

    // 5b. Người dùng tự hủy đơn hàng (khi đang Chờ xác nhận)
    @PutMapping("/{orderId}/cancel")
    public ResponseEntity<?> cancelMyOrder(Authentication authentication, @PathVariable Integer orderId) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            OrderDto updated = orderService.cancelOrderByUser(user, orderId);
            return ResponseEntity.ok(updated);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 5c. Người dùng xác nhận đã nhận được hàng (DELIVERED -> COMPLETED)
    @PutMapping("/{orderId}/confirm-received")
    public ResponseEntity<?> confirmReceived(Authentication authentication, @PathVariable Integer orderId) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            return ResponseEntity.ok(orderService.confirmReceivedByUser(user, orderId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 5d. Người dùng yêu cầu Trả hàng / Hoàn tiền (DELIVERED -> RETURN_REQUESTED)
    @PutMapping("/{orderId}/return-request")
    public ResponseEntity<?> requestReturn(Authentication authentication,
                                           @PathVariable Integer orderId,
                                           @RequestBody(required = false) Map<String, String> body) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            String reason = body != null ? body.get("reason") : null;
            return ResponseEntity.ok(orderService.requestReturnByUser(user, orderId, reason));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // === DÀNH CHO ADMIN QUẢN LÝ ĐƠN HÀNG ===

    // 6. Lấy toàn bộ đơn hàng trong hệ thống (Admin)
    @GetMapping("/admin/all")
    public ResponseEntity<?> getAllOrdersForAdmin() {
        return ResponseEntity.ok(orderService.getAllOrdersForAdmin());
    }

    // 7. Lấy danh sách Shipper đang hoạt động để phân công giao hàng (Admin)
    @GetMapping("/admin/shippers")
    public ResponseEntity<?> getActiveShippers() {
        List<UserDTO> shippers = orderService.getActiveShippers();
        return ResponseEntity.ok(shippers);
    }

    // 8. Admin cập nhật trạng thái đơn hàng & gán Shipper
    @PutMapping("/admin/{orderId}")
    public ResponseEntity<?> updateOrderByAdmin(Authentication authentication,
                                                @PathVariable Integer orderId,
                                                @RequestBody UpdateOrderStatusRequest request) {
        User admin = getCurrentUser(authentication);
        if (admin == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            OrderDto updated = orderService.updateOrderByAdmin(admin, orderId, request);
            return ResponseEntity.ok(updated);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // === DÀNH CHO SHIPPER GIAO HÀNG ===

    // 9. Lấy danh sách đơn hàng được phân công cho Shipper đang đăng nhập
    @GetMapping("/shipper/my-deliveries")
    public ResponseEntity<?> getMyDeliveries(Authentication authentication) {
        User shipper = getCurrentUser(authentication);
        if (shipper == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            return ResponseEntity.ok(orderService.getOrdersForShipper(shipper));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // 10. Shipper cập nhật kết quả giao hàng (COMPLETED / CANCELED + ảnh bằng chứng + ghi chú)
    @PutMapping("/shipper/{orderId}")
    public ResponseEntity<?> updateOrderByShipper(Authentication authentication,
                                                  @PathVariable Integer orderId,
                                                  @RequestBody ShipperUpdateOrderRequest request) {
        User shipper = getCurrentUser(authentication);
        if (shipper == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        try {
            OrderDto updated = orderService.updateOrderByShipper(shipper, orderId, request);
            return ResponseEntity.ok(updated);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }
}
