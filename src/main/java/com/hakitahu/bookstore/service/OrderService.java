package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.dto.order.*;
import com.hakitahu.bookstore.dto.response.UserDTO;
import com.hakitahu.bookstore.entity.User;

import java.util.List;
import java.util.Map;

public interface OrderService {
    VoucherCheckResponse validateVoucherForCart(User user, String code);
    VoucherCheckResponse validateVoucher(User user, VoucherValidateRequest request);
    CheckoutResponse placeOrder(User user, CheckoutRequest request);
    CheckoutResponse processPaymentCallback(User user, PaymentCallbackRequest request);
    Map<String, Object> processVnPayReturn(Map<String, String> params);
    Map<String, Object> processPayOsReturn(Map<String, String> params);
    OrderDto getOrderById(User user, Integer orderId);
    List<OrderDto> getMyOrders(User user);
    OrderDto cancelOrderByUser(User user, Integer orderId);
    OrderDto confirmReceivedByUser(User user, Integer orderId);
    OrderDto requestReturnByUser(User user, Integer orderId, String reason);

    // Dành cho Admin quản lý đơn hàng
    List<OrderDto> getAllOrdersForAdmin();
    List<UserDTO> getActiveShippers();
    OrderDto updateOrderByAdmin(User admin, Integer orderId, UpdateOrderStatusRequest request);

    // Dành cho Shipper giao hàng
    List<OrderDto> getOrdersForShipper(User shipper);
    OrderDto updateOrderByShipper(User shipper, Integer orderId, ShipperUpdateOrderRequest request);
}
