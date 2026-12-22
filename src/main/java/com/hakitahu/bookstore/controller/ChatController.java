package com.hakitahu.bookstore.controller;

import com.hakitahu.bookstore.entity.ChatMessage;
import com.hakitahu.bookstore.entity.User;
import com.hakitahu.bookstore.repository.ChatMessageRepository;
import com.hakitahu.bookstore.repository.UserRepository;
import com.hakitahu.bookstore.service.AiChatService;
import jakarta.annotation.PostConstruct;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/chat")
@CrossOrigin(origins = "http://localhost:5173")
public class ChatController {

    private final ChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final AiChatService aiChatService;

    public ChatController(ChatMessageRepository chatMessageRepository,
                          UserRepository userRepository,
                          JdbcTemplate jdbcTemplate,
                          AiChatService aiChatService) {
        this.chatMessageRepository = chatMessageRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.aiChatService = aiChatService;
    }

    @PostConstruct
    public void ensureChatTableExists() {
        try {
            jdbcTemplate.execute(
                    "IF OBJECT_ID('ChatMessages', 'U') IS NULL " +
                    "CREATE TABLE ChatMessages (" +
                    "MessageID INT IDENTITY PRIMARY KEY, " +
                    "UserID INT NOT NULL, " +
                    "SenderRole NVARCHAR(20) NOT NULL, " +
                    "Content NVARCHAR(MAX) NOT NULL, " +
                    "IsRead BIT NOT NULL DEFAULT 0, " +
                    "CreatedAt DATETIME DEFAULT GETDATE(), " +
                    "FOREIGN KEY (UserID) REFERENCES Users(UserID)" +
                    ")"
            );
        } catch (Exception ignored) {
        }
    }

