package com.fooddelivery.order.service;

import com.fooddelivery.order.client.CustomerClient;
import com.fooddelivery.order.client.CustomerDto;
import com.fooddelivery.order.client.MenuItemDto;
import com.fooddelivery.order.client.RestaurantClient;
import com.fooddelivery.order.client.RestaurantDto;
import com.fooddelivery.order.dto.OrderItemRequest;
import com.fooddelivery.order.dto.OrderResponse;
import com.fooddelivery.order.dto.PlaceOrderRequest;
import com.fooddelivery.order.event.DeliveryStatusUpdatedEvent;
import com.fooddelivery.order.event.OrderPlacedEvent;
import com.fooddelivery.order.exception.BadRequestException;
import com.fooddelivery.order.model.Order;
import com.fooddelivery.order.model.OrderStatus;
import com.fooddelivery.order.model.Role;
import com.fooddelivery.order.repository.OrderRepository;
import com.fooddelivery.order.security.AuthenticatedUser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Plain unit tests: the Feign clients and the repository are mocks, no database or other service needed. */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    private static final AuthenticatedUser ALICE = new AuthenticatedUser(2L, "alice", Role.CUSTOMER);

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private CustomerClient customerClient;
    @Mock
    private RestaurantClient restaurantClient;
    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private OrderService orderService;

    private void givenAliceExistsInCustomerService() {
        when(customerClient.getCustomer(2L))
                .thenReturn(new CustomerDto(2L, "Alice", "Mensah", "12 Oxford Street, Osu"));
    }

    @Test
    void placeOrder_usesPricesFromRestaurantService_andCopiesNames() {
        givenAliceExistsInCustomerService();
        when(restaurantClient.getRestaurant(1L))
                .thenReturn(new RestaurantDto(1L, "Mama's Trattoria", "45 Cantonments Road", "Accra", true, 4L));
        when(restaurantClient.getMenu(1L)).thenReturn(List.of(
                new MenuItemDto(10L, "Margherita Pizza", new BigDecimal("65.00"), true),
                new MenuItemDto(11L, "Tiramisu", new BigDecimal("38.00"), true)));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PlaceOrderRequest request = new PlaceOrderRequest(1L,
                List.of(new OrderItemRequest(10L, 2), new OrderItemRequest(11L, 1)), null, null);

        OrderResponse response = orderService.placeOrder(request, ALICE);

        assertThat(response.totalAmount()).isEqualByComparingTo("168.00"); // 2 x 65 + 38
        assertThat(response.status()).isEqualTo(OrderStatus.PLACED);
        assertThat(response.customerName()).isEqualTo("Alice Mensah");
        assertThat(response.restaurantName()).isEqualTo("Mama's Trattoria");
        assertThat(response.restaurantOwnerId()).isEqualTo(4L);
        assertThat(response.deliveryAddress()).isEqualTo("12 Oxford Street, Osu"); // saved profile address
        assertThat(response.pickupAddress()).isEqualTo("45 Cantonments Road, Accra");
        verify(eventPublisher).publishEvent(any(OrderPlacedEvent.class));
    }

    @Test
    void placeOrder_rejectsUnavailableMenuItem() {
        givenAliceExistsInCustomerService();
        when(restaurantClient.getRestaurant(1L))
                .thenReturn(new RestaurantDto(1L, "Mama's Trattoria", "45 Cantonments Road", "Accra", true, 4L));
        when(restaurantClient.getMenu(1L)).thenReturn(List.of(
                new MenuItemDto(13L, "Truffle Risotto", new BigDecimal("110.00"), false)));

        PlaceOrderRequest request = new PlaceOrderRequest(1L, List.of(new OrderItemRequest(13L, 1)), null, null);

        assertThatThrownBy(() -> orderService.placeOrder(request, ALICE))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("unavailable");
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void placeOrder_rejectsItemFromAnotherRestaurant() {
        givenAliceExistsInCustomerService();
        when(restaurantClient.getRestaurant(1L))
                .thenReturn(new RestaurantDto(1L, "Mama's Trattoria", "45 Cantonments Road", "Accra", true, 4L));
        when(restaurantClient.getMenu(1L)).thenReturn(List.of(
                new MenuItemDto(10L, "Margherita Pizza", new BigDecimal("65.00"), true)));

        PlaceOrderRequest request = new PlaceOrderRequest(1L, List.of(new OrderItemRequest(99L, 1)), null, null);

        assertThatThrownBy(() -> orderService.placeOrder(request, ALICE))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("does not belong to restaurant 1");
    }

    @Test
    void placeOrder_rejectsInactiveRestaurant() {
        givenAliceExistsInCustomerService();
        when(restaurantClient.getRestaurant(1L))
                .thenReturn(new RestaurantDto(1L, "Closed Place", "1 Road", "Accra", false, 4L));

        PlaceOrderRequest request = new PlaceOrderRequest(1L, List.of(new OrderItemRequest(10L, 1)), null, null);

        assertThatThrownBy(() -> orderService.placeOrder(request, ALICE))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("not accepting orders");
    }

    @Test
    void cancel_isRefusedOnceTheOrderIsOutForDelivery() {
        Order order = Order.builder().id(5L).customerId(2L).status(OrderStatus.OUT_FOR_DELIVERY).build();
        when(orderRepository.findById(5L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.cancel(5L, ALICE))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("can no longer be cancelled");
    }

    @Test
    void deliveryPickedUp_movesOrderToOutForDelivery() {
        Order order = Order.builder().id(5L).customerId(2L).status(OrderStatus.READY_FOR_PICKUP).build();
        when(orderRepository.findById(5L)).thenReturn(Optional.of(order));

        orderService.applyDeliveryStatusUpdate(new DeliveryStatusUpdatedEvent(9L, 5L, 6L, "PICKED_UP"));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.OUT_FOR_DELIVERY);
        assertThat(order.getDeliveryId()).isEqualTo(9L);
        assertThat(order.getDriverId()).isEqualTo(6L);
    }
}
