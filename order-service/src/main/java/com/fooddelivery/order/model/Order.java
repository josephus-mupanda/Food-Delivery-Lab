package com.fooddelivery.order.model;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * In the monolith an Order pointed to Customer, Restaurant and Delivery entities.
 * Those now live in other services (other databases), so an Order keeps:
 * - their ids (customerId, restaurantId, deliveryId, driverId), with no foreign keys;
 * - a copy of the few values it needs to show or check (customerName, restaurantName, ...),
 *   taken when the order is placed. They are not updated if the original changes later.
 */
@Entity
@Table(name = "orders")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long customerId;

    @Column(nullable = false, length = 130)
    private String customerName;

    @Column(nullable = false)
    private Long restaurantId;

    @Column(nullable = false, length = 120)
    private String restaurantName;

    /** Needed to check "only the restaurant owner can update this order" without calling another service. */
    @Column(nullable = false)
    private Long restaurantOwnerId;

    /** Restaurant address, used by the Delivery Service as the pickup address. */
    @Column(nullable = false)
    private String pickupAddress;

    @Builder.Default
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private OrderStatus status;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalAmount;

    @Column(nullable = false)
    private String deliveryAddress;

    @Column(length = 500)
    private String specialInstructions;

    /** Filled in when the Delivery Service tells us about the delivery (DeliveryStatusUpdatedEvent). */
    private Long deliveryId;

    /** Filled in when a driver is assigned; lets the driver view the order. */
    private Long driverId;

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    public void addItem(OrderItem item) {
        item.setOrder(this);
        items.add(item);
    }
}
