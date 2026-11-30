package com.hakitahu.bookstore.dto.order;

import lombok.Data;

import java.util.List;

@Data
public class VoucherValidateRequest {
    private String code;
    private List<CheckoutItemRequest> items;
}
