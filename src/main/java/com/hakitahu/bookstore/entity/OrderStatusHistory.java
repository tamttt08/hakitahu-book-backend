package com.hakitahu.bookstore.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "OrderStatusHistory")
public class OrderStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "HistoryID")
    private Integer historyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "OrderID")
    private Order order;

    @Column(name = "OldStatus", length = 30)
    private String oldStatus;

    @Column(name = "NewStatus", length = 30)
    private String newStatus;

    @Column(name = "ChangedAt", updatable = false)
    private LocalDateTime changedAt = LocalDateTime.now();

    @Column(name = "ChangedBy", length = 50)
    private String changedBy;

    public OrderStatusHistory(Order order, String oldStatus, String newStatus, String changedBy) {
        this.order = order;
        this.oldStatus = oldStatus;
        this.newStatus = newStatus;
        this.changedBy = changedBy;
        this.changedAt = LocalDateTime.now();
    }
}
