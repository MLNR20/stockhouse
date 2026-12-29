package com.example.warehouse_proj.order;

import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.customer.Customer;
import com.example.warehouse_proj.customer.CustomerRepository;
import com.example.warehouse_proj.howsold.HowSold;
import com.example.warehouse_proj.howsold.HowSoldConversion;
import com.example.warehouse_proj.howsold.HowSoldConversionRepository;
import com.example.warehouse_proj.howsold.HowSoldRepository;
import com.example.warehouse_proj.identity.AppUserRepository;
import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.inventory.InventoryRepository;
import com.example.warehouse_proj.inventory.InventoryStatus;
import com.example.warehouse_proj.notification.NotificationService;
import com.example.warehouse_proj.orderdetail.OrderDetail;
import com.example.warehouse_proj.orderdetail.OrderDetailDtos;
import com.example.warehouse_proj.orderdetail.OrderDetailRepository;
import com.example.warehouse_proj.orderdetail.OrderDetailService;
import com.example.warehouse_proj.product.Product;
import com.example.warehouse_proj.product.ProductRepository;
import com.example.warehouse_proj.shipment.ShipmentRepository;
import com.example.warehouse_proj.stock.StockMovementRepository;
import com.example.warehouse_proj.stock.StockService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A line's unit must convert to the stock's unit, and a shipped or closed order is read-only. */
class OrderRuleTests {

    private static final LocalDate DUE = LocalDate.of(2027, 1, 15);

    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderDetailRepository details = mock(OrderDetailRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final InventoryRepository inventories = mock(InventoryRepository.class);
    private final HowSoldRepository howSolds = mock(HowSoldRepository.class);
    private final HowSoldConversionRepository conversions = mock(HowSoldConversionRepository.class);
    private final CustomerRepository customers = mock(CustomerRepository.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final AuditLogService audit = mock(AuditLogService.class);

    private final OrderFulfilment fulfilment = new OrderFulfilment(orders, details, conversions,
            new StockService(inventories, mock(StockMovementRepository.class), mock(AppUserRepository.class),
                    mock(ApplicationEventPublisher.class)),
            notifications, mock(com.example.warehouse_proj.stockledger.StockLedgerRepository.class));
    private final OrderService orderService = new OrderService(orders, customers, audit, new PaginationService(),
            notifications, mock(ShipmentRepository.class), details, fulfilment);
    private final OrderDetailService lineService = new OrderDetailService(details, orders, products, inventories,
            howSolds, conversions, audit, new PaginationService());

    private final Product mouse = new Product("Mouse", BigDecimal.TEN);
    private final HowSold each = unit("Each", 5);
    private final HowSold crate = unit("Case", 3);

    private HowSold unit(String name, int level) {
        HowSold unit = new HowSold(name, level);
        when(howSolds.findByIdAndActiveTrue(unit.getId())).thenReturn(Optional.of(unit));
        return unit;
    }

    private CustomerOrder order(OrderStatus status) {
        Customer customer = new Customer("Ava", "Johnson", "ava@example.com", "555", "12 Maple Street");
        CustomerOrder order = new CustomerOrder(customer, BigDecimal.TEN, DUE, status);
        when(orders.findByIdAndActiveTrue(order.getId())).thenReturn(Optional.of(order));
        return order;
    }

    /** The mouse, with 100 in stock counted in the given unit. */
    private Inventory stockCountedIn(HowSold unit) {
        Inventory inventory = new Inventory(mouse, InventoryStatus.IN_STOCK);
        inventory.setBaseQuantity(100);
        inventory.setHowSold(unit);
        when(products.findByIdAndActiveTrue(mouse.getId())).thenReturn(Optional.of(mouse));
        when(inventories.findAllByProductIdAndActiveTrue(mouse.getId())).thenReturn(List.of(inventory));
        when(inventories.lockByProductId(mouse.getId())).thenReturn(Optional.of(inventory));
        return inventory;
    }

    private void aCaseIsTwelveEach() {
        when(conversions.findAllByActiveTrue())
                .thenReturn(List.of(new HowSoldConversion(crate, each, BigDecimal.valueOf(12))));
    }

    private void addLine(CustomerOrder order, HowSold unit) {
        lineService.create(order.getId(), new OrderDetailDtos.Request(
                mouse.getId(), 2, BigDecimal.TEN, unit == null ? null : unit.getId()));
    }

    private static void assertConflict(String contains, Executable action) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains(contains), e.getReason());
    }

    // ---- units -------------------------------------------------------------------------

    @Test
    void aUnitWithNoConversionToTheStockUnitIsRefused() {
        stockCountedIn(each);

        assertConflict("counted in Each, and Case has no conversion", () -> addLine(order(OrderStatus.PENDING), crate));

        verify(details, never()).save(any());
    }

    @Test
    void unitsThatConvertToTheStockUnitAreAccepted() {
        stockCountedIn(each);
        aCaseIsTwelveEach();

        assertDoesNotThrow(() -> addLine(order(OrderStatus.PENDING), crate));
        assertDoesNotThrow(() -> addLine(order(OrderStatus.PENDING), each));
        assertDoesNotThrow(() -> addLine(order(OrderStatus.PENDING), null));
    }