    private User getCurrentUser(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return null;
        }
        String principal = authentication.getName();
        return userRepository.findByUsername(principal)
                .or(() -> userRepository.findByEmail(principal))
                .orElse(null);
    }

    private Map<String, Object> toDto(ChatMessage m) {
        Map<String, Object> map = new HashMap<>();
        map.put("messageId", m.getMessageId());
        map.put("userId", m.getUser() != null ? m.getUser().getUserId() : null);
        map.put("senderRole", m.getSenderRole());
        map.put("content", m.getContent());
        map.put("isRead", Boolean.TRUE.equals(m.getIsRead()));
        map.put("createdAt", m.getCreatedAt());
        return map;
    }

    // 1. Khách hàng lấy lịch sử chat của mình
    @GetMapping("/my-messages")
    public ResponseEntity<?> getMyMessages(Authentication authentication) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập!"));
        }
        List<Map<String, Object>> list = chatMessageRepository.findByUser_UserIdOrderByCreatedAtAsc(user.getUserId())
                .stream().map(this::toDto).toList();
        return ResponseEntity.ok(list);
    }

    // 2. Khách hàng gửi tin nhắn cho Admin
    @PostMapping("/send")
    public ResponseEntity<?> sendMessage(Authentication authentication, @RequestBody Map<String, String> body) {
        User user = getCurrentUser(authentication);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Vui lòng đăng nhập để nhắn tin!"));
        }
        String content = body.get("content") != null ? body.get("content").trim() : "";
        if (content.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Nội dung tin nhắn không được để trống!"));
        }

        ChatMessage msg = new ChatMessage();
        msg.setUser(user);
        msg.setSenderRole("USER");
        msg.setContent(content);
        msg.setIsRead(false);
        msg.setCreatedAt(LocalDateTime.now());
        ChatMessage savedUserMsg = chatMessageRepository.save(msg);

        Map<String, Object> result = new HashMap<>();
        result.put("userMessage", toDto(savedUserMsg));

        if (aiChatService.isAiEnabled(user.getUserId())) {
            String aiReply = aiChatService.generateReply(content);
            if (aiReply != null && !aiReply.isBlank()) {
                savedUserMsg.setIsRead(true);
                chatMessageRepository.save(savedUserMsg);

                ChatMessage botMsg = new ChatMessage();
                botMsg.setUser(user);
                botMsg.setSenderRole("BOT");
                botMsg.setContent(aiReply);
                botMsg.setIsRead(true);
                botMsg.setCreatedAt(LocalDateTime.now());
                ChatMessage savedBotMsg = chatMessageRepository.save(botMsg);
                result.put("botMessage", toDto(savedBotMsg));

                List<Map<String, Object>> botMessages = new ArrayList<>();
                botMessages.add(toDto(savedBotMsg));
                for (String productCard : aiChatService.findProductCardsForReply(content, aiReply)) {
                    ChatMessage prodMsg = new ChatMessage();
                    prodMsg.setUser(user);
                    prodMsg.setSenderRole("BOT");
                    prodMsg.setContent(productCard);
                    prodMsg.setIsRead(true);
                    prodMsg.setCreatedAt(LocalDateTime.now());
                    botMessages.add(toDto(chatMessageRepository.save(prodMsg)));
                }
                result.put("botMessages", botMessages);
            }
        }
        return ResponseEntity.ok(result);
    }

    // 3. Admin lấy danh sách các cuộc hội thoại (sắp xếp theo tin nhắn mới nhất)
    @GetMapping("/admin/conversations")
    public ResponseEntity<List<Map<String, Object>>> getConversations() {
        List<ChatMessage> all = chatMessageRepository.findAllByOrderByCreatedAtDesc();
        Map<Integer, Map<String, Object>> convMap = new LinkedHashMap<>();

        for (ChatMessage m : all) {
            User u = m.getUser();
            if (u == null || u.getUserId() == null) continue;
            Integer uid = u.getUserId();

            Map<String, Object> conv = convMap.get(uid);
            if (conv == null) {
                conv = new HashMap<>();
                conv.put("userId", uid);
                conv.put("username", u.getUsername());
                conv.put("fullName", u.getFullName() != null ? u.getFullName() : u.getUsername());
                conv.put("email", u.getEmail());
                conv.put("lastMessage", m.getContent());
                conv.put("lastSenderRole", m.getSenderRole());
                conv.put("lastMessageAt", m.getCreatedAt());
                conv.put("unreadCount", 0);
                conv.put("aiEnabled", aiChatService.isAiEnabled(uid));
                convMap.put(uid, conv);
            }
            if ("USER".equalsIgnoreCase(m.getSenderRole()) && !Boolean.TRUE.equals(m.getIsRead())) {
                conv.put("unreadCount", (int) conv.get("unreadCount") + 1);
            }
        }
        return ResponseEntity.ok(new ArrayList<>(convMap.values()));
    }

    // 4. Admin lấy toàn bộ tin nhắn với 1 khách hàng và đánh dấu đã đọc
    @GetMapping("/admin/conversations/{userId}")
    public ResponseEntity<List<Map<String, Object>>> getConversationMessages(@PathVariable Integer userId) {
        List<ChatMessage> msgs = chatMessageRepository.findByUser_UserIdOrderByCreatedAtAsc(userId);
        List<ChatMessage> toMarkRead = new ArrayList<>();
        for (ChatMessage m : msgs) {
            if ("USER".equalsIgnoreCase(m.getSenderRole()) && !Boolean.TRUE.equals(m.getIsRead())) {
                m.setIsRead(true);
                toMarkRead.add(m);
            }
        }
        if (!toMarkRead.isEmpty()) {
            chatMessageRepository.saveAll(toMarkRead);
        }
        return ResponseEntity.ok(msgs.stream().map(this::toDto).toList());
    }

    // 5. Admin trả lời tin nhắn cho khách hàng
    @PostMapping("/admin/reply/{userId}")
    public ResponseEntity<?> replyToUser(@PathVariable Integer userId, @RequestBody Map<String, String> body) {
        String content = body.get("content") != null ? body.get("content").trim() : "";
        if (content.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Nội dung tin nhắn không được để trống!"));
        }
        User customer = userRepository.findById(userId).orElse(null);
        if (customer == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Không tìm thấy khách hàng!"));
        }

        // Khi Admin nhảy vào trả lời, tự động tạm tắt AI cho cuộc hội thoại này
        aiChatService.setAiEnabled(userId, false);

        ChatMessage msg = new ChatMessage();
        msg.setUser(customer);
        msg.setSenderRole("ADMIN");
        msg.setContent(content);
        msg.setIsRead(true);
        msg.setCreatedAt(LocalDateTime.now());
        return ResponseEntity.ok(toDto(chatMessageRepository.save(msg)));
    }

    // 6. Admin bật / tắt AI tự động trả lời cho 1 khách hàng
    @PutMapping("/admin/ai-toggle/{userId}")
    public ResponseEntity<Map<String, Object>> toggleAiForUser(@PathVariable Integer userId) {
        boolean next = !aiChatService.isAiEnabled(userId);
        aiChatService.setAiEnabled(userId, next);
        return ResponseEntity.ok(Map.of("userId", userId, "aiEnabled", next));
    }
}
