package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.entity.Order;
import com.hakitahu.bookstore.entity.OrderDetail;
import com.hakitahu.bookstore.entity.Payment;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.OrderDetailRepository;
import com.hakitahu.bookstore.repository.OrderRepository;
import com.hakitahu.bookstore.repository.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class StatisticsService {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");

    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final PaymentRepository paymentRepository;

    public StatisticsService(OrderRepository orderRepository,
                             OrderDetailRepository orderDetailRepository,
                             PaymentRepository paymentRepository) {
        this.orderRepository = orderRepository;
        this.orderDetailRepository = orderDetailRepository;
        this.paymentRepository = paymentRepository;
    }

    public Map<String, Object> getOverview(LocalDate fromDate, LocalDate toDate) {
        LocalDateTime fromDt = fromDate != null ? fromDate.atStartOfDay() : null;
        LocalDateTime toDt = toDate != null ? toDate.atTime(23, 59, 59) : null;

        List<Order> allOrders = orderRepository.findAllByOrderByOrderDateDesc().stream()
                .filter(o -> {
                    LocalDateTime od = o.getOrderDate();
                    if (od == null) return fromDt == null && toDt == null;
                    if (fromDt != null && od.isBefore(fromDt)) return false;
                    if (toDt != null && od.isAfter(toDt)) return false;
                    return true;
                })
                .toList();

        BigDecimal totalRevenue = BigDecimal.ZERO;
        int completedOrdersCount = 0;
        int totalBooksSold = 0;

        Map<String, Integer> statusCounts = new LinkedHashMap<>();
        Map<String, MonthlyAgg> monthlyMap = new TreeMap<>();
        Map<Integer, BookAgg> bookMap = new HashMap<>();
        Map<Integer, UserAgg> userMap = new HashMap<>();
        List<Map<String, Object>> revenueOrders = new ArrayList<>();

        for (Order order : allOrders) {
            String status = order.getStatus() != null ? order.getStatus().toUpperCase() : "PENDING";
            statusCounts.put(status, statusCounts.getOrDefault(status, 0) + 1);

            if (!"COMPLETED".equals(status)) {
                continue;
            }

            completedOrdersCount++;
            BigDecimal orderTotal = order.getTotalPrice() != null ? order.getTotalPrice() : BigDecimal.ZERO;
            BigDecimal shippingFee = order.getShippingFee() != null ? order.getShippingFee() : BigDecimal.ZERO;
            BigDecimal discount = order.getDiscountAmount() != null ? order.getDiscountAmount() : BigDecimal.ZERO;
            totalRevenue = totalRevenue.add(orderTotal);

            String monthKey = order.getOrderDate() != null ? order.getOrderDate().format(MONTH_FMT) : "Khác";
            MonthlyAgg mAgg = monthlyMap.computeIfAbsent(monthKey, MonthlyAgg::new);
            mAgg.orderCount++;
            mAgg.revenue = mAgg.revenue.add(orderTotal);
            mAgg.shippingFee = mAgg.shippingFee.add(shippingFee);
            mAgg.discountAmount = mAgg.discountAmount.add(discount);

            User customer = order.getUser();
            if (customer != null && customer.getUserId() != null) {
                UserAgg uAgg = userMap.computeIfAbsent(customer.getUserId(), id -> new UserAgg(customer));
                uAgg.completedOrderCount++;
                uAgg.totalSpent = uAgg.totalSpent.add(orderTotal);
            }

            List<OrderDetail> details = orderDetailRepository.findByOrder(order);
            for (OrderDetail d : details) {
                int qty = d.getQuantity() != null ? d.getQuantity() : 0;
                BigDecimal unitPrice = d.getPrice() != null ? d.getPrice() : BigDecimal.ZERO;
                BigDecimal lineRevenue = unitPrice.multiply(BigDecimal.valueOf(qty));
                totalBooksSold += qty;

                Book book = d.getBook();
                if (book != null && book.getBookId() != null) {
                    BookAgg bAgg = bookMap.computeIfAbsent(book.getBookId(), id -> new BookAgg(book));
                    bAgg.soldQuantity += qty;
                    bAgg.revenue = bAgg.revenue.add(lineRevenue);
                }
            }

            Payment payment = paymentRepository.findByOrder(order).orElse(null);
            Map<String, Object> ro = new HashMap<>();
            ro.put("orderId", order.getOrderId());
            ro.put("orderDate", order.getOrderDate());
            ro.put("customerName", customer != null && customer.getFullName() != null
                    ? customer.getFullName()
                    : (customer != null ? customer.getUsername() : order.getReceiverName()));
            ro.put("receiverName", order.getReceiverName());
            ro.put("paymentMethod", payment != null ? payment.getPaymentMethod() : "COD");
            ro.put("shippingFee", shippingFee);
            ro.put("discountAmount", discount);
            ro.put("totalPrice", orderTotal);
            revenueOrders.add(ro);
        }

        List<Map<String, Object>> monthlyRevenue = monthlyMap.values().stream()
                .map(MonthlyAgg::toMap)
                .toList();

        List<Map<String, Object>> topBooks = bookMap.values().stream()
                .sorted(Comparator.comparingInt((BookAgg b) -> b.soldQuantity).reversed()
                        .thenComparing((BookAgg b) -> b.revenue, Comparator.reverseOrder()))
                .limit(20)
                .map(BookAgg::toMap)
                .toList();

        List<Map<String, Object>> topUsers = userMap.values().stream()
                .sorted(Comparator.comparing((UserAgg u) -> u.totalSpent, Comparator.reverseOrder())
                        .thenComparing(Comparator.comparingInt((UserAgg u) -> u.completedOrderCount).reversed()))
                .limit(20)
                .map(UserAgg::toMap)
                .toList();

        Map<String, Object> result = new HashMap<>();
        result.put("totalRevenue", totalRevenue);
        result.put("totalOrders", allOrders.size());
        result.put("completedOrders", completedOrdersCount);
        result.put("totalBooksSold", totalBooksSold);
        result.put("activeBuyersCount", userMap.size());
        result.put("statusCounts", statusCounts);
        result.put("monthlyRevenue", monthlyRevenue);
        result.put("topBooks", topBooks);
        result.put("topUsers", topUsers);
        result.put("revenueOrders", revenueOrders);
        return result;
    }

    private static class MonthlyAgg {
        final String month;
        int orderCount = 0;
        BigDecimal revenue = BigDecimal.ZERO;
        BigDecimal shippingFee = BigDecimal.ZERO;
        BigDecimal discountAmount = BigDecimal.ZERO;

        MonthlyAgg(String month) {
            this.month = month;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new HashMap<>();
            m.put("month", month);
            m.put("orderCount", orderCount);
            m.put("revenue", revenue);
            m.put("shippingFee", shippingFee);
            m.put("discountAmount", discountAmount);
            return m;
        }
    }

    private static class BookAgg {
        final Book book;
        int soldQuantity = 0;
        BigDecimal revenue = BigDecimal.ZERO;

        BookAgg(Book book) {
            this.book = book;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new HashMap<>();
            m.put("bookId", book.getBookId());
            m.put("title", book.getTitle());
            m.put("author", book.getAuthor());
            m.put("image", book.getImage());
            m.put("price", book.getPrice());
            m.put("currentStock", book.getQuantity() != null ? book.getQuantity() : 0);
            m.put("soldQuantity", soldQuantity);
            m.put("revenue", revenue);
            return m;
        }
    }

    private static class UserAgg {
        final User user;
        int completedOrderCount = 0;
        BigDecimal totalSpent = BigDecimal.ZERO;

        UserAgg(User user) {
            this.user = user;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new HashMap<>();
            m.put("userId", user.getUserId());
            m.put("username", user.getUsername());
            m.put("fullName", user.getFullName() != null ? user.getFullName() : user.getUsername());
            m.put("email", user.getEmail());
            m.put("phone", user.getPhone());
            m.put("completedOrderCount", completedOrderCount);
            m.put("totalSpent", totalSpent);
            return m;
        }
    }
}
