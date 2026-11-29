package com.example.warehouse_proj.common;

import org.springframework.context.ApplicationEventPublisher;
import com.example.warehouse_proj.stock.StockService;
import com.example.warehouse_proj.stock.StockMovementRepository;
import com.example.warehouse_proj.identity.AppUserRepository;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.howsold.HowSoldRepository;
import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.inventory.InventoryDtos;
import com.example.warehouse_proj.inventory.InventoryRepository;
import com.example.warehouse_proj.inventory.InventoryService;
import com.example.warehouse_proj.inventory.InventoryStatus;
import com.example.warehouse_proj.product.Product;
import com.example.warehouse_proj.product.ProductRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Stale saves are refused, and a product has only one inventory record. */
class VersionAndUniquenessRuleTests {

    private final InventoryRepository inventories = mock(InventoryRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final InventoryService service = new InventoryService(inventories, products,
            mock(HowSoldRepository.class), mock(AuditLogService.class), new PaginationService(),
            new StockService(inventories, mock(StockMovementRepository.class), mock(AppUserRepository.class),
                    mock(ApplicationEventPublisher.class)));
    private final Product product = new Product("Wireless Mouse", BigDecimal.TEN);

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static void requestNamingVersion(String version) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (version != null) {
            request.addHeader(ExpectedVersion.HEADER, version);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private Inventory existing() {
        Inventory inventory = new Inventory(product, InventoryStatus.IN_STOCK);
        when(inventories.findByIdAndActiveTrue(inventory.getId())).thenReturn(Optional.of(inventory));
        return inventory;
    }

    private InventoryDtos.Request request(Product of, int quantity) {
        return new InventoryDtos.Request(of.getId(), quantity, 0, null, false);
    }

    @Test
    void aSaveBasedOnAnOldVersionIsRefusedAndChangesNothing() {
        Inventory inventory = existing(); // version 0
        requestNamingVersion("3");

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.update(inventory.getId(), request(product, 9)));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals(0, inventory.getBaseQuantity());
    }

    @Test
    void aSaveNamingTheCurrentVersionOrNoneGoesThrough() {
        Inventory inventory = existing();

        requestNamingVersion("0");
        assertDoesNotThrow(() -> service.update(inventory.getId(), request(product, 4)));
        requestNamingVersion("\"0\""); // the quoted ETag form
        assertDoesNotThrow(() -> service.update(inventory.getId(), request(product, 5)));
        requestNamingVersion(null);
        assertDoesNotThrow(() -> service.update(inventory.getId(), request(product, 6)));
    }

    @Test
    void aSecondInventoryRecordForAProductIsRefused() {
        when(products.findByIdAndActiveTrue(product.getId())).thenReturn(Optional.of(product));
        when(inventories.existsByProductIdAndActiveTrue(product.getId())).thenReturn(true);

        ResponseStatusException e =
                assertThrows(ResponseStatusException.class, () -> service.create(request(product, 1)));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
    }

    @Test
    void aRecordCannotBeMovedToAProductThatAlreadyHasOne() {
        Inventory inventory = existing();
        Product other = new Product("Keyboard", BigDecimal.TEN);
        when(products.findByIdAndActiveTrue(other.getId())).thenReturn(Optional.of(other));
        when(inventories.existsByProductIdAndActiveTrueAndIdNot(other.getId(), inventory.getId())).thenReturn(true);

        ResponseStatusException e = assertThrows(ResponseStatusException.class,
                () -> service.update(inventory.getId(), request(other, 1)));

        assertEquals(HttpStatus.CONFLICT, e.getStatusCode());
        assertEquals(product, inventory.getProduct());
    }
}
