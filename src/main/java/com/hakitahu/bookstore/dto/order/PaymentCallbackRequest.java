package com.hakitahu.bookstore.dto.order;

import lombok.Data;

@Data
public class PaymentCallbackRequest {
    private Integer orderId;
    private Boolean success;
    private String transactionCode;
    private String reason;
}
