package com.hakitahu.bookstore.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class PayOsService {

    private static final String PAYOS_API_URL = "https://api-merchant.payos.vn/v2/payment-requests";

    private final HttpClient httpClient;

    @Value("${payos.client-id:}")
    private String clientId;

    @Value("${payos.api-key:}")
    private String apiKey;

    @Value("${payos.checksum-key:}")
    private String checksumKey;

    @Value("${payos.return-url:http://localhost:5173/payos-return}")
    private String returnUrl;

    @Value("${payos.cancel-url:http://localhost:5173/payos-return}")
    private String cancelUrl;

    public PayOsService() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public boolean isConfigured() {
        return clientId != null && !clientId.isBlank()
                && apiKey != null && !apiKey.isBlank()
                && checksumKey != null && !checksumKey.isBlank();
    }

    public String createPaymentLink(long orderCode, int amount, String description) {
        if (!isConfigured()) {
            throw new IllegalStateException("Chưa cấu hình PayOS (PAYOS_CLIENT_ID / PAYOS_API_KEY / PAYOS_CHECKSUM_KEY)!");
        }

        String safeDesc = description != null ? description.trim() : ("DH" + orderCode);
        if (safeDesc.length() > 25) {
            safeDesc = safeDesc.substring(0, 25);
        }

        String rawData = "amount=" + amount
                + "&cancelUrl=" + cancelUrl.trim()
                + "&description=" + safeDesc
                + "&orderCode=" + orderCode
                + "&returnUrl=" + returnUrl.trim();
        String signature = hmacSHA256(checksumKey.trim(), rawData);

        String jsonBody = "{"
                + "\"orderCode\":" + orderCode + ","
                + "\"amount\":" + amount + ","
                + "\"description\":\"" + escapeJson(safeDesc) + "\","
                + "\"returnUrl\":\"" + escapeJson(returnUrl.trim()) + "\","
                + "\"cancelUrl\":\"" + escapeJson(cancelUrl.trim()) + "\","
                + "\"signature\":\"" + signature + "\""
                + "}";

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(PAYOS_API_URL))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .header("x-client-id", clientId.trim())
                    .header("x-api-key", apiKey.trim())
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            Matcher m = Pattern.compile("\"checkoutUrl\"\\s*:\\s*\"([^\"]+)\"").matcher(response.body());
            if (response.statusCode() >= 200 && response.statusCode() < 300 && m.find()) {
                return m.group(1).replace("\\/", "/");
            }
            throw new IllegalStateException("Không tạo được link thanh toán PayOS: " + response.body());
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Lỗi kết nối PayOS: " + e.getMessage(), e);
        }
    }

    public String checkPaymentStatus(long orderCode) {
        if (!isConfigured()) {
            return "PENDING";
        }
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(PAYOS_API_URL + "/" + orderCode))
                    .timeout(Duration.ofSeconds(10))
                    .header("x-client-id", clientId.trim())
                    .header("x-api-key", apiKey.trim())
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            Matcher m = Pattern.compile("\"status\"\\s*:\\s*\"([A-Z_]+)\"").matcher(response.body());
            if (response.statusCode() >= 200 && response.statusCode() < 300 && m.find()) {
                return m.group(1);
            }
        } catch (Exception ignored) {
        }
        return "PENDING";
    }

    private String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String hmacSHA256(String key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(raw.length * 2);
            for (byte b : raw) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("Lỗi tạo chữ ký HMAC-SHA256 cho PayOS", e);
        }
    }
}
