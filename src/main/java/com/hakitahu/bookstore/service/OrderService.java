package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.dto.order.*;
import com.hakitahu.bookstore.entity.User;

import java.util.List;

public interface OrderService {
    VoucherCheckResponse validateVoucherForCart(User user, String code);
    VoucherCheckResponse validateVoucher(User user, VoucherValidateRequest request);
    CheckoutResponse placeOrder(User user, CheckoutRequest request);
    CheckoutResponse processPaymentCallback(User user, PaymentCallbackRequest request);
    OrderDto getOrderById(User user, Integer orderId);
    List<OrderDto> getMyOrders(User user);
}
