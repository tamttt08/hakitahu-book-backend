package com.hakitahu.bookstore.dto.order;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderDto {
    private Integer orderId;
    private Integer userId;
    private String customerUsername;
    private BigDecimal totalPrice;
    private BigDecimal shippingFee;
    private BigDecimal discountAmount;
    private String voucherCode;
    private String status;
    private LocalDateTime orderDate;
    private Integer shipperId;
    private String shipperName;
    private String receiverName;
    private String receiverPhone;
    private String receiverEmail;
    private String receiverAddress;
    private String note;
    private String paymentMethod;
    private String paymentStatus;
    private String transactionCode;
    private LocalDateTime paidAt;
    private String deliveryProofUrl;
    private String deliveryNote;
    private List<OrderDetailDto> orderDetails;
    private List<OrderStatusHistoryDto> statusHistory;
}
