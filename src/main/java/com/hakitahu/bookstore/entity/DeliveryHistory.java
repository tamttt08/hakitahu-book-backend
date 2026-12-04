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
@Table(name = "DeliveryHistory")
public class DeliveryHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "DeliveryID")
    private Integer deliveryId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "OrderID")
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ShipperID")
    private User shipper;

    @Column(name = "Status", length = 30)
    private String status;

    @Column(name = "UpdatedAt", updatable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @Column(name = "Note", length = 255)
    private String note;

    public DeliveryHistory(Order order, User shipper, String status, String note) {
        this.order = order;
        this.shipper = shipper;
        this.status = status;
        this.note = note;
        this.updatedAt = LocalDateTime.now();
    }
}
