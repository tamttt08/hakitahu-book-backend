package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.entity.StockReceipt;
import com.hakitahu.bookstore.entity.StockReceiptDetail;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.BookRepository;
import com.hakitahu.bookstore.repository.StockReceiptDetailRepository;
import com.hakitahu.bookstore.repository.StockReceiptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional
public class StockReceiptService {

    private static final BigDecimal MAX_UNIT_IMPORT_PRICE = new BigDecimal("99999999.99");

    private final StockReceiptRepository stockReceiptRepository;
    private final StockReceiptDetailRepository stockReceiptDetailRepository;
    private final BookRepository bookRepository;

    public StockReceiptService(StockReceiptRepository stockReceiptRepository,
                               StockReceiptDetailRepository stockReceiptDetailRepository,
                               BookRepository bookRepository) {
        this.stockReceiptRepository = stockReceiptRepository;
        this.stockReceiptDetailRepository = stockReceiptDetailRepository;
        this.bookRepository = bookRepository;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getAllReceipts() {
        List<StockReceipt> receipts = stockReceiptRepository.findAllByOrderByReceiptDateDesc();
        List<Map<String, Object>> result = new ArrayList<>();
        for (StockReceipt r : receipts) {
            List<StockReceiptDetail> details = stockReceiptDetailRepository.findByReceipt_ReceiptId(r.getReceiptId());
            result.add(toReceiptMap(r, details));
        }
        return result;
    }

    public Map<String, Object> createReceipt(User admin, String note, List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng chọn ít nhất 1 cuốn sách để nhập kho!");
        }

        StockReceipt receipt = new StockReceipt();
        receipt.setCreatedBy(admin);
        receipt.setReceiptDate(LocalDateTime.now());
        receipt.setNote(note != null ? note.trim() : null);
        StockReceipt savedReceipt = stockReceiptRepository.save(receipt);

        List<StockReceiptDetail> savedDetails = new ArrayList<>();
        for (Map<String, Object> item : items) {
            Integer bookId = item.get("bookId") != null ? Integer.valueOf(item.get("bookId").toString()) : null;
            Integer quantity = item.get("quantity") != null ? Integer.valueOf(item.get("quantity").toString()) : null;
            BigDecimal importPrice = item.get("importPrice") != null
                    ? new BigDecimal(item.get("importPrice").toString())
                    : BigDecimal.ZERO;

            if (bookId == null) {
                throw new IllegalArgumentException("Thiếu thông tin sách trong chi tiết nhập kho!");
            }
            if (quantity == null || quantity <= 0) {
                throw new IllegalArgumentException("Số lượng nhập phải lớn hơn 0!");
            }
            if (importPrice.compareTo(BigDecimal.ZERO) < 0 || importPrice.compareTo(MAX_UNIT_IMPORT_PRICE) > 0) {
                throw new IllegalArgumentException("Giá nhập mỗi cuốn phải từ 0 đến 99.999.999 đ!");
            }

            Book book = bookRepository.findById(bookId)
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy sách #" + bookId));

            int currentQty = book.getQuantity() != null ? book.getQuantity() : 0;
            book.setQuantity(currentQty + quantity);
            bookRepository.save(book);

            StockReceiptDetail detail = new StockReceiptDetail();
            detail.setReceipt(savedReceipt);
            detail.setBook(book);
            detail.setQuantity(quantity);
            detail.setImportPrice(importPrice);
            savedDetails.add(stockReceiptDetailRepository.save(detail));
        }

        return toReceiptMap(savedReceipt, savedDetails);
    }

    private Map<String, Object> toReceiptMap(StockReceipt receipt, List<StockReceiptDetail> details) {
        int totalQuantity = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        List<Map<String, Object>> detailMaps = new ArrayList<>();

        for (StockReceiptDetail d : details) {
            int qty = d.getQuantity() != null ? d.getQuantity() : 0;
            BigDecimal unitPrice = d.getImportPrice() != null ? d.getImportPrice() : BigDecimal.ZERO;
            BigDecimal lineTotal = unitPrice.multiply(BigDecimal.valueOf(qty));
            totalQuantity += qty;
            totalAmount = totalAmount.add(lineTotal);

            Book b = d.getBook();
            Map<String, Object> dm = new HashMap<>();
            dm.put("receiptDetailId", d.getReceiptDetailId());
            dm.put("bookId", b != null ? b.getBookId() : null);
            dm.put("bookTitle", b != null ? b.getTitle() : "Sách");
            dm.put("bookImage", b != null ? b.getImage() : null);
            dm.put("currentStock", b != null && b.getQuantity() != null ? b.getQuantity() : 0);
            dm.put("quantity", qty);
            dm.put("importPrice", unitPrice);
            dm.put("lineTotal", lineTotal);
            detailMaps.add(dm);
        }

        User creator = receipt.getCreatedBy();
        Map<String, Object> map = new HashMap<>();
        map.put("receiptId", receipt.getReceiptId());
        map.put("receiptDate", receipt.getReceiptDate());
        map.put("note", receipt.getNote());
        map.put("createdById", creator != null ? creator.getUserId() : null);
        map.put("createdByUsername", creator != null ? creator.getUsername() : null);
        map.put("createdByFullName", creator != null
                ? (creator.getFullName() != null ? creator.getFullName() : creator.getUsername())
                : "Admin");
        map.put("totalQuantity", totalQuantity);
        map.put("totalAmount", totalAmount);
        map.put("details", detailMaps);
        return map;
    }
}
