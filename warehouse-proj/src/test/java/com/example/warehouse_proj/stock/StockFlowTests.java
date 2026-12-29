package com.example.warehouse_proj.stock;

import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.customer.Customer;
import com.example.warehouse_proj.employee.WarehouseEmployeeRepository;
import com.example.warehouse_proj.howsold.HowSold;
import com.example.warehouse_proj.howsold.HowSoldConversion;
import com.example.warehouse_proj.howsold.HowSoldConversionRepository;
import com.example.warehouse_proj.howsold.HowSoldRepository;
import com.example.warehouse_proj.identity.AppUserRepository;
import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.inventory.InventoryRepository;
import com.example.warehouse_proj.inventory.InventoryStatus;
import com.example.warehouse_proj.notification.NotificationService;
import com.example.warehouse_proj.notification.NotificationType;
import com.example.warehouse_proj.order.CustomerOrder;
import com.example.warehouse_proj.order.OrderFulfilment;
import com.example.warehouse_proj.order.OrderRepository;
import com.example.warehouse_proj.order.OrderStatus;
import com.example.warehouse_proj.order.StockState;
import com.example.warehouse_proj.orderdetail.OrderDetail;
import com.example.warehouse_proj.orderdetail.OrderDetailRepository;
import com.example.warehouse_proj.product.Product;
import com.example.warehouse_proj.product.ProductRepository;
import com.example.warehouse_proj.reorder.Reorder;
import com.example.warehouse_proj.reorder.ReorderDtos;
import com.example.warehouse_proj.reorder.ReorderRepository;
import com.example.warehouse_proj.reorder.ReorderService;
import com.example.warehouse_proj.reorder.ReorderStatus;
import com.example.warehouse_proj.shipment.ShipmentDtos;
import com.example.warehouse_proj.shipment.ShipmentRepository;
import com.example.warehouse_proj.shipment.ShipmentService;
import com.example.warehouse_proj.shipment.ShipmentStatus;
import com.example.warehouse_proj.stockledger.StockLedger;
import com.example.warehouse_proj.stockledger.StockLedgerRepository;
import com.example.warehouse_proj.supplier.Supplier;
import com.example.warehouse_proj.supplier.SupplierProductRepository;
import com.example.warehouse_proj.supplier.SupplierRepository;
import com.example.warehouse_proj.truck.Truck;
import com.example.warehouse_proj.truck.TruckRepository;
import com.example.warehouse_proj.truck.TruckStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Stock moving with orders, shipments and reorders; the level it reaches; and who is told. */
class StockFlowTests {

