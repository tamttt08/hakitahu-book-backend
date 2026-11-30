package com.hakitahu.bookstore.dto.order;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CheckoutResponse {
    private Integer orderId;
    private String orderStatus;
    private String paymentMethod;
    private String paymentStatus;
    private String transactionCode;
    private BigDecimal subtotal;
    private BigDecimal shippingFee;
    private BigDecimal discountAmount;
    private BigDecimal totalPrice;
    private String paymentUrl; // URL trang cổng thanh toán mô phỏng (nếu thanh toán online)
    private String message;
}
