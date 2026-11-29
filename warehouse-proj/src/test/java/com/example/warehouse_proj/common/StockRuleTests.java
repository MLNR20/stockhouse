package com.example.warehouse_proj.common;

import org.springframework.context.ApplicationEventPublisher;
import com.example.warehouse_proj.stock.StockService;
import com.example.warehouse_proj.stock.StockMovementRepository;
import com.example.warehouse_proj.identity.AppUserRepository;
import com.example.warehouse_proj.analytics.AnalyticsDtos;
import com.example.warehouse_proj.analytics.OrderInventoryTrendService;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.category.CategoryRepository;
import com.example.warehouse_proj.customer.Customer;
import com.example.warehouse_proj.howsold.HowSold;
import com.example.warehouse_proj.howsold.HowSoldConversion;
import com.example.warehouse_proj.howsold.HowSoldConversionDtos;
import com.example.warehouse_proj.howsold.HowSoldConversionRepository;
import com.example.warehouse_proj.howsold.HowSoldConversionService;
import com.example.warehouse_proj.howsold.HowSoldDtos;
import com.example.warehouse_proj.howsold.HowSoldRepository;
import com.example.warehouse_proj.howsold.HowSoldService;
import com.example.warehouse_proj.howsold.UnitConversions;
import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.inventory.InventoryDtos;
import com.example.warehouse_proj.inventory.InventoryRepository;
import com.example.warehouse_proj.inventory.InventoryService;
import com.example.warehouse_proj.inventory.InventoryStatus;
import com.example.warehouse_proj.notification.NotificationService;
import com.example.warehouse_proj.order.CustomerOrder;
import com.example.warehouse_proj.order.OrderRepository;
import com.example.warehouse_proj.order.OrderStatus;
import com.example.warehouse_proj.orderdetail.OrderDetail;
import com.example.warehouse_proj.orderdetail.OrderDetailDtos;
import com.example.warehouse_proj.orderdetail.OrderDetailRepository;
import com.example.warehouse_proj.orderdetail.OrderDetailService;
import com.example.warehouse_proj.product.Product;
import com.example.warehouse_proj.product.ProductRepository;
import com.example.warehouse_proj.product.ProductService;
import com.example.warehouse_proj.reorder.Reorder;
import com.example.warehouse_proj.reorder.ReorderDtos;
import com.example.warehouse_proj.reorder.ReorderRepository;
import com.example.warehouse_proj.reorder.ReorderService;
import com.example.warehouse_proj.reorder.ReorderStatus;
import com.example.warehouse_proj.supplier.Supplier;
import com.example.warehouse_proj.supplier.SupplierProductRepository;
import com.example.warehouse_proj.supplier.SupplierRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Removed supplier links, deleted products, the unit hierarchy, rounding and the low-stock level. A mocked
 * repository answers "not found" for a deleted record and "no link" for a removed one.
 */
class StockRuleTests {

