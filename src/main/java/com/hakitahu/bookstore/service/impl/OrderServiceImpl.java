package com.hakitahu.bookstore.service.impl;

import com.hakitahu.bookstore.dto.order.*;
import com.hakitahu.bookstore.dto.response.UserDTO;
import com.hakitahu.bookstore.entity.*;
import com.hakitahu.bookstore.repository.*;
import com.hakitahu.bookstore.service.OrderService;
import com.hakitahu.bookstore.service.PayOsService;
import com.hakitahu.bookstore.service.VnPayService;
import com.hakitahu.bookstore.util.PromotionPriceUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@Service
@Transactional
public class OrderServiceImpl implements OrderService {

    private static final BigDecimal FREE_SHIPPING_THRESHOLD = new BigDecimal("250000");
    private static final BigDecimal STANDARD_SHIPPING_FEE = new BigDecimal("30000");
    private static final Set<String> ALLOWED_PAYMENT_METHODS = Set.of("COD", "VNPAY", "MOMO", "BANK_TRANSFER");
    private static final Set<String> ALLOWED_ORDER_STATUSES = Set.of(
            "PENDING", "CONFIRMED", "SHIPPING", "DELIVERED", "COMPLETED", "CANCELED", "RETURN_REQUESTED", "RETURNED"
    );

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final BookRepository bookRepository;
    private final PromotionRepository promotionRepository;
    private final VoucherRepository voucherRepository;
    private final UserVoucherRepository userVoucherRepository;
    private final OrderRepository orderRepository;
    private final OrderDetailRepository orderDetailRepository;
    private final PaymentRepository paymentRepository;
    private final OrderStatusHistoryRepository orderStatusHistoryRepository;
    private final UserRepository userRepository;
    private final DeliveryHistoryRepository deliveryHistoryRepository;
    private final DeliveryProofRepository deliveryProofRepository;
    private final VnPayService vnPayService;
    private final PayOsService payOsService;

