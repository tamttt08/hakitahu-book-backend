package com.hakitahu.bookstore.controller;

import com.hakitahu.bookstore.entity.Order;
import com.hakitahu.bookstore.entity.OrderDetail;
import com.hakitahu.bookstore.entity.Review;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.OrderDetailRepository;
import com.hakitahu.bookstore.repository.ReviewRepository;
import com.hakitahu.bookstore.repository.UserRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reviews")
@CrossOrigin(origins = "http://localhost:5173")
public class ReviewController {

    private final ReviewRepository reviewRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;

    public ReviewController(ReviewRepository reviewRepository,
            OrderDetailRepository orderDetailRepository,
            UserRepository userRepository,
            JdbcTemplate jdbcTemplate) {
        this.reviewRepository = reviewRepository;
        this.orderDetailRepository = orderDetailRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    public void ensureReviewStatusColumn() {
        try {
            jdbcTemplate.execute(
                    "IF COL_LENGTH('Reviews', 'Status') IS NULL ALTER TABLE Reviews ADD Status BIT NOT NULL DEFAULT 1");
        } catch (Exception ignored) {
        }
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

    // 1. Lấy danh sách đánh giá theo sách (Public - chỉ lấy đánh giá đang hiển thị)
    @GetMapping("/book/{bookId}")
    public ResponseEntity<List<Map<String, Object>>> getReviewsByBook(@PathVariable Integer bookId) {
        List<Review> reviews = reviewRepository.findByOrderDetail_Book_BookIdAndStatusTrueOrderByCreatedAtDesc(bookId);
        List<Map<String, Object>> result = reviews.stream().map(r -> {
            Map<String, Object> m = new HashMap<>();
            m.put("reviewId", r.getReviewId());
            m.put("orderDetailId", r.getOrderDetail() != null ? r.getOrderDetail().getOrderDetailId() : null);
            m.put("userId", r.getUser() != null ? r.getUser().getUserId() : null);
            m.put("username", r.getUser() != null ? r.getUser().getUsername() : "Khách hàng");
            m.put("fullName", r.getUser() != null && r.getUser().getFullName() != null
                    ? r.getUser().getFullName()
                    : (r.getUser() != null ? r.getUser().getUsername() : "Khách hàng"));
            m.put("rating", r.getRating());
            m.put("comment", r.getComment());
            m.put("createdAt", r.getCreatedAt());
            return m;
        }).toList();
        return ResponseEntity.ok(result);
    }

    // 2. Lấy danh sách OrderDetailID mà người dùng hiện tại đã đánh giá
    @GetMapping("/my-reviewed-detail-ids")
    public ResponseEntity<?> getMyReviewedDetailIds(Authentication authentication) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        List<Integer> ids = reviewRepository.findByUser_UserId(user.getUserId()).stream()
                .map(r -> r.getOrderDetail().getOrderDetailId())
                .toList();
        return ResponseEntity.ok(ids);
    }

    // 2b. Lấy chi tiết các đánh giá của người dùng hiện tại (để hiển thị & sửa đánh
    // giá)
    @GetMapping("/my-reviews")
    public ResponseEntity<?> getMyReviews(Authentication authentication) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        List<Map<String, Object>> result = reviewRepository.findByUser_UserId(user.getUserId()).stream()
                .map(r -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("reviewId", r.getReviewId());
                    m.put("orderDetailId", r.getOrderDetail().getOrderDetailId());
                    m.put("rating", r.getRating());
                    m.put("comment", r.getComment() != null ? r.getComment() : "");
                    m.put("createdAt", r.getCreatedAt());
                    return m;
                })
                .toList();
        return ResponseEntity.ok(result);
    }

    // 4. Khách hàng sửa lại đánh giá của mình theo orderDetailId
    @PutMapping("/by-detail/{orderDetailId}")
    public ResponseEntity<?> updateReview(Authentication authentication,
            @PathVariable Integer orderDetailId,
            @RequestBody Map<String, Object> body) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        Integer rating = body.get("rating") != null ? Integer.valueOf(body.get("rating").toString()) : null;
        String comment = body.get("comment") != null ? body.get("comment").toString().trim() : "";
        if (rating == null || rating < 1 || rating > 5) {
            return ResponseEntity.badRequest().body(Map.of("message", "Số sao đánh giá phải từ 1 đến 5!"));
        }

        Review existing = reviewRepository.findByUser_UserId(user.getUserId()).stream()
                .filter(r -> r.getOrderDetail() != null && orderDetailId.equals(r.getOrderDetail().getOrderDetailId()))
                .findFirst()
                .orElse(null);
        if (existing == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Không tìm thấy đánh giá để cập nhật!"));
        }

        existing.setRating(rating);
        existing.setComment(comment);
        Review saved = reviewRepository.save(existing);

        return ResponseEntity.ok(Map.of(
                "reviewId", saved.getReviewId(),
                "orderDetailId", orderDetailId,
                "rating", saved.getRating(),
                "comment", saved.getComment() != null ? saved.getComment() : "",
                "createdAt", saved.getCreatedAt()));
    }

    // 3. Khách hàng gửi đánh giá sản phẩm (chỉ khi đơn hàng đã COMPLETED)
    @PostMapping
    public ResponseEntity<?> createReview(Authentication authentication, @RequestBody Map<String, Object> body) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập để đánh giá!"));
        }

        Integer orderDetailId = body.get("orderDetailId") != null
                ? Integer.valueOf(body.get("orderDetailId").toString())
                : null;
        Integer rating = body.get("rating") != null ? Integer.valueOf(body.get("rating").toString()) : null;
        String comment = body.get("comment") != null ? body.get("comment").toString().trim() : "";

        if (orderDetailId == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Thiếu thông tin sản phẩm cần đánh giá!"));
        }
        if (rating == null || rating < 1 || rating > 5) {
            return ResponseEntity.badRequest().body(Map.of("message", "Số sao đánh giá phải từ 1 đến 5!"));
        }

        OrderDetail detail = orderDetailRepository.findById(orderDetailId).orElse(null);
        if (detail == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Không tìm thấy chi tiết đơn hàng!"));
        }

        Order order = detail.getOrder();
        if (order == null || order.getUser() == null || !order.getUser().getUserId().equals(user.getUserId())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Bạn không có quyền đánh giá sản phẩm này!"));
        }

        if (!"COMPLETED".equalsIgnoreCase(order.getStatus())) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Chỉ có thể đánh giá sau khi bạn đã bấm 'Đã nhận được hàng'!"));
        }

        if (reviewRepository.existsByOrderDetail_OrderDetailId(orderDetailId)) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Bạn đã đánh giá sản phẩm này trong đơn hàng rồi!"));
        }

        Review review = new Review();
        review.setUser(user);
        review.setOrderDetail(detail);
        review.setRating(rating);
        review.setComment(comment);
        review.setStatus(true);
        review.setCreatedAt(LocalDateTime.now());
        Review saved = reviewRepository.save(review);

        return ResponseEntity.ok(Map.of(
                "reviewId", saved.getReviewId(),
                "orderDetailId", orderDetailId,
                "rating", saved.getRating(),
                "comment", saved.getComment() != null ? saved.getComment() : "",
                "createdAt", saved.getCreatedAt()));
    }

    // === DÀNH CHO ADMIN QUẢN LÝ ĐÁNH GIÁ ===

    // 5. Lấy toàn bộ đánh giá kèm thông tin sách và người đánh giá
    @GetMapping("/admin/all")
    public ResponseEntity<List<Map<String, Object>>> getAllReviewsForAdmin() {
        List<Review> reviews = reviewRepository.findAllByOrderByCreatedAtDesc();
        List<Map<String, Object>> result = reviews.stream().map(r -> {
            Map<String, Object> m = new HashMap<>();
            OrderDetail od = r.getOrderDetail();
            m.put("reviewId", r.getReviewId());
            m.put("orderDetailId", od != null ? od.getOrderDetailId() : null);
            m.put("orderId", od != null && od.getOrder() != null ? od.getOrder().getOrderId() : null);
            m.put("bookId", od != null && od.getBook() != null ? od.getBook().getBookId() : null);
            m.put("bookTitle", od != null && od.getBook() != null ? od.getBook().getTitle() : "Sách");
            m.put("bookImage", od != null && od.getBook() != null ? od.getBook().getImage() : null);
            m.put("userId", r.getUser() != null ? r.getUser().getUserId() : null);
            m.put("username", r.getUser() != null ? r.getUser().getUsername() : "Khách");
            m.put("fullName", r.getUser() != null && r.getUser().getFullName() != null
                    ? r.getUser().getFullName()
                    : (r.getUser() != null ? r.getUser().getUsername() : "Khách"));
            m.put("rating", r.getRating());
            m.put("comment", r.getComment() != null ? r.getComment() : "");
            m.put("status", r.getStatus() == null || r.getStatus());
            m.put("createdAt", r.getCreatedAt());
            return m;
        }).toList();
        return ResponseEntity.ok(result);
    }

    // 6. Ẩn / Hiện đánh giá
    @PutMapping("/admin/{reviewId}/toggle-visibility")
    public ResponseEntity<?> toggleReviewVisibility(@PathVariable Integer reviewId) {
        Review review = reviewRepository.findById(reviewId).orElse(null);
        if (review == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Không tìm thấy đánh giá #" + reviewId));
        }
        boolean nextStatus = !Boolean.TRUE.equals(review.getStatus());
        review.setStatus(nextStatus);
        reviewRepository.save(review);
        return ResponseEntity.ok(Map.of(
                "reviewId", reviewId,
                "status", nextStatus));

    }

    // 7. Xóa vĩnh viễn đánh giá
    @DeleteMapping("/admin/{reviewId}")
    public ResponseEntity<?> deleteReviewByAdmin(@PathVariable Integer reviewId) {
        if (!reviewRepository.existsById(reviewId)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Không tìm thấy đánh giá #" + reviewId));
        }
        reviewRepository.deleteById(reviewId);
        return ResponseEntity.ok(Map.of("message", "Đã xóa đánh giá #" + reviewId));
    }
}
