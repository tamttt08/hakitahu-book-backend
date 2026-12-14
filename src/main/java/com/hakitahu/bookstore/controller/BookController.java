package com.hakitahu.bookstore.controller;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.repository.ReviewRepository;
import com.hakitahu.bookstore.service.AiSearchService;
import com.hakitahu.bookstore.service.BookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/books")
@CrossOrigin(origins = "http://localhost:5173") // Thêm dòng này
public class BookController {

    private final BookService bookService;
    private final ReviewRepository reviewRepository;
    private final AiSearchService aiSearchService;

    public BookController(BookService bookService, ReviewRepository reviewRepository, AiSearchService aiSearchService) {
        this.bookService = bookService;
        this.reviewRepository = reviewRepository;
        this.aiSearchService = aiSearchService;
    }

    private void attachRatingSummaries(List<Book> books) {
        Map<Integer, Object[]> summaryMap = new HashMap<>();
        for (Object[] row : reviewRepository.findBookRatingSummaries()) {
            if (row[0] != null) {
                summaryMap.put(((Number) row[0]).intValue(), row);
            }
        }
        for (Book b : books) {
            Object[] row = summaryMap.get(b.getBookId());
            if (row != null) {
                double avg = row[1] != null ? ((Number) row[1]).doubleValue() : 0.0;
                b.setAverageRating(Math.round(avg * 10.0) / 10.0);
                b.setReviewCount(row[2] != null ? ((Number) row[2]).longValue() : 0L);
            } else {
                b.setAverageRating(0.0);
                b.setReviewCount(0L);
            }
        }
    }

    @GetMapping
    public ResponseEntity<List<Book>> getAllBooks() {
        List<Book> books = bookService.getAllBooks();
        attachRatingSummaries(books);
        return ResponseEntity.ok(books);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Book> getBookById(@PathVariable Integer id) {
        Book book = bookService.getBookById(id);
        attachRatingSummaries(List.of(book));
        return ResponseEntity.ok(book);
    }

    @SuppressWarnings("unchecked")
    @GetMapping("/ai-search")
    public ResponseEntity<Map<String, Object>> aiSearchBooks(@RequestParam(required = false, defaultValue = "") String q) {
        Map<String, Object> res = aiSearchService.searchBooksWithAi(q);
        List<Book> books = (List<Book>) res.get("books");
        if (books != null && !books.isEmpty()) {
            attachRatingSummaries(books);
        }
        return ResponseEntity.ok(res);
    }

    @PostMapping
    public ResponseEntity<Book> createBook(@RequestBody Book book) {
        return ResponseEntity.ok(bookService.createBook(book));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Book> updateBook(@PathVariable Integer id, @RequestBody Book bookDetails) {
        return ResponseEntity.ok(bookService.updateBook(id, bookDetails));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteBook(@PathVariable Integer id) {
        bookService.deleteBook(id);
        return ResponseEntity.noContent().build();
    }
}