    private final InventoryRepository inventories = mock(InventoryRepository.class);
    private final StockMovementRepository movements = mock(StockMovementRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderDetailRepository details = mock(OrderDetailRepository.class);
    private final HowSoldConversionRepository conversions = mock(HowSoldConversionRepository.class);

    private final StockLedgerRepository ledger = mock(StockLedgerRepository.class);

    private final StockService stock =
            new StockService(inventories, movements, mock(AppUserRepository.class), events);
    private final OrderFulfilment fulfilment =
            new OrderFulfilment(orders, details, conversions, stock, notifications, ledger);

    private final Product mouse = new Product("Mouse", BigDecimal.TEN);
    private final Product keyboard = new Product("Keyboard", BigDecimal.TEN);

    private Inventory record(Product product, int available, int minimum) {
        Inventory inventory = new Inventory(product, InventoryStatus.IN_STOCK);
        inventory.setMinimumThreshold(minimum);
        inventory.setBaseQuantity(available);
        inventory.refreshStatus(false);
        when(inventories.lockByProductId(product.getId())).thenReturn(Optional.of(inventory));
        return inventory;
    }

    private static CustomerOrder order(OrderStatus status) {
        Customer customer = new Customer("Ava", "Johnson", "ava@example.com", "555", "12 Maple Street");
        return new CustomerOrder(customer, BigDecimal.TEN, LocalDate.now(), status);
    }

    private List<OrderDetail> lines(CustomerOrder order, OrderDetail... lines) {
        List<OrderDetail> list = new ArrayList<>(Arrays.asList(lines));
        when(details.findAllByCustomerOrderIdAndActiveTrue(order.getId())).thenReturn(list);
        return list;
    }

    private static OrderDetail line(CustomerOrder order, Product product, int quantity) {
        return new OrderDetail(order, product, quantity, BigDecimal.TEN);
    }

    private static void assertConflict(String contains, Executable action) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, action);
        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertTrue(e.getReason().contains(contains), e.getReason());
    }

    // ---- orders ------------------------------------------------------------------------

    @Test
    void shippingTakesStockOnceAndCancellingAddsItBack() {
        Inventory inventory = record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        OrderDetail line = line(order, mouse, 5);
        lines(order, line);

        fulfilment.move(order, OrderStatus.SHIPPED);
        fulfilment.move(order, OrderStatus.SHIPPED); // saving again changes nothing

        assertEquals(25, inventory.getBaseQuantity());
        assertEquals(5, line.getStockTaken());
        assertEquals(StockState.TAKEN, order.getStockState());

        fulfilment.move(order, OrderStatus.CANCELLED);

        assertEquals(30, inventory.getBaseQuantity());
        assertNull(line.getStockTaken());
        verify(movements, times(2)).save(any());
    }

    @Test
    void cancellingAnOrderThatNeverShippedMovesNothing() {
        Inventory inventory = record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5));

        fulfilment.move(order, OrderStatus.CANCELLED);

        assertEquals(30, inventory.getBaseQuantity());
        verify(movements, never()).save(any());
    }

    @Test
    void aReturnedOrderIsHeldThenResentOrReleased() {
        Inventory inventory = record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5));
        fulfilment.move(order, OrderStatus.SHIPPED);

        fulfilment.move(order, OrderStatus.RETURNED);
        assertEquals(25, inventory.getBaseQuantity(), "held goods are not available");
        assertEquals(5, inventory.getHeldQuantity());
        assertEquals(StockState.ON_HOLD, order.getStockState());

        fulfilment.move(order, OrderStatus.SHIPPED); // resent
        assertEquals(25, inventory.getBaseQuantity(), "resending takes the held goods, not more stock");
        assertEquals(0, inventory.getHeldQuantity());

        fulfilment.move(order, OrderStatus.DELIVERED);
        fulfilment.move(order, OrderStatus.RETURNED);
        fulfilment.move(order, OrderStatus.CANCELLED); // released
        assertEquals(30, inventory.getBaseQuantity());
        assertEquals(0, inventory.getHeldQuantity());
        assertEquals(StockState.NOT_TAKEN, order.getStockState());
    }

    @Test
    void shippingIsAllOrNothingAndNamesEverythingShort() {
        Inventory mice = record(mouse, 30, 5);
        record(keyboard, 2, 0);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5), line(order, keyboard, 3));

        assertConflict("Keyboard needs 3 but has 2", () -> fulfilment.move(order, OrderStatus.SHIPPED));

        assertEquals(30, mice.getBaseQuantity());
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        verify(movements, never()).save(any());
    }

    @Test
    void unitsAreConvertedAndTheAmountTakenIsWhatComesBack() {
        Inventory inventory = record(mouse, 100, 0);
        HowSold crate = new HowSold("Case", 3);
        HowSold each = new HowSold("Each", 5);
        when(conversions.findAllByActiveTrue())
                .thenReturn(List.of(new HowSoldConversion(crate, each, BigDecimal.valueOf(12))));
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        OrderDetail line = line(order, mouse, 2);
        line.setHowSold(crate);
        lines(order, line);

        fulfilment.move(order, OrderStatus.SHIPPED);
        assertEquals(76, inventory.getBaseQuantity());

        when(conversions.findAllByActiveTrue()).thenReturn(List.of()); // the conversion changes later
        fulfilment.move(order, OrderStatus.CANCELLED);
        assertEquals(100, inventory.getBaseQuantity());
    }

    @Test
    void ordersShippedBeforeStockWasTrackedMoveNothing() {
        Inventory inventory = record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.SHIPPED);
        lines(order, line(order, mouse, 5));

        fulfilment.move(order, OrderStatus.RETURNED);
        fulfilment.move(order, OrderStatus.SHIPPED);
        fulfilment.move(order, OrderStatus.CANCELLED);

        assertEquals(30, inventory.getBaseQuantity());
        assertEquals(0, inventory.getHeldQuantity());
    }

    @Test
    void statusesOnlyChangeTheAllowedWay() {
        assertConflict("cannot become pending",
                () -> fulfilment.move(order(OrderStatus.DELIVERED), OrderStatus.PENDING));
        assertConflict("cannot become shipped",
                () -> fulfilment.move(order(OrderStatus.PENDING), OrderStatus.SHIPPED));
        assertConflict("cannot become confirmed",
                () -> fulfilment.move(order(OrderStatus.CANCELLED), OrderStatus.CONFIRMED));
        assertConflict("cannot become returned",
                () -> fulfilment.move(order(OrderStatus.CONFIRMED), OrderStatus.RETURNED));
    }

    @Test
    void anOrderWithoutItemsCannotShip() {
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order);

        assertConflict("Add items", () -> fulfilment.move(order, OrderStatus.SHIPPED));
    }

    // ---- shipments ---------------------------------------------------------------------

    private ShipmentService shipmentService(CustomerOrder order, Truck truck) {
        TruckRepository trucks = mock(TruckRepository.class);
        when(orders.findByIdAndActiveTrue(order.getId())).thenReturn(Optional.of(order));
        when(trucks.findByIdAndActiveTrue(truck.getId())).thenReturn(Optional.of(truck));
        return new ShipmentService(mock(ShipmentRepository.class), orders, trucks,
                mock(WarehouseEmployeeRepository.class), mock(AuditLogService.class), new PaginationService(),
                fulfilment);
    }

    private void sendOut(CustomerOrder order) {
        Truck truck = new Truck("ABC-1", "Van", BigDecimal.valueOf(1000), TruckStatus.AVAILABLE);
        shipmentService(order, truck).create(new ShipmentDtos.Request(
                order.getId(), truck.getId(), null, LocalDate.now(), ShipmentStatus.IN_TRANSIT));
    }

    @Test
    void aShipmentOnTheRoadShipsAConfirmedOrderOnce() {
        Inventory inventory = record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5));

        sendOut(order);
        sendOut(order); // a second truck takes nothing more

        assertEquals(OrderStatus.SHIPPED, order.getStatus());
        assertEquals(25, inventory.getBaseQuantity());
    }

    @Test
    void aShipmentResendsAReturnedOrderButNeverSendsAPendingOne() {
        Inventory inventory = record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5));
        fulfilment.move(order, OrderStatus.SHIPPED);
        fulfilment.move(order, OrderStatus.RETURNED);

        sendOut(order);

        assertEquals(OrderStatus.SHIPPED, order.getStatus());
        assertEquals(0, inventory.getHeldQuantity());
        assertConflict("Confirm the order", () -> sendOut(order(OrderStatus.PENDING)));
    }

    // ---- stock ledger ----------------------------------------------------------------

    /** Keeps what is saved, so the entries can be read back by order. */
    private List<StockLedger> ledgerEntries(CustomerOrder order) {
        List<StockLedger> entries = new ArrayList<>();
        when(ledger.save(any(StockLedger.class))).thenAnswer(call -> {
            entries.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(ledger.findAllByOrderId(order.getId())).thenReturn(entries);
        return entries;
    }

    @Test
    void shippingEntersEachLineInTheLedger() {
        record(mouse, 30, 5);
        record(keyboard, 10, 2);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5), line(order, keyboard, 3));
        List<StockLedger> entries = ledgerEntries(order);

        fulfilment.move(order, OrderStatus.SHIPPED);

        assertEquals(2, entries.size());
        StockLedger sold = entries.stream().filter(e -> e.getProduct() == mouse).findFirst().orElseThrow();
        assertEquals(order.getId(), sold.getOrderId());
        assertEquals(OrderStatus.SHIPPED, sold.getStatus());
        assertEquals(0, BigDecimal.valueOf(50).compareTo(sold.getAmount()), "5 at 10 each");
        assertEquals(5, sold.getUnitsSold());
        assertEquals(5, sold.getUnitsShipped());
        assertEquals(25, sold.getRemainingUnits());
    }

    @Test
    void theLedgerStatusFollowsTheOrderWithoutASecondEntry() {
        record(mouse, 30, 5);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 5));
        List<StockLedger> entries = ledgerEntries(order);

        fulfilment.move(order, OrderStatus.SHIPPED);
        fulfilment.move(order, OrderStatus.RETURNED);
        assertEquals(OrderStatus.RETURNED, entries.get(0).getStatus());
        fulfilment.move(order, OrderStatus.SHIPPED); // resent
        fulfilment.move(order, OrderStatus.DELIVERED);

        assertEquals(1, entries.size());
        assertEquals(OrderStatus.DELIVERED, entries.get(0).getStatus());
    }

    @Test
    void aRefusedShipmentEntersNothing() {
        record(mouse, 2, 0);
        CustomerOrder order = order(OrderStatus.CONFIRMED);
        lines(order, line(order, mouse, 3));

        assertConflict("Not enough stock", () -> fulfilment.move(order, OrderStatus.SHIPPED));

        verify(ledger, never()).save(any());
    }

    // ---- reorders ----------------------------------------------------------------------

    private ReorderDtos.Response receive(Reorder reorder) {
        ReorderRepository reorders = mock(ReorderRepository.class);
        when(reorders.findByIdAndActiveTrue(reorder.getId())).thenReturn(Optional.of(reorder));
        ReorderService service = new ReorderService(reorders, mock(SupplierRepository.class),
                mock(ProductRepository.class), mock(SupplierProductRepository.class), stock, conversions,
                mock(HowSoldRepository.class), mock(AuditLogService.class), new PaginationService(), notifications);
        return service.update(reorder.getId(), new ReorderDtos.Request(reorder.getSupplier().getId(),
                reorder.getProduct().getId(), reorder.getQuantity(),
                reorder.getHowSold() == null ? null : reorder.getHowSold().getId(), null, ReorderStatus.RECEIVED));
    }

    private Reorder reorderOf(int quantity, ReorderStatus status) {
        Supplier supplier = new Supplier("Acme", "555", "sales@example.com");
        return new Reorder(supplier, mouse, quantity, null, status);
    }

    @Test
    void receivingAtZeroAddsTheStockAndTheLevelFollowsTheQuantity() {
        Inventory inventory = record(mouse, 0, 20);
        assertEquals(InventoryStatus.DANGER, inventory.getStatus());

        receive(reorderOf(5, ReorderStatus.ORDERED));
        assertEquals(5, inventory.getBaseQuantity());
        assertEquals(InventoryStatus.DANGER, inventory.getStatus(), "5 of a minimum of 20 is still danger");

        receive(reorderOf(100, ReorderStatus.ORDERED));
        assertEquals(105, inventory.getBaseQuantity());
        assertEquals(InventoryStatus.IN_STOCK, inventory.getStatus());
    }

    @Test
    void receivingCasesAddsBaseUnits() {
        Inventory inventory = record(mouse, 1, 0);
        HowSold crate = new HowSold("Case", 3);
        when(conversions.findAllByActiveTrue()).thenReturn(
                List.of(new HowSoldConversion(crate, new HowSold("Each", 5), BigDecimal.valueOf(12))));
        Reorder reorder = reorderOf(3, ReorderStatus.ORDERED);
        reorder.setHowSold(crate);

        receive(reorder);

        assertEquals(37, inventory.getBaseQuantity());
    }

    @Test
    void aProductWithoutARecordGetsOneWhenItArrives() {
        receive(reorderOf(8, ReorderStatus.ORDERED));

        ArgumentCaptor<Inventory> started = ArgumentCaptor.forClass(Inventory.class);
        verify(inventories).save(started.capture());
        assertEquals(8, started.getValue().getBaseQuantity());
    }

    @Test
    void aDraftCannotBeReceivedAndAReorderIsReceivedOnlyOnce() {
        Inventory inventory = record(mouse, 0, 0);

        assertConflict("ordered before receiving", () -> receive(reorderOf(5, ReorderStatus.DRAFT)));
        Reorder reorder = reorderOf(5, ReorderStatus.ORDERED);
        receive(reorder);
        assertConflict("can no longer be changed", () -> receive(reorder));

        assertEquals(5, inventory.getBaseQuantity());
    }

    // ---- levels and who is told --------------------------------------------------------

    @Test
    void theLevelDependsOnTheMinimum() {
        assertEquals(InventoryStatus.DANGER, InventoryStatus.of(0, 20));
        assertEquals(InventoryStatus.DANGER, InventoryStatus.of(10, 20));
        assertEquals(InventoryStatus.WARNING, InventoryStatus.of(11, 20));
        assertEquals(InventoryStatus.WARNING, InventoryStatus.of(20, 20));
        assertEquals(InventoryStatus.IN_STOCK, InventoryStatus.of(21, 20));
        assertEquals(InventoryStatus.DANGER, InventoryStatus.of(0, 0));
        assertEquals(InventoryStatus.IN_STOCK, InventoryStatus.of(1, 0));
    }

    @Test
    void aDiscontinuedRecordStaysDiscontinuedWhenStockMoves() {
        Inventory inventory = record(mouse, 5, 0);
        inventory.refreshStatus(true);

        stock.add(mouse, 10, MovementType.REORDER_RECEIVED, StockSource.HAND);

        assertEquals(InventoryStatus.DISCONTINUED, inventory.getStatus());
    }

    @Test
    void peopleAreAlertedOnlyWhenTheLevelDrops() {
        SimpMessagingTemplate messaging = mock(SimpMessagingTemplate.class);
        StockLevelListener listener = new StockLevelListener(notifications, messaging);
        Inventory inventory = record(mouse, 30, 20);
        UUID watcher = UUID.randomUUID();
        when(notifications.usersWith("inventory:view")).thenReturn(List.of(watcher));

        StockChanged stillFine = StockChanged.of(inventory, InventoryStatus.IN_STOCK);
        inventory.setBaseQuantity(15);
        inventory.refreshStatus(false);
        StockChanged dropped = StockChanged.of(inventory, InventoryStatus.IN_STOCK);
        StockChanged recovering = StockChanged.of(inventory, InventoryStatus.DANGER);

        listener.alertWhenStockRunsLow(stillFine);
        listener.alertWhenStockRunsLow(recovering);
        listener.alertWhenStockRunsLow(dropped);
        listener.pushToOpenScreens(dropped);

        verify(notifications, times(1)).notifyUsersWith(eq("inventory:view"), eq(NotificationType.STOCK_WARNING),
                any(), eq("Mouse is down to 15 (minimum 20)"), any(), eq(inventory.getId()));
        verify(messaging).convertAndSendToUser(watcher.toString(), "/queue/inventory", dropped);
    }
}
