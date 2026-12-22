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
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AiChatService {

    private static final String GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=";

    private final BookRepository bookRepository;
    private final HttpClient httpClient;
    private final Map<Integer, Boolean> aiEnabledByUser = new ConcurrentHashMap<>();

    @Value("${gemini.api.key:}")
    private String geminiApiKey;

    public AiChatService(BookRepository bookRepository) {
        this.bookRepository = bookRepository;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
    }

    public boolean isAiEnabled(Integer userId) {
        if (userId == null) return false;
        return aiEnabledByUser.getOrDefault(userId, true);
    }

    public void setAiEnabled(Integer userId, boolean enabled) {
        if (userId != null) {
            aiEnabledByUser.put(userId, enabled);
        }
    }

    public String generateReply(String customerMessage) {
        if (customerMessage == null || customerMessage.isBlank()) {
            return null;
        }
        if (customerMessage.startsWith("[IMAGE:") || customerMessage.startsWith("[PRODUCT:")) {
            return "Cảm ơn bạn đã gửi thông tin! Nhân viên Hakitahu Book sẽ kiểm tra và phản hồi bạn sớm nhất nhé.";
        }
        if (geminiApiKey == null || geminiApiKey.isBlank()) {
            System.err.println("[AiChatService] GEMINI_API_KEY đang rỗng hoặc chưa được nạp!");
            return null;
        }

        try {
            List<Book> allActiveBooks = bookRepository.findAll().stream()
                    .filter(b -> b.getStatus() == null || Boolean.TRUE.equals(b.getStatus()))
                    .toList();
            List<Book> books = selectRelevantBooks(customerMessage, allActiveBooks, 15);

            StringBuilder catalog = new StringBuilder();
            for (Book b : books) {
                String cat = b.getCategory() != null ? b.getCategory().getCategoryName() : "";
                catalog.append("- ")
                        .append(b.getTitle())
                        .append(" (Tác giả: ").append(b.getAuthor() != null ? b.getAuthor() : "Đang cập nhật")
                        .append(", Thể loại: ").append(cat)
                        .append(", Giá: ").append(b.getPrice() != null ? b.getPrice().intValue() : 0).append("đ")
                        .append(", Tồn kho: ").append(b.getQuantity() != null ? b.getQuantity() : 0)
                        .append(")\n");
            }

            String prompt = "Bạn là nhân viên tư vấn thân thiện của nhà sách trực tuyến HAKITAHU BOOK.\n"
                    + "Thông tin cửa hàng: Freeship cho đơn từ 250.000đ, phí ship mặc định 30.000đ. Hỗ trợ thanh toán COD, VNPay, MoMo. Đổi trả trong 7 ngày nếu sách lỗi.\n"
                    + "Một số sách hiện có tại cửa hàng:\n" + catalog + "\n"
                    + "Khách hàng vừa nhắn: \"" + customerMessage + "\"\n\n"
                    + "Hãy trả lời ngắn gọn, tự nhiên bằng tiếng Việt (tối đa 3-4 câu), tư vấn đúng sách hoặc giải đáp thắc mắc của khách.";

            String escaped = prompt
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("\r", "")
                    .replace("\n", "\\n");
            String jsonBody = "{\"contents\":[{\"parts\":[{\"text\":\"" + escaped + "\"}]}]}";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(GEMINI_URL + geminiApiKey.trim()))
                    .timeout(Duration.ofSeconds(12))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                System.err.println("[AiChatService] Gemini HTTP " + response.statusCode() + ": " + response.body());
                return null;
            }

            Matcher m = Pattern.compile("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(response.body());
            if (m.find()) {
                return m.group(1)
                        .replace("\\n", "\n")
                        .replace("\\\"", "\"")
                        .replace("\\\\", "\\")
                        .trim();
            }
            System.err.println("[AiChatService] Không parse được text từ Gemini response: " + response.body());
        } catch (Exception e) {
            System.err.println("[AiChatService] Lỗi gọi Gemini: " + e.getMessage());
        }
        return null;
    }

    private List<Book> selectRelevantBooks(String query, List<Book> allBooks, int maxCount) {
        String normQuery = normalize(query);
        List<String> keywords = Arrays.stream(normQuery.split("\\s+"))
                .filter(w -> w.length() >= 2)
                .toList();
        if (keywords.isEmpty()) {
            return allBooks.stream().limit(maxCount).toList();
        }

        List<Book> matched = allBooks.stream()
                .map(b -> {
                    String title = normalize(b.getTitle());
                    String author = normalize(b.getAuthor());
                    String cat = normalize(b.getCategory() != null ? b.getCategory().getCategoryName() : "");
                    int score = 0;
                    for (String kw : keywords) {
                        if (title.contains(kw)) score += 3;
                        else if (cat.contains(kw)) score += 2;
                        else if (author.contains(kw)) score += 2;
                    }
                    return Map.entry(b, score);
                })
                .filter(e -> e.getValue() > 0)
                .sorted(Comparator.<Map.Entry<Book, Integer>>comparingInt(Map.Entry::getValue).reversed())
                .limit(maxCount)
                .map(Map.Entry::getKey)
                .toList();

        return matched.isEmpty() ? allBooks.stream().limit(maxCount).toList() : matched;
    }

    public List<String> findProductCardsForReply(String customerMessage, String aiReply) {
        if (aiReply == null || aiReply.isBlank()) {
            return List.of();
        }
        String normReply = normalize(aiReply);
        List<Book> allActive = bookRepository.findAll().stream()
                .filter(b -> b.getStatus() == null || Boolean.TRUE.equals(b.getStatus()))
                .toList();

        return allActive.stream()
                .filter(b -> {
                    String normTitle = normalize(b.getTitle());
                    return normTitle.length() >= 3 && normReply.contains(normTitle);
                })
                .limit(3)
                .map(b -> {
                    String title = escapeJson(b.getTitle());
                    String image = escapeJson(b.getImage() != null ? b.getImage() : "");
                    int price = b.getPrice() != null ? b.getPrice().intValue() : 0;
                    return "[PRODUCT:{\"bookId\":" + b.getBookId()
                            + ",\"title\":\"" + title + "\""
                            + ",\"price\":" + price
                            + ",\"image\":\"" + image + "\"}]";
                })
                .toList();
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "")
                .replace("\n", " ");
    }

    private String normalize(String text) {
        if (text == null) return "";
        String n = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase()
                .replaceAll("[^a-z0-9\\s]", " ");
        return n.trim();
    }
}
