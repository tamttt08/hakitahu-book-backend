package com.hakitahu.bookstore.util;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.entity.Promotion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Tiện ích tính giá bán thực tế của sách sau khi áp dụng các chương trình khuyến mãi đang hoạt động.
 */
public final class PromotionPriceUtil {

    private PromotionPriceUtil() {
    }

    public static BigDecimal resolveEffectivePrice(Book book, List<Promotion> activePromotions) {
        BigDecimal originalPrice = book.getPrice() != null ? book.getPrice() : BigDecimal.ZERO;
        if (activePromotions == null || activePromotions.isEmpty()) {
            return originalPrice;
        }

        BigDecimal bestPrice = originalPrice;
        for (Promotion promo : activePromotions) {
            boolean applies = promo.getBooks() != null && promo.getBooks().stream()
                    .anyMatch(b -> b.getBookId().equals(book.getBookId()));
            if (!applies) continue;

            BigDecimal val = promo.getDiscountValue() != null ? promo.getDiscountValue() : BigDecimal.ZERO;
            BigDecimal candidate;
            if ("PERCENT".equalsIgnoreCase(promo.getDiscountType())) {
                BigDecimal rate = BigDecimal.valueOf(100).subtract(val).max(BigDecimal.ZERO);
                candidate = originalPrice.multiply(rate)
                        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
            } else {
                candidate = originalPrice.subtract(val).max(BigDecimal.ZERO);
            }

            if (candidate.compareTo(bestPrice) < 0) {
                bestPrice = candidate;
            }
        }
        return bestPrice;
    }
}