    private final AuditLogService audit = mock(AuditLogService.class);
    private final NotificationService notifications = mock(NotificationService.class);
    private final PaginationService pagination = new PaginationService();

    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderDetailRepository details = mock(OrderDetailRepository.class);
    private final InventoryRepository inventories = mock(InventoryRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final ReorderRepository reorders = mock(ReorderRepository.class);
    private final SupplierProductRepository supplierProducts = mock(SupplierProductRepository.class);
    private final HowSoldRepository howSolds = mock(HowSoldRepository.class);
    private final HowSoldConversionRepository conversions = mock(HowSoldConversionRepository.class);

    private final Product product = new Product("Wireless Mouse", BigDecimal.TEN);
    private final Supplier supplier = new Supplier("Acme", "555", "sales@example.com");

    private static void assertStatus(HttpStatus status, Executable action) {
        ResponseStatusException e = assertThrows(ResponseStatusException.class, action);
        assertEquals(status, e.getStatusCode());
    }

    // ---- a removed supplier-product link -----------------------------------------------

    private ReorderService reorderService() {
        return new ReorderService(reorders, mock(SupplierRepository.class), products, supplierProducts,
                stockService(), conversions, howSolds, audit, pagination, notifications);
    }

    private Reorder reorderWithoutALink(ReorderStatus status) {
        Reorder reorder = new Reorder(supplier, product, 5, null, status);
        when(reorders.findByIdAndActiveTrue(reorder.getId())).thenReturn(Optional.of(reorder));
        return reorder;
    }

    private ReorderDtos.Request reorderRequest(ReorderStatus status) {
        return new ReorderDtos.Request(supplier.getId(), product.getId(), 5, null, null, status);
    }

    @Test
    void anOrderedReorderCanBeReceivedAfterTheLinkWasRemoved() {
        Reorder reorder = reorderWithoutALink(ReorderStatus.ORDERED);

        ReorderDtos.Response saved =
                reorderService().update(reorder.getId(), reorderRequest(ReorderStatus.RECEIVED));

        assertEquals(ReorderStatus.RECEIVED, saved.status());
    }

    @Test
    void anOpenReorderCanBeCancelledAfterTheLinkWasRemoved() {
        Reorder reorder = reorderWithoutALink(ReorderStatus.DRAFT);

        ReorderDtos.Response saved =
                reorderService().update(reorder.getId(), reorderRequest(ReorderStatus.CANCELLED));

        assertEquals(ReorderStatus.CANCELLED, saved.status());
    }

    @Test
    void aDraftCannotBePlacedWithASupplierThatNoLongerSuppliesTheProduct() {
        Reorder reorder = reorderWithoutALink(ReorderStatus.DRAFT);

        assertStatus(HttpStatus.CONFLICT,
                () -> reorderService().update(reorder.getId(), reorderRequest(ReorderStatus.ORDERED)));
    }

    @Test
    void aReorderCannotBeMovedToAnUnlinkedProduct() {
        Reorder reorder = reorderWithoutALink(ReorderStatus.ORDERED);
        Product other = new Product("Keyboard", BigDecimal.TEN);
        when(products.findByIdAndActiveTrue(other.getId())).thenReturn(Optional.of(other));

        assertStatus(HttpStatus.CONFLICT, () -> reorderService().update(reorder.getId(),
                new ReorderDtos.Request(supplier.getId(), other.getId(), 5, null, null, ReorderStatus.ORDERED)));
    }

    // ---- a deleted product ---------------------------------------------------------------

    private Product deletedProduct() {
        product.setActive(false);
        return product;
    }

    private StockService stockService() {
        return new StockService(inventories, mock(StockMovementRepository.class), mock(AppUserRepository.class),
            mock(ApplicationEventPublisher.class));
    }

    private InventoryService inventoryService() {
        return new InventoryService(inventories, products, howSolds, audit, pagination, stockService());
    }

    private Inventory stock(Product of, int quantity, int minimum) {
        Inventory inventory = new Inventory(of, InventoryStatus.IN_STOCK);
        inventory.setBaseQuantity(quantity);
        inventory.setMinimumThreshold(minimum);
        when(inventories.findByIdAndActiveTrue(inventory.getId())).thenReturn(Optional.of(inventory));
        return inventory;
    }

    @Test
    void inventoryOfADeletedProductCanBeEdited() {
        Inventory inventory = stock(deletedProduct(), 10, 2);

        InventoryDtos.Response saved = inventoryService().update(inventory.getId(),
                new InventoryDtos.Request(product.getId(), 4, 0, null, true));

        assertEquals(4, saved.baseQuantity());
        assertEquals("Wireless Mouse", saved.productName());
        assertFalse(saved.productActive());
    }

    @Test
    void aDeletedProductCannotBeAddedToInventoryReordersOrOrders() {
        UUID deleted = deletedProduct().getId();
        CustomerOrder order = openOrder();
        when(orders.findByIdAndActiveTrue(order.getId())).thenReturn(Optional.of(order));
        SupplierRepository suppliers = mock(SupplierRepository.class);
        when(suppliers.findByIdAndActiveTrue(supplier.getId())).thenReturn(Optional.of(supplier));
        ReorderService reorderService = new ReorderService(reorders, suppliers, products, supplierProducts,
                stockService(), conversions, howSolds, audit, pagination, notifications);

        assertStatus(HttpStatus.NOT_FOUND, () -> inventoryService()
                .create(new InventoryDtos.Request(deleted, 1, 0, null, false)));
        assertStatus(HttpStatus.NOT_FOUND, () -> reorderService.create(reorderRequest(ReorderStatus.DRAFT)));
        assertStatus(HttpStatus.NOT_FOUND, () -> orderDetailService()
                .create(order.getId(), new OrderDetailDtos.Request(deleted, 1, null, null)));
    }

    private OrderDetailService orderDetailService() {
        return new OrderDetailService(details, orders, products, inventories, howSolds, conversions, audit,
                pagination);
    }

    private static CustomerOrder openOrder() {
        Customer customer = new Customer("Ava", "Johnson", "ava@example.com", "555", "12 Maple Street");
        return new CustomerOrder(customer, BigDecimal.TEN, LocalDate.now().plusDays(1), OrderStatus.PENDING);
    }

    @Test
    void anOrderItemOfADeletedProductCanBeEdited() {
        OrderDetail line = new OrderDetail(openOrder(), deletedProduct(), 1, BigDecimal.TEN);
        when(details.findByIdAndActiveTrue(line.getId())).thenReturn(Optional.of(line));

        OrderDetailDtos.Response saved = orderDetailService()
                .update(line.getId(), new OrderDetailDtos.Request(product.getId(), 4, BigDecimal.TEN, null));

        assertEquals(4, saved.quantity());
        assertFalse(saved.productActive());
    }

    @Test
    void deletingAProductKeepsItsUnitConversions() {
        HowSoldConversion conversion =
                new HowSoldConversion(new HowSold("Case", 3), new HowSold("Each", 5), BigDecimal.valueOf(12));
        conversion.setProduct(product);
        when(products.findByIdAndActiveTrue(product.getId())).thenReturn(Optional.of(product));
        when(conversions.findAllByProductIdAndActiveTrue(product.getId())).thenReturn(List.of(conversion));

        new ProductService(products, mock(CategoryRepository.class), supplierProducts, audit, pagination, reorders)
                .delete(product.getId());

        assertFalse(product.isActive());
        assertTrue(conversion.isActive());
    }

    private AnalyticsDtos.Trend trend() {
        return new OrderInventoryTrendService(inventories, details, reorders, conversions).trend(7, null);
    }

    @Test
    void theProjectionLeavesOutADeletedProductNobodyIsWaitingFor() {
        List<Inventory> all = List.of(
                stock(deletedProduct(), 100, 0), stock(new Product("Keyboard", BigDecimal.TEN), 7, 0));
        when(inventories.findAllByActiveTrue()).thenReturn(all);

        assertEquals(7, trend().stockNow());
    }

    @Test
    void theProjectionKeepsADeletedProductsStockWhileAnOpenOrderNeedsIt() {
        List<Inventory> all = List.of(stock(deletedProduct(), 100, 0));
        OrderDetail line = new OrderDetail(openOrder(), product, 30, BigDecimal.TEN);
        when(inventories.findAllByActiveTrue()).thenReturn(all);
        when(details.findAllByActiveTrue()).thenReturn(List.of(line));

        AnalyticsDtos.Trend trend = trend();

        assertEquals(100, trend.stockNow());
        assertEquals(30, trend.totalOrdered());
    }

    // ---- the unit hierarchy --------------------------------------------------------------

    private final HowSold pallet = unit("Pallet", 2);
    private final HowSold crate = unit("Case", 3);
    private final HowSold each = unit("Each", 5);

    private HowSold unit(String name, int level) {
        HowSold unit = new HowSold(name, level);
        when(howSolds.findByIdAndActiveTrue(unit.getId())).thenReturn(Optional.of(unit));
        return unit;
    }

    private HowSoldConversionService conversionService() {
        return new HowSoldConversionService(conversions, howSolds, products, audit, pagination);
    }

    private static HowSoldConversionDtos.Request conversion(HowSold from, HowSold to, UUID productId) {
        return new HowSoldConversionDtos.Request(from.getId(), to.getId(), BigDecimal.valueOf(12), productId);
    }

    @Test
    void aConversionGoesFromAHigherUnitToALowerOne() {
        assertEquals(each.getId(), conversionService().create(conversion(crate, each, null)).childHowSoldId());
    }

    @Test
    void aConversionCannotGoUpSoLoopsAreImpossible() {
        assertStatus(HttpStatus.CONFLICT, () -> conversionService().create(conversion(each, crate, null)));
    }

    @Test
    void unitsOnTheSameLevelCannotConvert() {
        HowSold box = unit("Box", 3);

        assertStatus(HttpStatus.CONFLICT, () -> conversionService().create(conversion(crate, box, null)));
    }

    @Test
    void aUnitHasOneConversionForAllProductsAndOnePerProduct() {
        HowSoldConversion general = new HowSoldConversion(crate, each, BigDecimal.valueOf(12));
        when(conversions.findAllByActiveTrue()).thenReturn(List.of(general));
        when(products.findByIdAndActiveTrue(product.getId())).thenReturn(Optional.of(product));

        assertStatus(HttpStatus.CONFLICT, () -> conversionService().create(conversion(crate, each, null)));
        assertEquals(product.getId(),
                conversionService().create(conversion(crate, each, product.getId())).productId());
    }

    @Test
    void aLevelChangeThatWouldBreakAConversionIsRefused() {
        HowSoldConversion down = new HowSoldConversion(pallet, crate, BigDecimal.valueOf(40));
        when(conversions.findAllByActiveTrue()).thenReturn(List.of(down));
        HowSoldService service = new HowSoldService(howSolds, conversions, audit, pagination);

        assertStatus(HttpStatus.CONFLICT,
                () -> service.update(crate.getId(), new HowSoldDtos.Request("Case", 1)));
        assertEquals(3, crate.getLevel());
        assertEquals(4, service.update(crate.getId(), new HowSoldDtos.Request("Case", 4)).level());
    }

    // ---- rounding and the low-stock level ------------------------------------------------

    @Test
    void anOrderRoundsUpAndADeliveryCountsOnlyWholeBaseUnits() {
        UnitConversions.Resolved half = new UnitConversions.Resolved(new BigDecimal("0.5"), each);

        assertEquals(3, half.needed(5));
        assertEquals(2, half.supplied(5));
    }

    @Test
    void stockAtTheMinimumCountsAsLow() {
        Inventory atMinimum = stock(product, 20, 20);
        Inventory above = stock(product, 21, 20);

        assertTrue(inventoryService().get(atMinimum.getId()).belowMinimum());
        assertFalse(inventoryService().get(above.getId()).belowMinimum());
    }
}
