package com.hakitahu.bookstore.dto.order;

import lombok.Data;

import java.util.List;

@Data
public class CheckoutRequest {
    private String receiverName;
    private String receiverPhone;
    private String receiverEmail;
    private String receiverAddress;
    private String note;
    private String paymentMethod; // COD, VNPAY, MOMO, BANK_TRANSFER
    private String voucherCode;
    private String freeshipCode;
    private Boolean fromCart = true; // true: thanh toán từ giỏ hàng, false: Mua ngay (không xóa giỏ)
    private List<CheckoutItemRequest> items;
}
