package com.hakitahu.bookstore.repository;

import com.hakitahu.bookstore.entity.ChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ChatMessageRepository extends JpaRepository<ChatMessage, Integer> {
    List<ChatMessage> findByUser_UserIdOrderByCreatedAtAsc(Integer userId);
    List<ChatMessage> findAllByOrderByCreatedAtDesc();
}
