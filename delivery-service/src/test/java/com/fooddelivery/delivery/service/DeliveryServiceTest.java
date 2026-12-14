package com.fooddelivery.delivery.service;

import com.fooddelivery.delivery.client.CustomerClient;
import com.fooddelivery.delivery.client.CustomerDto;
import com.fooddelivery.delivery.client.OrderClient;
import com.fooddelivery.delivery.client.OrderDto;
import com.fooddelivery.delivery.event.DeliveryStatusUpdatedEvent;
import com.fooddelivery.delivery.exception.BadRequestException;
import com.fooddelivery.delivery.model.Delivery;
import com.fooddelivery.delivery.model.DeliveryStatus;
import com.fooddelivery.delivery.model.Role;
import com.fooddelivery.delivery.repository.DeliveryRepository;
import com.fooddelivery.delivery.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Plain unit tests: the Feign clients and the repository are mocks. */
@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    private static final OrderDto ORDER_1 = new OrderDto(1L, "PLACED", 2L, "Alice Mensah", "Mama's Trattoria", 4L,
            "45 Cantonments Road, Accra", "12 Oxford Street, Osu", new BigDecimal("168.00"));

    @Mock
    private DeliveryRepository deliveryRepository;
    @Mock
    private OrderClient orderClient;
    @Mock
    private CustomerClient customerClient;
    @Mock
    private NotificationService notificationService;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private DeliveryService deliveryService;

    @Test
    void createDelivery_copiesOrderDetails_andAssignsFirstFreeDriver() {
        when(orderClient.getOrder(1L)).thenReturn(ORDER_1);
        when(customerClient.getDrivers()).thenReturn(List.of(
                new CustomerDto(6L, "Dave", "Tetteh", Role.DRIVER),
                new CustomerDto(7L, "Erin", "Addo", Role.DRIVER)));
        when(deliveryRepository.countByDriverIdAndStatusIn(eq(6L), anyCollection())).thenReturn(1L); // dave is busy
        when(deliveryRepository.countByDriverIdAndStatusIn(eq(7L), anyCollection())).thenReturn(0L); // erin is free
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(invocation -> invocation.getArgument(0));

        deliveryService.createDeliveryForOrder(1L);

        ArgumentCaptor<Delivery> saved = ArgumentCaptor.forClass(Delivery.class);
        verify(deliveryRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(DeliveryStatus.ASSIGNED);
        assertThat(saved.getValue().getDriverId()).isEqualTo(7L);
        assertThat(saved.getValue().getCustomerId()).isEqualTo(2L);
        assertThat(saved.getValue().getPickupAddress()).isEqualTo("45 Cantonments Road, Accra");
        verify(eventPublisher).publishEvent(any(DeliveryStatusUpdatedEvent.class)); // tells the Order Service
    }

    @Test
    void createDelivery_staysPending_whenNoDriverIsAvailable() {
        when(orderClient.getOrder(1L)).thenReturn(ORDER_1);
        when(customerClient.getDrivers()).thenReturn(List.of()); // also what the fallback returns if Customer Service is down
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(invocation -> invocation.getArgument(0));

        deliveryService.createDeliveryForOrder(1L);

        ArgumentCaptor<Delivery> saved = ArgumentCaptor.forClass(Delivery.class);
        verify(deliveryRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(saved.getValue().getDriverId()).isNull();
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void createDelivery_doesNothing_whenDeliveryAlreadyExists() {
        when(deliveryRepository.existsByOrderId(1L)).thenReturn(true);

        deliveryService.createDeliveryForOrder(1L);

        verifyNoInteractions(orderClient);
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void updateStatus_refusesToSkipPickedUp() {
        Delivery delivery = Delivery.builder().id(3L).orderId(1L).driverId(6L).status(DeliveryStatus.ASSIGNED).build();
        when(deliveryRepository.findById(3L)).thenReturn(Optional.of(delivery));
        AuthenticatedUser dave = new AuthenticatedUser(6L, "dave", Role.DRIVER);

        assertThatThrownBy(() -> deliveryService.updateStatus(3L, DeliveryStatus.DELIVERED, dave))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("ASSIGNED -> DELIVERED");
    }
}
