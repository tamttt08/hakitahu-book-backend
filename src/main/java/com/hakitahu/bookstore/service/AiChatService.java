package com.hakitahu.bookstore.service;

import com.hakitahu.bookstore.entity.Book;
import com.hakitahu.bookstore.repository.BookRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AiChatService {

    private static final String GEMINI_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=";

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
            return null;
        }

        try {
            List<Book> books = bookRepository.findAll().stream()
                    .filter(b -> b.getStatus() == null || Boolean.TRUE.equals(b.getStatus()))
                    .limit(35)
                    .toList();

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
        } catch (Exception ignored) {
        }
        return null;
    }
}
