package com.example.warehouse_proj.inventory;

import com.example.warehouse_proj.common.ExpectedVersion;
import com.example.warehouse_proj.audit.AuditAction;
import com.example.warehouse_proj.audit.AuditLogService;
import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.howsold.HowSold;
import com.example.warehouse_proj.howsold.HowSoldRepository;
import com.example.warehouse_proj.product.Product;
import com.example.warehouse_proj.product.ProductRepository;
import com.example.warehouse_proj.stock.StockService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class InventoryService {

    private static final String ENTITY = "Inventory";
    private static final Set<String> SORT_FIELDS = Set.of("status", "baseQuantity", "minimumThreshold");
    private static final List<String> SEARCH_FIELDS = List.of(
            "product.name", "howSold.name", "status");

    private final InventoryRepository inventories;
    private final ProductRepository products;
    private final HowSoldRepository howSolds;
    private final AuditLogService audit;
    private final PaginationService pagination;
    private final StockService stock;

    public InventoryService(
            InventoryRepository inventories,
            ProductRepository products,
            HowSoldRepository howSolds,
            AuditLogService audit,
            PaginationService pagination,
            StockService stock) {
        this.inventories = inventories;
        this.products = products;
        this.howSolds = howSolds;
        this.audit = audit;
        this.pagination = pagination;
        this.stock = stock;
    }

    @Transactional(readOnly = true)
    public List<InventoryDtos.Response> list(UUID productId) {
        List<Inventory> result = productId == null
                ? inventories.findAllByActiveTrue()
                : inventories.findAllByProductIdAndActiveTrue(productId);
        return result.stream().map(InventoryDtos.Response::from).toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<InventoryDtos.Response> page(PageQuery query) {
        return pagination.page(inventories, query, SORT_FIELDS, SEARCH_FIELDS, InventoryDtos.Response::from);
    }

    @Transactional(readOnly = true)
    public InventoryDtos.Response get(UUID id) {
        return InventoryDtos.Response.from(find(id));
    }

    @Transactional
    public InventoryDtos.Response create(InventoryDtos.Request request) {
        Product product = findProduct(request.productId());
        requireNoRecordFor(product, null);
        Inventory inventory = new Inventory(product, InventoryStatus.IN_STOCK);
        inventory.setBaseQuantity(request.baseQuantity() != null ? request.baseQuantity() : 0);
        inventory.setMinimumThreshold(request.minimumThreshold() != null ? request.minimumThreshold() : 0);
        inventory.setHowSold(findHowSold(request.howSoldId()));
        inventories.save(inventory);
        stock.open(inventory, Boolean.TRUE.equals(request.discontinued()));
        audit.record(AuditAction.CREATE, ENTITY, inventory.getId());
        return InventoryDtos.Response.from(inventory);
    }

    @Transactional
    public InventoryDtos.Response update(UUID id, InventoryDtos.Request request) {
        Inventory inventory = find(id);
        ExpectedVersion.require(inventory);
        // Keeping the product it already has is always fine, even if that product was deleted since.
        if (!inventory.getProduct().getId().equals(request.productId())) {
            requireNothingHeld(inventory, "moved to another product");
            Product product = findProduct(request.productId());
            requireNoRecordFor(product, id);
            inventory.setProduct(product);
        }
        if (request.minimumThreshold() != null) {
            inventory.setMinimumThreshold(request.minimumThreshold());
        }
        // Keeping the unit it already has is always fine, even if that unit was deleted since.
        HowSold unit = inventory.getHowSold();
        if (unit == null || !unit.getId().equals(request.howSoldId())) {
            inventory.setHowSold(findHowSold(request.howSoldId()));
        }
        stock.adjust(
                inventory,
                request.baseQuantity() != null ? request.baseQuantity() : inventory.getBaseQuantity(),
                request.discontinued() != null
                        ? request.discontinued()
                        : inventory.getStatus() == InventoryStatus.DISCONTINUED);
        // Flush so @PreUpdate has set updatedAt before the response is built.
        inventories.saveAndFlush(inventory);
        audit.record(AuditAction.UPDATE, ENTITY, inventory.getId());
        return InventoryDtos.Response.from(inventory);
    }

    /** Soft delete: the row stays, IsActive becomes false. */
    @Transactional
    public void delete(UUID id) {
        Inventory inventory = find(id);
        requireNothingHeld(inventory, "deleted");
        inventory.setActive(false);
        audit.record(AuditAction.DELETE, ENTITY, id);
    }

    /** Held goods belong to returned orders, which need this record to resend or release them. */
    private static void requireNothingHeld(Inventory inventory, String change) {
        if (inventory.getHeldQuantity() > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This record has returned goods on hold, so it cannot be " + change
                            + ". Resend or cancel the returned orders first.");
        }
    }

    /** A product's stock lives in one record, so there is only one place to read and change it. */
    private void requireNoRecordFor(Product product, UUID excludeId) {
        boolean taken = excludeId == null
                ? inventories.existsByProductIdAndActiveTrue(product.getId())
                : inventories.existsByProductIdAndActiveTrueAndIdNot(product.getId(), excludeId);
        if (taken) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    product.getName() + " already has an inventory record. Edit that one instead.");
        }
    }

    private Inventory find(UUID id) {
        return inventories.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory not found"));
    }

    private Product findProduct(UUID id) {
        return products.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found"));
    }

    /** Null means "not set". */
    private HowSold findHowSold(UUID id) {
        if (id == null) {
            return null;
        }
        return howSolds.findByIdAndActiveTrue(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "How sold not found"));
    }
}
