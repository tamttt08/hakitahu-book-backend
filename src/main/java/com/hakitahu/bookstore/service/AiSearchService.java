package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.repository.BookRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.text.Normalizer;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AiSearchService {

    private static final String GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=";

    private final BookRepository bookRepository;
    private final HttpClient httpClient;

    @Value("${gemini.api.key:}")
    private String geminiApiKey;

    public AiSearchService(BookRepository bookRepository) {
        this.bookRepository = bookRepository;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public Map<String, Object> searchBooksWithAi(String query) {
        List<Book> activeBooks = bookRepository.findAll().stream()
                .filter(b -> b.getStatus() == null || Boolean.TRUE.equals(b.getStatus()))
                .toList();

        if (query == null || query.trim().isEmpty()) {
            return Map.of("books", activeBooks, "aiUsed", false);
        }

        String trimmedQuery = query.trim();
        List<Book> candidateBooks = filterByExplicitPriceRange(trimmedQuery, activeBooks);
        if (candidateBooks.isEmpty()) {
            candidateBooks = activeBooks;
        }

        if (geminiApiKey != null && !geminiApiKey.isBlank()) {
            try {
                List<Integer> matchedIds = callGeminiForBookIds(trimmedQuery, candidateBooks);
                if (!matchedIds.isEmpty()) {
                    Map<Integer, Book> byId = new HashMap<>();
                    for (Book b : candidateBooks) {
                        byId.put(b.getBookId(), b);
                    }
                    List<Book> aiBooks = new ArrayList<>();
                    for (Integer id : matchedIds) {
                        Book b = byId.get(id);
                        if (b != null) aiBooks.add(b);
                    }
                    if (!aiBooks.isEmpty()) {
                        return Map.of("books", prioritizeExactTitleMatches(trimmedQuery, aiBooks), "aiUsed", true);
                    }
                }
            } catch (Exception ignored) {
                // Fallback sang tìm kiếm thông minh nội bộ nếu Gemini API lỗi hoặc timeout
            }
        }

        List<Book> fallbackBooks = smartKeywordFallback(trimmedQuery, candidateBooks);
        return Map.of("books", prioritizeExactTitleMatches(trimmedQuery, fallbackBooks), "aiUsed", false);
    }

    private List<Integer> callGeminiForBookIds(String query, List<Book> books) throws Exception {
        StringBuilder catalog = new StringBuilder();
        for (Book b : books) {
            String cat = b.getCategory() != null ? b.getCategory().getCategoryName() : "";
            String desc = b.getDescription() != null ? b.getDescription().replaceAll("\\s+", " ") : "";
            if (desc.length() > 120) desc = desc.substring(0, 120);
            catalog.append(b.getBookId())
                    .append(" | ").append(b.getTitle())
                    .append(" | ").append(b.getAuthor() != null ? b.getAuthor() : "")
                    .append(" | ").append(cat)
                    .append(" | Giá: ").append(b.getPrice() != null ? b.getPrice().intValue() : 0).append("đ")
                    .append(" | ").append(desc)
                    .append("\n");
        }

        String prompt = "Bạn là trợ lý tìm kiếm sách của nhà sách HAKITAHU BOOK.\n"
                + "Yêu cầu tìm kiếm của khách: \"" + query + "\"\n\n"
                + "Danh sách sách hiện có (BookID | Tên | Tác giả | Danh mục | Giá | Mô tả):\n"
                + catalog + "\n"
                + "Hãy chọn ra tối đa 12 BookID phù hợp nhất với ý định của khách hàng (kể cả khi tìm theo cảm xúc, chủ đề, đối tượng tặng). "
                + "Nếu không có cuốn nào khớp trực tiếp, hãy chọn 6 BookID nổi bật/gần nhất. "
                + "Chỉ trả về duy nhất một mảng JSON các số nguyên BookID, ví dụ: [12, 5, 8]. Không giải thích thêm.";

        String escapedPrompt = prompt
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", "\\n");
        String jsonBody = "{\"contents\":[{\"parts\":[{\"text\":\"" + escapedPrompt + "\"}]}]}";

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(GEMINI_URL + geminiApiKey.trim()))
                .timeout(Duration.ofSeconds(12))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            return List.of();
        }

        Matcher m = Pattern.compile("\\[\\s*\\d+(?:\\s*,\\s*\\d+)*\\s*]").matcher(response.body());
        if (!m.find()) {
            return List.of();
        }

        List<Integer> ids = new ArrayList<>();
        Matcher numMatcher = Pattern.compile("\\d+").matcher(m.group());
        while (numMatcher.find()) {
            ids.add(Integer.parseInt(numMatcher.group()));
        }
        return ids;
    }

    private List<Book> smartKeywordFallback(String query, List<Book> activeBooks) {
        String normQuery = normalize(query);
        String[] tokens = normQuery.split("\\s+");

        List<Map.Entry<Book, Integer>> scored = new ArrayList<>();
        for (Book b : activeBooks) {
            String hay = normalize(
                    (b.getTitle() != null ? b.getTitle() : "") + " " +
                    (b.getAuthor() != null ? b.getAuthor() : "") + " " +
                    (b.getCategory() != null ? b.getCategory().getCategoryName() : "") + " " +
                    (b.getDescription() != null ? b.getDescription() : "")
            );
            int score = 0;
            if (hay.contains(normQuery)) score += 10;
            for (String t : tokens) {
                if (t.length() >= 2 && hay.contains(t)) score += 2;
            }
            if (score > 0) {
                scored.add(Map.entry(b, score));
            }
        }

        if (!scored.isEmpty()) {
            scored.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            return scored.stream().map(Map.Entry::getKey).toList();
        }

        return activeBooks.stream().limit(8).toList();
    }

    private List<Book> filterByExplicitPriceRange(String query, List<Book> books) {
        String norm = normalize(query).replace(".", "").replace(",", "");
        Matcher mRange = Pattern.compile("(\\d+)\\s*(k|nghin|ngan|d|vnd)?\\s*(?:den|toi|-|~)\\s*(\\d+)\\s*(k|nghin|ngan|d|vnd)?").matcher(norm);
        if (mRange.find()) {
            double min = parsePriceToken(mRange.group(1), mRange.group(2));
            double max = parsePriceToken(mRange.group(3), mRange.group(4));
            if (min > max) {
                double tmp = min; min = max; max = tmp;
            }
            final double fMin = min;
            final double fMax = max;
            return books.stream()
                    .filter(b -> b.getPrice() != null && b.getPrice().doubleValue() >= fMin && b.getPrice().doubleValue() <= fMax)
                    .toList();
        }
        Matcher mUnder = Pattern.compile("(?:duoi|nho hon|<=|<)\\s*(\\d+)\\s*(k|nghin|ngan|d|vnd)?").matcher(norm);
        if (mUnder.find()) {
            double max = parsePriceToken(mUnder.group(1), mUnder.group(2));
            return books.stream()
                    .filter(b -> b.getPrice() != null && b.getPrice().doubleValue() <= max)
                    .toList();
        }
        Matcher mOver = Pattern.compile("(?:tren|lon hon|tu|>=|>)\\s*(\\d+)\\s*(k|nghin|ngan|d|vnd)?").matcher(norm);
        if (mOver.find()) {
            double min = parsePriceToken(mOver.group(1), mOver.group(2));
            return books.stream()
                    .filter(b -> b.getPrice() != null && b.getPrice().doubleValue() >= min)
                    .toList();
        }
        return books;
    }

    private double parsePriceToken(String numStr, String unit) {
        double val = Double.parseDouble(numStr);
        if (unit != null && (unit.equals("k") || unit.equals("nghin") || unit.equals("ngan"))) {
            return val * 1000.0;
        }
        return val < 1000 ? val * 1000.0 : val;
    }

    private List<Book> prioritizeExactTitleMatches(String query, List<Book> books) {
        String normQuery = normalize(query)
                .replaceAll("^(?:sach|truyen|cuon)\\s+", "")
                .trim();
        if (normQuery.isEmpty()) return books;

        List<Book> exact = new ArrayList<>();
        List<Book> others = new ArrayList<>();
        for (Book b : books) {
            String normTitle = normalize(b.getTitle());
            if (normTitle.contains(normQuery) || normQuery.contains(normTitle)) {
                exact.add(b);
            } else {
                others.add(b);
            }
        }
        exact.addAll(others);
        return exact;
    }

    private String normalize(String input) {
        if (input == null) return "";
        String nfd = Normalizer.normalize(input, Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .trim();
    }
}
