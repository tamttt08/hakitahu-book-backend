package com.hakitahu.bookstore.dto.order;

import lombok.Data;

@Data
public class UpdateOrderStatusRequest {
    private String status;    // PENDING, CONFIRMED, SHIPPING, COMPLETED, CANCELED
    private Integer shipperId; // Optional: gán shipper phụ trách giao hàng
}
