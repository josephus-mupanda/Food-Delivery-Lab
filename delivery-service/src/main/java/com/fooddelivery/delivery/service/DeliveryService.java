package com.fooddelivery.delivery.service;

import com.fooddelivery.delivery.client.CustomerClient;
import com.fooddelivery.delivery.client.CustomerDto;
import com.fooddelivery.delivery.client.OrderClient;
import com.fooddelivery.delivery.client.OrderDto;
import com.fooddelivery.delivery.dto.DeliveryResponse;
import com.fooddelivery.delivery.event.DeliveryStatusUpdatedEvent;
import com.fooddelivery.delivery.exception.BadRequestException;
import com.fooddelivery.delivery.exception.ResourceNotFoundException;
import com.fooddelivery.delivery.model.Delivery;
import com.fooddelivery.delivery.model.DeliveryStatus;
import com.fooddelivery.delivery.model.Role;
import com.fooddelivery.delivery.repository.DeliveryRepository;
import com.fooddelivery.delivery.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DeliveryService {

    private static final List<DeliveryStatus> ACTIVE_STATUSES =
            List.of(DeliveryStatus.ASSIGNED, DeliveryStatus.PICKED_UP);

    private final DeliveryRepository deliveryRepository;
    private final OrderClient orderClient;
    private final CustomerClient customerClient;
    private final NotificationService notificationService;
    private final ApplicationEventPublisher eventPublisher;

    /** Creates the delivery of a newly placed order and assigns the first free driver, if any. */
    @Transactional
    public void createDeliveryForOrder(Long orderId) {
        // A message can be delivered more than once: if we already have this delivery, do nothing.
        if (deliveryRepository.existsByOrderId(orderId)) {
            log.info("Delivery for order #{} already exists, skipping", orderId);
            return;
        }

        // Ask the Order Service for the order details (REST call through OpenFeign).
        OrderDto order = orderClient.getOrder(orderId);
        if (order.isCancelled()) {
            log.info("Order #{} was cancelled before its delivery was created, skipping", orderId);
            return;
        }

        Delivery delivery = Delivery.builder()
                .orderId(order.id())
                .customerId(order.customerId())
                .customerName(order.customerName())
                .restaurantName(order.restaurantName())
                .restaurantOwnerId(order.restaurantOwnerId())
                .pickupAddress(order.pickupAddress())
                .deliveryAddress(order.deliveryAddress())
                .status(DeliveryStatus.PENDING)
                .build();

        findAvailableDriver().ifPresent(driverId -> assign(delivery, driverId));

        Delivery saved = deliveryRepository.save(delivery);
        log.info("Delivery #{} created for order #{} with status {}", saved.getId(), orderId, saved.getStatus());

        notificationService.sendOrderConfirmation(order);
        if (saved.getDriverId() != null) {
            notificationService.notifyDriverAssigned(saved);
            publishStatusUpdate(saved);
        }
    }

    /** The order was cancelled: cancel its delivery too (if it is not already on its way). */
    @Transactional
    public void cancelDeliveryForOrder(Long orderId) {
        deliveryRepository.findByOrderId(orderId).ifPresent(delivery -> {
            if (delivery.getStatus() == DeliveryStatus.PICKED_UP || delivery.getStatus() == DeliveryStatus.DELIVERED) {
                log.warn("Order #{} was cancelled but its delivery is already {}", orderId, delivery.getStatus());
                return;
            }
            delivery.setStatus(DeliveryStatus.CANCELLED);
            notificationService.sendOrderCancelled(delivery);
        });
    }

    public DeliveryResponse getById(Long id, AuthenticatedUser currentUser) {
        Delivery delivery = findDelivery(id);
        requireParticipant(delivery, currentUser);
        return DeliveryResponse.from(delivery);
    }

    public DeliveryResponse getByOrderId(Long orderId, AuthenticatedUser currentUser) {
        Delivery delivery = deliveryRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("No delivery found for order " + orderId));
        requireParticipant(delivery, currentUser);
        return DeliveryResponse.from(delivery);
    }

    /** Drivers see the deliveries assigned to them; everyone else sees deliveries of their own orders. */
    public List<DeliveryResponse> getMine(AuthenticatedUser currentUser) {
        List<Delivery> deliveries = currentUser.role() == Role.DRIVER
                ? deliveryRepository.findByDriverIdOrderByCreatedAtDesc(currentUser.id())
                : deliveryRepository.findByCustomerIdOrderByCreatedAtDesc(currentUser.id());
        return deliveries.stream().map(DeliveryResponse::from).toList();
    }

    public List<DeliveryResponse> getAll(DeliveryStatus status) {
        List<Delivery> deliveries = status != null
                ? deliveryRepository.findByStatusOrderByCreatedAtDesc(status)
                : deliveryRepository.findAll();
        return deliveries.stream().map(DeliveryResponse::from).toList();
    }

    @Transactional
    public DeliveryResponse assignDriver(Long deliveryId, Long driverId) {
        Delivery delivery = findDelivery(deliveryId);
        if (delivery.getStatus() != DeliveryStatus.PENDING && delivery.getStatus() != DeliveryStatus.ASSIGNED) {
            throw new BadRequestException("Cannot (re)assign a driver once delivery is " + delivery.getStatus());
        }
        // Ask the Customer Service if this account exists and is a driver.
        CustomerDto driver = customerClient.getCustomer(driverId);
        if (driver.role() != Role.DRIVER) {
            throw new ResourceNotFoundException("Driver not found with id " + driverId);
        }
        assign(delivery, driverId);
        notificationService.notifyDriverAssigned(delivery);
        publishStatusUpdate(delivery);
        return DeliveryResponse.from(delivery);
    }

    /** Driver progress: ASSIGNED -> PICKED_UP -> DELIVERED. */
    @Transactional
    public DeliveryResponse updateStatus(Long deliveryId, DeliveryStatus newStatus, AuthenticatedUser currentUser) {
        Delivery delivery = findDelivery(deliveryId);
        boolean isAssignedDriver = currentUser.id().equals(delivery.getDriverId());
        if (!currentUser.isAdmin() && !isAssignedDriver) {
            throw new AccessDeniedException("Only the assigned driver can update this delivery");
        }

        DeliveryStatus current = delivery.getStatus();
        if (current == DeliveryStatus.ASSIGNED && newStatus == DeliveryStatus.PICKED_UP) {
            delivery.setStatus(DeliveryStatus.PICKED_UP);
            delivery.setPickedUpAt(LocalDateTime.now());
        } else if (current == DeliveryStatus.PICKED_UP && newStatus == DeliveryStatus.DELIVERED) {
            delivery.setStatus(DeliveryStatus.DELIVERED);
            delivery.setDeliveredAt(LocalDateTime.now());
        } else {
            throw new BadRequestException("Invalid delivery status transition: " + current + " -> " + newStatus);
        }

        notificationService.sendDeliveryStatusUpdate(delivery);
        // The Order Service listens to this event and moves the order to OUT_FOR_DELIVERY / DELIVERED.
        publishStatusUpdate(delivery);
        return DeliveryResponse.from(delivery);
    }

    /** Sent to RabbitMQ after the commit by DeliveryEventPublisher. */
    private void publishStatusUpdate(Delivery delivery) {
        eventPublisher.publishEvent(new DeliveryStatusUpdatedEvent(
                delivery.getId(), delivery.getOrderId(), delivery.getDriverId(), delivery.getStatus().name()));
    }

    private void assign(Delivery delivery, Long driverId) {
        delivery.setDriverId(driverId);
        delivery.setStatus(DeliveryStatus.ASSIGNED);
        delivery.setAssignedAt(LocalDateTime.now());
    }

    /** First driver that has no delivery in progress. Drivers come from the Customer Service. */
    private Optional<Long> findAvailableDriver() {
        return customerClient.getDrivers().stream()
                .map(CustomerDto::id)
                .filter(driverId -> deliveryRepository.countByDriverIdAndStatusIn(driverId, ACTIVE_STATUSES) == 0)
                .findFirst();
    }

    private Delivery findDelivery(Long id) {
        return deliveryRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with id " + id));
    }

    private void requireParticipant(Delivery delivery, AuthenticatedUser currentUser) {
        boolean isCustomer = delivery.getCustomerId().equals(currentUser.id());
        boolean isDriver = currentUser.id().equals(delivery.getDriverId());
        boolean isRestaurantOwner = delivery.getRestaurantOwnerId().equals(currentUser.id());
        if (!currentUser.isAdmin() && !isCustomer && !isDriver && !isRestaurantOwner) {
            throw new AccessDeniedException("Not allowed to view this delivery");
        }
    }
}