    public OrderServiceImpl(CartRepository cartRepository,
                            CartItemRepository cartItemRepository,
                            BookRepository bookRepository,
                            PromotionRepository promotionRepository,
                            VoucherRepository voucherRepository,
                            UserVoucherRepository userVoucherRepository,
                            OrderRepository orderRepository,
                            OrderDetailRepository orderDetailRepository,
                            PaymentRepository paymentRepository,
                            OrderStatusHistoryRepository orderStatusHistoryRepository,
                            UserRepository userRepository,
                            DeliveryHistoryRepository deliveryHistoryRepository,
                            DeliveryProofRepository deliveryProofRepository,
                            VnPayService vnPayService,
                            PayOsService payOsService) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.bookRepository = bookRepository;
        this.promotionRepository = promotionRepository;
        this.voucherRepository = voucherRepository;
        this.userVoucherRepository = userVoucherRepository;
        this.orderRepository = orderRepository;
        this.orderDetailRepository = orderDetailRepository;
        this.paymentRepository = paymentRepository;
        this.orderStatusHistoryRepository = orderStatusHistoryRepository;
        this.userRepository = userRepository;
        this.deliveryHistoryRepository = deliveryHistoryRepository;
        this.deliveryProofRepository = deliveryProofRepository;
        this.vnPayService = vnPayService;
        this.payOsService = payOsService;
    }

    private BigDecimal resolveEffectiveBookPrice(Book book, List<Promotion> activePromotions) {
        return PromotionPriceUtil.resolveEffectivePrice(book, activePromotions);
    }

    /**
     * Gom danh sách sản phẩm cần thanh toán theo BookID tăng dần (tránh deadlock khi khóa dòng dữ liệu).
     * Nếu client gửi danh sách items cụ thể (Mua ngay hoặc các món được tick trong giỏ), dùng đúng danh sách đó;
     * ngược lại lấy toàn bộ giỏ hàng của người dùng.
     */
    private Map<Integer, Integer> resolveCheckoutQuantityMap(User user, List<CheckoutItemRequest> requestedItems) {
        Map<Integer, Integer> qtyByBookId = new TreeMap<>();

        if (requestedItems != null && !requestedItems.isEmpty()) {
            for (CheckoutItemRequest item : requestedItems) {
                if (item.getBookId() == null) continue;
                int qty = (item.getQuantity() == null || item.getQuantity() <= 0) ? 1 : item.getQuantity();
                qtyByBookId.merge(item.getBookId(), qty, Integer::sum);
            }
            return qtyByBookId;
        }

        Cart cart = cartRepository.findByUser(user).orElse(null);
        if (cart != null) {
            for (CartItem ci : cartItemRepository.findByCart(cart)) {
                if (ci.getBook() != null && ci.getQuantity() != null && ci.getQuantity() > 0) {
                    qtyByBookId.merge(ci.getBook().getBookId(), ci.getQuantity(), Integer::sum);
                }
            }
        }
        return qtyByBookId;
    }

    /**
     * Chỉ xóa khỏi giỏ hàng những sản phẩm vừa thanh toán (giữ lại các sản phẩm không được tick).
     */
    private void removePurchasedItemsFromCart(User user, Set<Integer> purchasedBookIds) {
        if (purchasedBookIds == null || purchasedBookIds.isEmpty()) return;
        cartRepository.findByUser(user).ifPresent(cart -> {
            List<CartItem> items = cartItemRepository.findByCart(cart);
            for (CartItem ci : items) {
                if (ci.getBook() != null && purchasedBookIds.contains(ci.getBook().getBookId())) {
                    cartItemRepository.delete(ci);
                }
            }
        });
    }

    private BigDecimal calculateSubtotalForItems(User user, List<CheckoutItemRequest> requestedItems) {
        Map<Integer, Integer> qtyByBookId = resolveCheckoutQuantityMap(user, requestedItems);
        if (qtyByBookId.isEmpty()) return BigDecimal.ZERO;

        List<Promotion> activePromos = promotionRepository.findActivePromotions(LocalDateTime.now());
        BigDecimal subtotal = BigDecimal.ZERO;
        for (Map.Entry<Integer, Integer> entry : qtyByBookId.entrySet()) {
            Book book = bookRepository.findById(entry.getKey()).orElse(null);
            if (book != null) {
                BigDecimal unitPrice = resolveEffectiveBookPrice(book, activePromos);
                subtotal = subtotal.add(unitPrice.multiply(BigDecimal.valueOf(entry.getValue())));
            }
        }
        return subtotal;
    }

    private BigDecimal computeVoucherDiscount(Voucher voucher, User user, BigDecimal subtotal) {
        LocalDateTime now = LocalDateTime.now();

        if (Boolean.FALSE.equals(voucher.getStatus())) {
            throw new IllegalArgumentException("Mã giảm giá \"" + voucher.getCode() + "\" hiện đang tạm ngưng!");
        }
        if (now.isBefore(voucher.getStartDate())) {
            throw new IllegalArgumentException("Mã giảm giá \"" + voucher.getCode() + "\" chưa đến thời gian áp dụng!");
        }
        if (now.isAfter(voucher.getEndDate())) {
            throw new IllegalArgumentException("Mã giảm giá \"" + voucher.getCode() + "\" đã hết hạn sử dụng!");
        }
        int used = voucher.getUsedCount() != null ? voucher.getUsedCount() : 0;
        int limit = voucher.getQuantity() != null ? voucher.getQuantity() : 0;
        if (used >= limit) {
            throw new IllegalArgumentException("Mã giảm giá \"" + voucher.getCode() + "\" đã hết lượt sử dụng!");
        }
        if (userVoucherRepository.existsByUserAndVoucher(user, voucher)) {
            throw new IllegalArgumentException("Bạn đã sử dụng mã giảm giá \"" + voucher.getCode() + "\" cho đơn hàng khác rồi!");
        }
        BigDecimal minOrder = voucher.getMinOrderValue() != null ? voucher.getMinOrderValue() : BigDecimal.ZERO;
        if (subtotal.compareTo(minOrder) < 0) {
            throw new IllegalArgumentException("Đơn hàng cần tối thiểu " + minOrder.longValue() + "₫ để áp dụng mã \"" + voucher.getCode() + "\"!");
        }

        BigDecimal discount;
        if ("PERCENT".equalsIgnoreCase(voucher.getDiscountType())) {
            discount = subtotal.multiply(voucher.getDiscountValue())
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            if (voucher.getMaxDiscount() != null && discount.compareTo(voucher.getMaxDiscount()) > 0) {
                discount = voucher.getMaxDiscount();
            }
        } else if ("FREESHIP".equalsIgnoreCase(voucher.getDiscountType())) {
            BigDecimal maxShip = voucher.getDiscountValue() != null && voucher.getDiscountValue().compareTo(BigDecimal.ZERO) > 0
                    ? voucher.getDiscountValue()
                    : STANDARD_SHIPPING_FEE;
            discount = STANDARD_SHIPPING_FEE.min(maxShip);
        } else {
            discount = voucher.getDiscountValue() != null ? voucher.getDiscountValue() : BigDecimal.ZERO;
        }

        if (!"FREESHIP".equalsIgnoreCase(voucher.getDiscountType()) && discount.compareTo(subtotal) > 0) {
            discount = subtotal;
        }
        return discount.max(BigDecimal.ZERO);
    }

    @Override
    @Transactional(readOnly = true)
    public VoucherCheckResponse validateVoucherForCart(User user, String code) {
        VoucherValidateRequest req = new VoucherValidateRequest();
        req.setCode(code);
        return validateVoucher(user, req);
    }

    @Override
    @Transactional(readOnly = true)
    public VoucherCheckResponse validateVoucher(User user, VoucherValidateRequest request) {
        String code = request != null ? request.getCode() : null;
        if (code == null || code.trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập mã giảm giá!");
        }

        BigDecimal subtotal = calculateSubtotalForItems(user, request.getItems());
        if (subtotal.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Không có sản phẩm nào để áp dụng mã giảm giá!");
        }

        Voucher voucher = voucherRepository.findByCodeIgnoreCase(code.trim())
                .orElseThrow(() -> new IllegalArgumentException("Mã giảm giá \"" + code.trim().toUpperCase() + "\" không tồn tại!"));

        BigDecimal discountAmount = computeVoucherDiscount(voucher, user, subtotal);

        return VoucherCheckResponse.builder()
                .valid(true)
                .code(voucher.getCode())
                .discountType(voucher.getDiscountType())
                .discountValue(voucher.getDiscountValue())
                .discountAmount(discountAmount)
                .message("Áp dụng mã \"" + voucher.getCode() + "\" thành công!")
                .build();
    }

    @Override
    public CheckoutResponse placeOrder(User user, CheckoutRequest request) {
        // 1. Kiểm tra thông tin giao hàng & phương thức thanh toán
        if (request == null) {
            throw new IllegalArgumentException("Dữ liệu đặt hàng không hợp lệ!");
        }
        String receiverName = request.getReceiverName() != null ? request.getReceiverName().trim() : "";
        String receiverPhone = request.getReceiverPhone() != null ? request.getReceiverPhone().trim() : "";
        String receiverEmail = request.getReceiverEmail() != null ? request.getReceiverEmail().trim() : "";
        String receiverAddress = request.getReceiverAddress() != null ? request.getReceiverAddress().trim() : "";
        String method = request.getPaymentMethod() != null ? request.getPaymentMethod().trim().toUpperCase() : "";

        if (receiverName.isEmpty() || receiverPhone.isEmpty() || receiverAddress.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng điền đầy đủ Họ tên, Số điện thoại và Địa chỉ nhận hàng!");
        }
        if (!receiverPhone.matches("^(0|\\+84)[0-9]{9,10}$")) {
            throw new IllegalArgumentException("Số điện thoại nhận hàng không đúng định dạng Việt Nam (10–11 chữ số)!");
        }
        if (!ALLOWED_PAYMENT_METHODS.contains(method)) {
            throw new IllegalArgumentException("Phương thức thanh toán không hợp lệ!");
        }

        // 2. Xác định danh sách sản phẩm cần thanh toán (Mua ngay hoặc các món được chọn từ Giỏ hàng)
        boolean isFromCart = !Boolean.FALSE.equals(request.getFromCart());
        Map<Integer, Integer> qtyByBookId = resolveCheckoutQuantityMap(user, request.getItems());

        if (qtyByBookId.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất một sản phẩm để đặt hàng!");
        }

        List<Promotion> activePromos = promotionRepository.findActivePromotions(LocalDateTime.now());
        List<OrderDetail> preparedDetails = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;

        // 3. Khóa dòng dữ liệu Sách theo thứ tự BookID (PESSIMISTIC_WRITE), kiểm tra tồn kho và trừ số lượng
        for (Map.Entry<Integer, Integer> entry : qtyByBookId.entrySet()) {
            Integer bookId = entry.getKey();
            int requestedQty = entry.getValue();

            Book lockedBook = bookRepository.findByIdWithLock(bookId)
                    .orElseThrow(() -> new IllegalArgumentException("Sách không tồn tại hoặc đã bị xóa!"));

            if (Boolean.FALSE.equals(lockedBook.getStatus())) {
                throw new IllegalArgumentException("Sách \"" + lockedBook.getTitle() + "\" hiện đã ngừng kinh doanh!");
            }

            int currentStock = lockedBook.getQuantity() != null ? lockedBook.getQuantity() : 0;

            if (requestedQty <= 0 || currentStock < requestedQty) {
                throw new IllegalArgumentException(
                        "Sách \"" + lockedBook.getTitle() + "\" không đủ số lượng trong kho (còn " + currentStock + " cuốn)!"
                );
            }

            // Trừ số lượng sách trong kho ngay trong transaction có khóa dữ liệu
            lockedBook.setQuantity(currentStock - requestedQty);
            bookRepository.save(lockedBook);

            BigDecimal effectivePrice = resolveEffectiveBookPrice(lockedBook, activePromos);
            subtotal = subtotal.add(effectivePrice.multiply(BigDecimal.valueOf(requestedQty)));

            OrderDetail detail = new OrderDetail();
            detail.setBook(lockedBook);
            detail.setQuantity(requestedQty);
            detail.setPrice(effectivePrice);
            preparedDetails.add(detail);
        }

        // 4. Tính phí vận chuyển & kiểm tra Voucher (nếu có)
        BigDecimal shippingFee = STANDARD_SHIPPING_FEE;

        BigDecimal discountAmount = BigDecimal.ZERO;
        String appliedVoucherCode = null;

        if (request.getVoucherCode() != null && !request.getVoucherCode().trim().isEmpty()) {
            String code = request.getVoucherCode().trim();
            Voucher voucher = voucherRepository.findByCodeIgnoreCaseWithLock(code)
                    .orElseThrow(() -> new IllegalArgumentException("Mã giảm giá \"" + code.toUpperCase() + "\" không tồn tại!"));

            discountAmount = discountAmount.add(computeVoucherDiscount(voucher, user, subtotal));
            appliedVoucherCode = voucher.getCode();

            int used = voucher.getUsedCount() != null ? voucher.getUsedCount() : 0;
            voucher.setUsedCount(used + 1);
            voucherRepository.save(voucher);

            userVoucherRepository.save(new UserVoucher(user, voucher));
        }

        if (request.getFreeshipCode() != null && !request.getFreeshipCode().trim().isEmpty()) {
            String fCode = request.getFreeshipCode().trim();
            Voucher fVoucher = voucherRepository.findByCodeIgnoreCaseWithLock(fCode)
                    .orElseThrow(() -> new IllegalArgumentException("Mã Freeship \"" + fCode.toUpperCase() + "\" không tồn tại!"));
            if (!"FREESHIP".equalsIgnoreCase(fVoucher.getDiscountType())) {
                throw new IllegalArgumentException("Mã \"" + fVoucher.getCode() + "\" không phải là mã miễn phí vận chuyển!");
            }

            discountAmount = discountAmount.add(computeVoucherDiscount(fVoucher, user, subtotal));
            appliedVoucherCode = appliedVoucherCode != null
                    ? appliedVoucherCode + ", " + fVoucher.getCode()
                    : fVoucher.getCode();

            int used = fVoucher.getUsedCount() != null ? fVoucher.getUsedCount() : 0;
            fVoucher.setUsedCount(used + 1);
            voucherRepository.save(fVoucher);

            userVoucherRepository.save(new UserVoucher(user, fVoucher));
        }

        BigDecimal totalPrice = subtotal.add(shippingFee).subtract(discountAmount).max(BigDecimal.ZERO);

        // 5. Lưu đơn hàng với trạng thái PENDING & lịch sử trạng thái
        Order order = new Order();
        order.setUser(user);
        order.setTotalPrice(totalPrice);
        order.setShippingFee(shippingFee);
        order.setDiscountAmount(discountAmount);
        order.setVoucherCode(appliedVoucherCode);
        order.setStatus("PENDING");
        order.setOrderDate(LocalDateTime.now());
        order.setReceiverName(receiverName);
        order.setReceiverPhone(receiverPhone);
        order.setReceiverEmail(receiverEmail);
        order.setReceiverAddress(receiverAddress);
        order.setNote(request.getNote() != null ? request.getNote().trim() : null);
        order.setFromCart(isFromCart);

        Order savedOrder = orderRepository.save(order);

        for (OrderDetail detail : preparedDetails) {
            detail.setOrder(savedOrder);
            orderDetailRepository.save(detail);
        }

        orderStatusHistoryRepository.save(
                new OrderStatusHistory(savedOrder, null, "PENDING", user.getUsername())
        );

        // 6. Rẽ nhánh theo phương thức thanh toán
        if ("COD".equals(method)) {
            Payment payment = new Payment();
            payment.setOrder(savedOrder);
            payment.setPaymentMethod("COD");
            payment.setAmount(totalPrice);
            payment.setPaymentStatus("PENDING");
            payment.setTransactionCode("COD-" + savedOrder.getOrderId());
            paymentRepository.save(payment);

            // Nếu mua từ giỏ hàng -> chỉ xóa đúng các sản phẩm đã đặt, giữ lại món chưa tick
            // Nếu là Mua ngay (isFromCart == false) -> không đụng tới giỏ hàng
            if (isFromCart) {
                removePurchasedItemsFromCart(user, qtyByBookId.keySet());
            }

            return CheckoutResponse.builder()
                    .orderId(savedOrder.getOrderId())
                    .orderStatus("PENDING")
                    .paymentMethod("COD")
                    .paymentStatus("PENDING")
                    .transactionCode(payment.getTransactionCode())
                    .subtotal(subtotal)
                    .shippingFee(shippingFee)
                    .discountAmount(discountAmount)
                    .totalPrice(totalPrice)
                    .paymentUrl(null)
                    .message("Đặt hàng thành công! Bạn sẽ thanh toán khi nhận hàng.")
                    .build();
        } else {
            // Thanh toán Online (VNPAY / MOMO / BANK_TRANSFER)
            // Tạo bản ghi Payment ở trạng thái PENDING trước khi chuyển sang Cổng thanh toán
            // Giữ nguyên CartItems phòng trường hợp giao dịch Online thất bại và quay lại Checkout
            String txCode;
            long payOsOrderCode = 0L;
            if ("VNPAY".equals(method)) {
                txCode = savedOrder.getOrderId() + "_" + System.currentTimeMillis();
            } else if ("BANK_TRANSFER".equals(method) && payOsService.isConfigured()) {
                payOsOrderCode = Long.parseLong(savedOrder.getOrderId() + String.valueOf((System.currentTimeMillis() % 900000L) + 100000L));
                txCode = "PAYOS-" + payOsOrderCode;
            } else {
                txCode = method + "-" + savedOrder.getOrderId() + "-" + (System.currentTimeMillis() % 1000000);
            }
            Payment payment = new Payment();
            payment.setOrder(savedOrder);
            payment.setPaymentMethod(method);
            payment.setAmount(totalPrice);
            payment.setPaymentStatus("PENDING");
            payment.setTransactionCode(txCode);
            paymentRepository.save(payment);

            String targetPaymentUrl = "/payment-gateway?orderId=" + savedOrder.getOrderId();
            if ("VNPAY".equals(method) && vnPayService.isConfigured()) {
                targetPaymentUrl = vnPayService.createPaymentUrl(
                        txCode,
                        totalPrice,
                        "Thanh toan don hang " + savedOrder.getOrderId(),
                        "127.0.0.1"
                );
            } else if ("BANK_TRANSFER".equals(method) && payOsService.isConfigured()) {
                targetPaymentUrl = payOsService.createPaymentLink(
                        payOsOrderCode,
                        totalPrice.intValue(),
                        "DH " + savedOrder.getOrderId()
                );
            }

            return CheckoutResponse.builder()
                    .orderId(savedOrder.getOrderId())
                    .orderStatus("PENDING")
                    .paymentMethod(method)
                    .paymentStatus("PENDING")
                    .transactionCode(txCode)
                    .subtotal(subtotal)
                    .shippingFee(shippingFee)
                    .discountAmount(discountAmount)
                    .totalPrice(totalPrice)
                    .paymentUrl(targetPaymentUrl)
                    .message("Đang chuyển hướng đến cổng thanh toán " + method + "...")
                    .build();
        }
    }

    @Override
    public Map<String, Object> processPayOsReturn(Map<String, String> params) {
        String orderCodeStr = params.get("orderCode");
        if (orderCodeStr == null || orderCodeStr.isBlank()) {
            return Map.of("success", false, "message", "Thiếu mã giao dịch PayOS (orderCode)!");
        }
        long orderCode;
        try {
            orderCode = Long.parseLong(orderCodeStr.trim());
        } catch (NumberFormatException e) {
            return Map.of("success", false, "message", "Mã giao dịch PayOS không hợp lệ!");
        }

        Payment payment = paymentRepository.findByTransactionCode("PAYOS-" + orderCode).orElse(null);
        if (payment == null || payment.getOrder() == null) {
            return Map.of("success", false, "message", "Không tìm thấy giao dịch PayOS #" + orderCode);
        }
        Order order = payment.getOrder();
        Integer orderId = order.getOrderId();

        if ("SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
            return Map.of("success", true, "orderId", orderId, "message", "Đơn hàng đã thanh toán thành công trước đó.");
        }

        boolean cancelledFlag = "true".equalsIgnoreCase(params.get("cancel"));
        String payOsStatus = payOsService.checkPaymentStatus(orderCode);

        if ("PAID".equalsIgnoreCase(payOsStatus)) {
            payment.setPaymentStatus("SUCCESS");
            payment.setPaidAt(LocalDateTime.now());
            paymentRepository.save(payment);

            if (Boolean.TRUE.equals(order.getFromCart()) && order.getUser() != null) {
                List<OrderDetail> details = orderDetailRepository.findByOrder(order);
                Set<Integer> bookIds = new HashSet<>();
                for (OrderDetail d : details) {
                    if (d.getBook() != null && d.getBook().getBookId() != null) {
                        bookIds.add(d.getBook().getBookId());
                    }
                }
                removePurchasedItemsFromCart(order.getUser(), bookIds);
            }
            return Map.of("success", true, "orderId", orderId, "message", "Thanh toán VietQR (PayOS) thành công!");
        }

        if (cancelledFlag || "CANCELLED".equalsIgnoreCase(payOsStatus) || "EXPIRED".equalsIgnoreCase(payOsStatus)) {
            payment.setPaymentStatus("FAILED");
            paymentRepository.save(payment);
            if (!"CANCELED".equalsIgnoreCase(order.getStatus())) {
                String oldStatus = order.getStatus() != null ? order.getStatus() : "PENDING";
                order.setStatus("CANCELED");
                orderRepository.save(order);
                orderStatusHistoryRepository.save(new OrderStatusHistory(order, oldStatus, "CANCELED", "PAYOS"));
                restoreOrderInventoryAndVoucher(order);
            }
            return Map.of("success", false, "orderId", orderId, "message", "Giao dịch PayOS đã bị hủy hoặc hết hạn.");
        }

        return Map.of("success", false, "orderId", orderId, "message", "Giao dịch đang chờ thanh toán. Trạng thái PayOS: " + payOsStatus);
    }

    @Override
    public Map<String, Object> processVnPayReturn(Map<String, String> params) {
        if (!vnPayService.verifySignature(params)) {
            return Map.of(
                    "success", false,
                    "message", "Chữ ký xác thực từ VNPay không hợp lệ!"
            );
        }

        String txnRef = params.get("vnp_TxnRef");
        if (txnRef == null || txnRef.isBlank()) {
            return Map.of("success", false, "message", "Thiếu mã giao dịch VNPay (vnp_TxnRef)!");
        }

        Integer orderId;
        try {
            orderId = Integer.parseInt(txnRef.split("_")[0]);
        } catch (NumberFormatException e) {
            return Map.of("success", false, "message", "Mã đơn hàng từ VNPay không hợp lệ!");
        }

        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            return Map.of("success", false, "message", "Không tìm thấy đơn hàng #" + orderId);
        }

        Payment payment = paymentRepository.findByOrder(order).orElse(null);
        String responseCode = params.get("vnp_ResponseCode");
        String txNo = params.get("vnp_TransactionNo");

        if (payment != null && "SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
            return Map.of(
                    "success", true,
                    "orderId", orderId,
                    "message", "Đơn hàng đã được thanh toán thành công trước đó."
            );
        }

        if ("00".equals(responseCode)) {
            if (payment != null) {
                payment.setPaymentStatus("SUCCESS");
                payment.setPaidAt(LocalDateTime.now());
                if (txNo != null && !txNo.isBlank()) {
                    payment.setTransactionCode("VNPAY-" + txNo);
                }
                paymentRepository.save(payment);
            }
            if (Boolean.TRUE.equals(order.getFromCart()) && order.getUser() != null) {
                List<OrderDetail> details = orderDetailRepository.findByOrder(order);
                Set<Integer> bookIds = new HashSet<>();
                for (OrderDetail d : details) {
                    if (d.getBook() != null && d.getBook().getBookId() != null) {
                        bookIds.add(d.getBook().getBookId());
                    }
                }
                removePurchasedItemsFromCart(order.getUser(), bookIds);
            }
            return Map.of(
                    "success", true,
                    "orderId", orderId,
                    "message", "Thanh toán VNPay thành công!"
            );
        }

        if (payment != null && !"FAILED".equalsIgnoreCase(payment.getPaymentStatus())) {
            payment.setPaymentStatus("FAILED");
            paymentRepository.save(payment);
        }
        if (!"CANCELED".equalsIgnoreCase(order.getStatus())) {
            String oldStatus = order.getStatus() != null ? order.getStatus() : "PENDING";
            order.setStatus("CANCELED");
            orderRepository.save(order);
            orderStatusHistoryRepository.save(new OrderStatusHistory(order, oldStatus, "CANCELED", "VNPAY"));
            restoreOrderInventoryAndVoucher(order);
        }
        return Map.of(
                "success", false,
                "orderId", orderId,
                "message", "Thanh toán VNPay không thành công hoặc đã bị hủy (mã lỗi: " + responseCode + ")."
        );
    }

    @Override
    public CheckoutResponse processPaymentCallback(User user, PaymentCallbackRequest request) {
        if (request == null || request.getOrderId() == null) {
            throw new IllegalArgumentException("Thiếu mã đơn hàng để xử lý kết quả thanh toán!");
        }

        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + request.getOrderId()));

        if (!order.getUser().getUserId().equals(user.getUserId())) {
            throw new IllegalArgumentException("Bạn không có quyền thao tác với đơn hàng này!");
        }

        Payment payment = paymentRepository.findByOrder(order)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy giao dịch thanh toán cho đơn hàng này!"));

        // Chống xử lý trùng lặp (Idempotency) nếu callback được gọi lại nhiều lần
        if (!"PENDING".equalsIgnoreCase(payment.getPaymentStatus())) {
            return CheckoutResponse.builder()
                    .orderId(order.getOrderId())
                    .orderStatus(order.getStatus())
                    .paymentMethod(payment.getPaymentMethod())
                    .paymentStatus(payment.getPaymentStatus())
                    .transactionCode(payment.getTransactionCode())
                    .totalPrice(order.getTotalPrice())
                    .message("Giao dịch đã được xử lý trước đó với trạng thái: " + payment.getPaymentStatus())
                    .build();
        }

        if (Boolean.TRUE.equals(request.getSuccess())) {
            // Nhánh [Thành công]: Cập nhật thanh toán -> SUCCESS
            payment.setPaymentStatus("SUCCESS");
            payment.setPaidAt(LocalDateTime.now());
            if (request.getTransactionCode() != null && !request.getTransactionCode().trim().isEmpty()) {
                payment.setTransactionCode(request.getTransactionCode().trim());
            }
            paymentRepository.save(payment);

            // Chỉ xóa khỏi giỏ hàng những sản phẩm nằm trong đơn nếu đơn này xuất phát từ Giỏ hàng
            if (Boolean.TRUE.equals(order.getFromCart())) {
                Set<Integer> purchasedBookIds = new HashSet<>();
                for (OrderDetail d : orderDetailRepository.findByOrder(order)) {
                    if (d.getBook() != null) {
                        purchasedBookIds.add(d.getBook().getBookId());
                    }
                }
                removePurchasedItemsFromCart(user, purchasedBookIds);
            }

            return CheckoutResponse.builder()
                    .orderId(order.getOrderId())
                    .orderStatus(order.getStatus())
                    .paymentMethod(payment.getPaymentMethod())
                    .paymentStatus("SUCCESS")
                    .transactionCode(payment.getTransactionCode())
                    .totalPrice(order.getTotalPrice())
                    .message("Thanh toán thành công! Đơn hàng #" + order.getOrderId() + " đã được ghi nhận.")
                    .build();
        } else {
            // Nhánh [Thất bại]: Hủy đơn, đánh dấu FAILED, hoàn tồn kho & hoàn lại voucher, giữ nguyên giỏ hàng
            String oldStatus = order.getStatus();
            order.setStatus("CANCELED");
            orderRepository.save(order);

            payment.setPaymentStatus("FAILED");
            paymentRepository.save(payment);

            orderStatusHistoryRepository.save(
                    new OrderStatusHistory(order, oldStatus, "CANCELED", user.getUsername())
            );

            restoreOrderInventoryAndVoucher(order);

            return CheckoutResponse.builder()
                    .orderId(order.getOrderId())
                    .orderStatus("CANCELED")
                    .paymentMethod(payment.getPaymentMethod())
                    .paymentStatus("FAILED")
                    .transactionCode(payment.getTransactionCode())
                    .totalPrice(order.getTotalPrice())
                    .message("Thanh toán thất bại hoặc đã bị hủy. Số lượng tồn kho và mã giảm giá (nếu có) đã được hoàn lại.")
                    .build();
        }
    }

    /**
     * Hoàn lại tồn kho sách (có khóa dữ liệu) và hoàn lại lượt dùng Voucher khi đơn hàng bị hủy.
     */
    private void restoreOrderInventoryAndVoucher(Order order) {
        List<OrderDetail> details = new ArrayList<>(orderDetailRepository.findByOrder(order));
        details.sort(Comparator.comparing(d -> d.getBook().getBookId()));
        for (OrderDetail detail : details) {
            Book lockedBook = bookRepository.findByIdWithLock(detail.getBook().getBookId()).orElse(null);
            if (lockedBook != null) {
                int stock = lockedBook.getQuantity() != null ? lockedBook.getQuantity() : 0;
                lockedBook.setQuantity(stock + detail.getQuantity());
                bookRepository.save(lockedBook);
            }
        }

        if (order.getVoucherCode() != null && !order.getVoucherCode().isEmpty() && order.getUser() != null) {
            voucherRepository.findByCodeIgnoreCaseWithLock(order.getVoucherCode()).ifPresent(voucher -> {
                int used = voucher.getUsedCount() != null ? voucher.getUsedCount() : 0;
                voucher.setUsedCount(Math.max(0, used - 1));
                voucherRepository.save(voucher);

                userVoucherRepository.findByUserAndVoucher(order.getUser(), voucher)
                        .ifPresent(userVoucherRepository::delete);
            });
        }
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDto getOrderById(User user, Integer orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + orderId));

        String role = user.getRole() != null ? user.getRole().toLowerCase() : "";
        boolean isAdmin = "admin".equals(role) || "role_admin".equals(role);
        boolean isAssignedShipper = order.getShipper() != null && order.getShipper().getUserId().equals(user.getUserId());
        if (!isAdmin && !isAssignedShipper && !order.getUser().getUserId().equals(user.getUserId())) {
            throw new IllegalArgumentException("Bạn không có quyền xem đơn hàng này!");
        }

        return convertToOrderDto(order);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderDto> getMyOrders(User user) {
        List<Order> orders = orderRepository.findByUserOrderByOrderDateDesc(user);
        List<OrderDto> result = new ArrayList<>();
        for (Order order : orders) {
            result.add(convertToOrderDto(order));
        }
        return result;
    }

    @Override
    public OrderDto cancelOrderByUser(User user, Integer orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + orderId));

        if (!order.getUser().getUserId().equals(user.getUserId())) {
            throw new IllegalArgumentException("Bạn không có quyền hủy đơn hàng này!");
        }

        String currentStatus = order.getStatus() != null ? order.getStatus().toUpperCase() : "PENDING";
        if (!"PENDING".equals(currentStatus)) {
            throw new IllegalArgumentException("Chỉ có thể hủy đơn hàng khi đơn đang ở trạng thái Chờ xác nhận!");
        }

        order.setStatus("CANCELED");
        orderRepository.save(order);

        orderStatusHistoryRepository.save(
                new OrderStatusHistory(order, currentStatus, "CANCELED", user.getUsername())
        );

        restoreOrderInventoryAndVoucher(order);

        Payment payment = paymentRepository.findByOrder(order).orElse(null);
        if (payment != null) {
            if ("SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
                payment.setPaymentStatus("REFUNDED");
            } else if ("PENDING".equalsIgnoreCase(payment.getPaymentStatus())) {
                payment.setPaymentStatus("FAILED");
            }
            paymentRepository.save(payment);
        }

        return convertToOrderDto(order);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderDto> getAllOrdersForAdmin() {
        List<Order> orders = orderRepository.findAllByOrderByOrderDateDesc();
        List<OrderDto> result = new ArrayList<>();
        for (Order order : orders) {
            result.add(convertToOrderDto(order));
        }
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserDTO> getActiveShippers() {
        List<User> shippers = userRepository.findActiveShippers();
        List<UserDTO> result = new ArrayList<>();
        for (User s : shippers) {
            UserDTO dto = new UserDTO();
            dto.setUserId(s.getUserId());
            dto.setUsername(s.getUsername());
            dto.setFullName(s.getFullName());
            dto.setEmail(s.getEmail());
            dto.setPhone(s.getPhone());
            dto.setAddress(s.getAddress());
            dto.setRole(s.getRole());
            result.add(dto);
        }
        return result;
    }

    @Override
    public OrderDto updateOrderByAdmin(User admin, Integer orderId, UpdateOrderStatusRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Dữ liệu cập nhật đơn hàng không hợp lệ!");
        }

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + orderId));

        String currentStatus = order.getStatus() != null ? order.getStatus().toUpperCase() : "PENDING";
        if ("COMPLETED".equals(currentStatus) || "CANCELED".equals(currentStatus) || "RETURNED".equals(currentStatus)) {
            throw new IllegalArgumentException("Đơn hàng đã ở trạng thái kết thúc (" + currentStatus + "), không thể chỉnh sửa thêm!");
        }

        // Gán Shipper nếu Admin có chọn
        if (request.getShipperId() != null) {
            User shipper = userRepository.findById(request.getShipperId())
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy Shipper được chọn!"));
            String role = shipper.getRole() != null ? shipper.getRole().toLowerCase() : "";
            if (!role.contains("shipper")) {
                throw new IllegalArgumentException("Người dùng được chọn không có vai trò Shipper!");
            }
            order.setShipper(shipper);
        }

        // Cập nhật trạng thái mới (nếu có truyền)
        if (request.getStatus() != null && !request.getStatus().trim().isEmpty()) {
            String nextStatus = request.getStatus().trim().toUpperCase();
            if (!ALLOWED_ORDER_STATUSES.contains(nextStatus)) {
                throw new IllegalArgumentException("Trạng thái đơn hàng không hợp lệ: " + nextStatus);
            }

            if (!nextStatus.equals(currentStatus)) {
                if ("SHIPPING".equals(nextStatus) && order.getShipper() == null) {
                    throw new IllegalArgumentException("Vui lòng chọn Shipper phụ trách trước khi chuyển đơn sang Đang giao!");
                }

                order.setStatus(nextStatus);
                orderStatusHistoryRepository.save(
                        new OrderStatusHistory(order, currentStatus, nextStatus, admin.getUsername())
                );

                Payment payment = paymentRepository.findByOrder(order).orElse(null);

                if ("CANCELED".equals(nextStatus) || "RETURNED".equals(nextStatus)) {
                    restoreOrderInventoryAndVoucher(order);
                    if (payment != null) {
                        if ("SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
                            payment.setPaymentStatus("REFUNDED");
                        } else if ("PENDING".equalsIgnoreCase(payment.getPaymentStatus())) {
                            payment.setPaymentStatus("FAILED");
                        }
                        paymentRepository.save(payment);
                    }
                } else if (("COMPLETED".equals(nextStatus) || "DELIVERED".equals(nextStatus)) && payment != null) {
                    if ("COD".equalsIgnoreCase(payment.getPaymentMethod()) && !"SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
                        payment.setPaymentStatus("SUCCESS");
                        payment.setPaidAt(LocalDateTime.now());
                        paymentRepository.save(payment);
                    }
                }
            }
        }

        Order saved = orderRepository.save(order);
        return convertToOrderDto(saved);
    }

    @Override
    public OrderDto confirmReceivedByUser(User user, Integer orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + orderId));
        if (!order.getUser().getUserId().equals(user.getUserId())) {
            throw new IllegalArgumentException("Bạn không có quyền xác nhận đơn hàng này!");
        }
        String currentStatus = order.getStatus() != null ? order.getStatus().toUpperCase() : "PENDING";
        if (!"DELIVERED".equals(currentStatus)) {
            throw new IllegalArgumentException("Chỉ có thể xác nhận đã nhận hàng khi đơn ở trạng thái Đã giao (DELIVERED)!");
        }
        order.setStatus("COMPLETED");
        Order saved = orderRepository.save(order);
        orderStatusHistoryRepository.save(
                new OrderStatusHistory(order, currentStatus, "COMPLETED", user.getUsername())
        );
        return convertToOrderDto(saved);
    }

    @Override
    public OrderDto requestReturnByUser(User user, Integer orderId, String reason) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + orderId));
        if (!order.getUser().getUserId().equals(user.getUserId())) {
            throw new IllegalArgumentException("Bạn không có quyền yêu cầu trả hàng cho đơn này!");
        }
        String currentStatus = order.getStatus() != null ? order.getStatus().toUpperCase() : "PENDING";
        if (!"DELIVERED".equals(currentStatus)) {
            throw new IllegalArgumentException("Chỉ có thể yêu cầu trả hàng/hoàn tiền khi đơn ở trạng thái Đã giao (DELIVERED)!");
        }
        String cleanReason = reason != null ? reason.trim() : "";
        if (cleanReason.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập lý do trả hàng / hoàn tiền!");
        }
        order.setStatus("RETURN_REQUESTED");
        String existingNote = order.getNote() != null && !order.getNote().isBlank() ? order.getNote() + " | " : "";
        order.setNote(existingNote + "[Trả hàng/Hoàn tiền]: " + cleanReason);
        Order saved = orderRepository.save(order);
        orderStatusHistoryRepository.save(
                new OrderStatusHistory(order, currentStatus, "RETURN_REQUESTED", user.getUsername())
        );
        return convertToOrderDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderDto> getOrdersForShipper(User shipper) {
        if (shipper == null || shipper.getUserId() == null) {
            throw new IllegalArgumentException("Không xác định được thông tin Shipper!");
        }
        List<Order> orders = orderRepository.findByShipper_UserIdOrderByOrderDateDesc(shipper.getUserId());
        List<OrderDto> result = new ArrayList<>();
        for (Order order : orders) {
            result.add(convertToOrderDto(order));
        }
        return result;
    }

    @Override
    public OrderDto updateOrderByShipper(User shipper, Integer orderId, ShipperUpdateOrderRequest request) {
        if (shipper == null || shipper.getUserId() == null) {
            throw new IllegalArgumentException("Không xác định được thông tin Shipper!");
        }
        if (request == null || request.getStatus() == null || request.getStatus().trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn trạng thái cập nhật (COMPLETED hoặc CANCELED)!");
        }

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy đơn hàng #" + orderId));

        if (order.getShipper() == null || !order.getShipper().getUserId().equals(shipper.getUserId())) {
            throw new IllegalArgumentException("Bạn không được phân công giao đơn hàng #" + orderId);
        }

        String currentStatus = order.getStatus() != null ? order.getStatus().toUpperCase() : "PENDING";
        if (!"SHIPPING".equals(currentStatus)) {
            throw new IllegalArgumentException("Chỉ có thể cập nhật đơn hàng đang ở trạng thái Đang giao (SHIPPING)!");
        }

        String nextStatus = request.getStatus().trim().toUpperCase();
        if (!"DELIVERED".equals(nextStatus) && !"COMPLETED".equals(nextStatus) && !"CANCELED".equals(nextStatus)) {
            throw new IllegalArgumentException("Shipper chỉ được cập nhật trạng thái DELIVERED, COMPLETED hoặc CANCELED!");
        }

        String note = request.getNote() != null ? request.getNote().trim() : null;
        if ("CANCELED".equals(nextStatus) && (note == null || note.isEmpty())) {
            throw new IllegalArgumentException("Vui lòng nhập lý do hủy / giao thất bại!");
        }

        order.setStatus(nextStatus);
        orderStatusHistoryRepository.save(
                new OrderStatusHistory(order, currentStatus, nextStatus, shipper.getUsername())
        );
        deliveryHistoryRepository.save(
                new DeliveryHistory(order, shipper, nextStatus, note)
        );

        if (request.getProofImageUrl() != null && !request.getProofImageUrl().trim().isEmpty()) {
            deliveryProofRepository.save(
                    new DeliveryProof(order, shipper, request.getProofImageUrl().trim())
            );
        }

        Payment payment = paymentRepository.findByOrder(order).orElse(null);
        if (("DELIVERED".equals(nextStatus) || "COMPLETED".equals(nextStatus)) && payment != null) {
            if ("COD".equalsIgnoreCase(payment.getPaymentMethod()) && !"SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
                payment.setPaymentStatus("SUCCESS");
                payment.setPaidAt(LocalDateTime.now());
                paymentRepository.save(payment);
            }
        } else if ("CANCELED".equals(nextStatus)) {
            restoreOrderInventoryAndVoucher(order);
            if (payment != null) {
                if ("SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
                    payment.setPaymentStatus("REFUNDED");
                } else if ("PENDING".equalsIgnoreCase(payment.getPaymentStatus())) {
                    payment.setPaymentStatus("FAILED");
                }
                paymentRepository.save(payment);
            }
        }

        Order saved = orderRepository.save(order);
        return convertToOrderDto(saved);
    }

    private OrderDto convertToOrderDto(Order order) {
        Payment payment = paymentRepository.findByOrder(order).orElse(null);
        List<OrderDetail> details = orderDetailRepository.findByOrder(order);
        List<OrderDetailDto> detailDtos = new ArrayList<>();

        for (OrderDetail d : details) {
            Book b = d.getBook();
            detailDtos.add(OrderDetailDto.builder()
                    .orderDetailId(d.getOrderDetailId())
                    .bookId(b != null ? b.getBookId() : null)
                    .bookTitle(b != null ? b.getTitle() : "Sách")
                    .bookImage(b != null ? b.getImage() : null)
                    .quantity(d.getQuantity())
                    .price(d.getPrice())
                    .build());
        }

        List<OrderStatusHistoryDto> historyDtos = new ArrayList<>();
        for (OrderStatusHistory h : orderStatusHistoryRepository.findByOrderOrderByChangedAtDesc(order)) {
            historyDtos.add(OrderStatusHistoryDto.builder()
                    .historyId(h.getHistoryId())
                    .oldStatus(h.getOldStatus())
                    .newStatus(h.getNewStatus())
                    .changedAt(h.getChangedAt())
                    .changedBy(h.getChangedBy())
                    .build());
        }

        List<DeliveryProof> proofs = deliveryProofRepository.findByOrderOrderByCreatedAtDesc(order);
        String latestProofUrl = proofs.isEmpty() ? null : proofs.get(0).getImageUrl();

        List<DeliveryHistory> deliveryLogs = deliveryHistoryRepository.findByOrderOrderByUpdatedAtDesc(order);
        String latestDeliveryNote = deliveryLogs.isEmpty() ? null : deliveryLogs.get(0).getNote();

        return OrderDto.builder()
                .orderId(order.getOrderId())
                .userId(order.getUser() != null ? order.getUser().getUserId() : null)
                .customerUsername(order.getUser() != null ? order.getUser().getUsername() : null)
                .totalPrice(order.getTotalPrice())
                .shippingFee(order.getShippingFee())
                .discountAmount(order.getDiscountAmount())
                .voucherCode(order.getVoucherCode())
                .status(order.getStatus())
                .orderDate(order.getOrderDate())
                .shipperId(order.getShipper() != null ? order.getShipper().getUserId() : null)
                .shipperName(order.getShipper() != null
                        ? (order.getShipper().getFullName() != null ? order.getShipper().getFullName() : order.getShipper().getUsername())
                        : null)
                .receiverName(order.getReceiverName())
                .receiverPhone(order.getReceiverPhone())
                .receiverEmail(order.getReceiverEmail())
                .receiverAddress(order.getReceiverAddress())
                .note(order.getNote())
                .paymentMethod(payment != null ? payment.getPaymentMethod() : null)
                .paymentStatus(payment != null ? payment.getPaymentStatus() : null)
                .transactionCode(payment != null ? payment.getTransactionCode() : null)
                .paidAt(payment != null ? payment.getPaidAt() : null)
                .deliveryProofUrl(latestProofUrl)
                .deliveryNote(latestDeliveryNote)
                .orderDetails(detailDtos)
                .statusHistory(historyDtos)
                .build();
    }
}
