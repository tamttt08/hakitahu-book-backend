package com.hakitahu.bookstore.dto.order;

import java.math.BigDecimal;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderDetailDto {
    private Integer orderDetailId;
    private Integer bookId;
    private String bookTitle;
    private String bookImage;
    private Integer quantity;
    private BigDecimal price;
}
