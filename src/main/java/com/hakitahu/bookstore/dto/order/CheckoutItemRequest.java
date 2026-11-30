package com.hakitahu.bookstore.dto.order;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CheckoutItemRequest {
    private Integer bookId;
    private Integer quantity;
    private Integer cartItemId;
}
