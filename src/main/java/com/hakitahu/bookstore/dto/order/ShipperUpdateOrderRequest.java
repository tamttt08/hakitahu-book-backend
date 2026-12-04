package com.hakitahu.bookstore.dto.order;

import lombok.Data;

@Data
public class ShipperUpdateOrderRequest {
    private String status;        // COMPLETED hoặc CANCELED
    private String note;          // Ghi chú giao hàng / lý do giao thất bại
    private String proofImageUrl; // URL ảnh bằng chứng giao hàng (nếu có)
}
