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
@Table(name = "DeliveryProof")
public class DeliveryProof {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ProofID")
    private Integer proofId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "OrderID", nullable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ShipperID", nullable = false)
    private User shipper;

    @Column(name = "ImageUrl", nullable = false, length = 255)
    private String imageUrl;

    @Column(name = "CreatedAt", updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public DeliveryProof(Order order, User shipper, String imageUrl) {
        this.order = order;
        this.shipper = shipper;
        this.imageUrl = imageUrl;
        this.createdAt = LocalDateTime.now();
    }
}
