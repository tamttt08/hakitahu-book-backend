package com.hakitahu.bookstore.dto.cart;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CartItemDTO {
    private Integer cartItemId;
    private Integer bookId;
    private String bookTitle;
    private String bookAuthor;
    private String bookImage;
    private Integer quantity;
    private Integer stockQuantity;
    private BigDecimal price;
    private BigDecimal subTotal;
}