    @Test
    void stockCountedInCasesTakesEachWhenTheyConvertToTheSameUnit() {
        stockCountedIn(crate);
        aCaseIsTwelveEach();

        assertDoesNotThrow(() -> addLine(order(OrderStatus.PENDING), each));
    }

    @Test
    void stockWithNoUnitAcceptsAnyUnit() {
        stockCountedIn(null);

        assertDoesNotThrow(() -> addLine(order(OrderStatus.PENDING), crate));
    }

    @Test
    void shippingRefusesALineWhoseConversionHasSinceGone() {
        Inventory inventory = stockCountedIn(each);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        OrderDetail line = new OrderDetail(order, mouse, 2, BigDecimal.TEN);
        line.setHowSold(crate);
        when(details.findAllByCustomerOrderIdAndActiveTrue(order.getId())).thenReturn(List.of(line));

        assertConflict("Cannot ship", () -> fulfilment.move(order, OrderStatus.SHIPPED));

        assertEquals(100, inventory.getBaseQuantity());
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
    }

    // ---- prices ------------------------------------------------------------------------

    /** The mouse lists at 10 for one Each. */
    @Test
    void theListPriceFollowsTheUnit() {
        stockCountedIn(each);
        aCaseIsTwelveEach();
        when(products.findById(mouse.getId())).thenReturn(Optional.of(mouse));
        when(howSolds.findById(crate.getId())).thenReturn(Optional.of(crate));
        when(howSolds.findById(each.getId())).thenReturn(Optional.of(each));

        assertEquals(new BigDecimal("120.00"), lineService.price(mouse.getId(), crate.getId()).price());
        assertEquals(new BigDecimal("10.00"), lineService.price(mouse.getId(), each.getId()).price());
    }

    @Test
    void withNoUnitChosenThePriceIsForTheProductsUsualOne() {
        stockCountedIn(crate);
        aCaseIsTwelveEach();
        when(products.findById(mouse.getId())).thenReturn(Optional.of(mouse));

        assertEquals(new BigDecimal("120.00"), lineService.price(mouse.getId(), null).price());
    }

    @Test
    void aLineSentWithoutAPriceTakesItsUnitsListPriceAndAGivenPriceIsKept() {
        stockCountedIn(each);
        aCaseIsTwelveEach();

        OrderDetailDtos.Response listed = lineService.create(order(OrderStatus.PENDING).getId(),
                new OrderDetailDtos.Request(mouse.getId(), 2, null, crate.getId()));
        OrderDetailDtos.Response agreed = lineService.create(order(OrderStatus.PENDING).getId(),
                new OrderDetailDtos.Request(mouse.getId(), 2, new BigDecimal("99.00"), crate.getId()));

        assertEquals(new BigDecimal("120.00"), listed.salesPrice());
        assertEquals(new BigDecimal("99.00"), agreed.salesPrice());
        assertEquals(new BigDecimal("120.00"), agreed.basePrice());
    }

    // ---- read-only orders --------------------------------------------------------------

    private static OrderDtos.Request unchanged(CustomerOrder o, OrderStatus next) {
        return new OrderDtos.Request(o.getCustomer().getId(), o.getTotalPrice(), o.getTargetDeliveryDate(), next);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"SHIPPED", "DELIVERED", "RETURNED", "CANCELLED"})
    void aShippedOrClosedOrderCannotBeChangedOrDeleted(OrderStatus status) {
        CustomerOrder order = order(status);
        UUID customer = order.getCustomer().getId();

        assertConflict("can no longer be changed", () -> orderService.update(order.getId(),
                new OrderDtos.Request(UUID.randomUUID(), BigDecimal.TEN, DUE, null)));
        assertConflict("can no longer be changed", () -> orderService.update(order.getId(),
                new OrderDtos.Request(customer, BigDecimal.ONE, DUE, null)));
        assertConflict("can no longer be changed", () -> orderService.update(order.getId(),
                new OrderDtos.Request(customer, BigDecimal.TEN, DUE.plusDays(1), null)));
        assertConflict("cannot be deleted", () -> orderService.delete(order.getId()));

        assertEquals(BigDecimal.TEN, order.getTotalPrice());
        assertEquals(DUE, order.getTargetDeliveryDate());
        assertTrue(order.isActive());
    }

    @Test
    void aShippedOrderStillMovesOnWhenItsDetailsComeBackAsTheyWere() {
        CustomerOrder order = order(OrderStatus.SHIPPED);

        // The same amount written with two decimals, as the client sends it, is not a change.
        orderService.update(order.getId(), new OrderDtos.Request(
                order.getCustomer().getId(), new BigDecimal("10.00"), DUE, OrderStatus.DELIVERED));

        assertEquals(OrderStatus.DELIVERED, order.getStatus());
    }

    @Test
    void aPendingOrderCanStillBeChangedAndDeleted() {
        CustomerOrder order = order(OrderStatus.PENDING);

        orderService.update(order.getId(), new OrderDtos.Request(
                order.getCustomer().getId(), BigDecimal.ONE, DUE.plusDays(1), null));
        assertEquals(BigDecimal.ONE, order.getTotalPrice());

        orderService.delete(order.getId());
        assertFalse(order.isActive());
    }

    @Test
    void unchangedDetailsAreAcceptedOnACancelledOrder() {
        CustomerOrder order = order(OrderStatus.CANCELLED);

        assertDoesNotThrow(() -> orderService.update(order.getId(), unchanged(order, null)));
    }
}
