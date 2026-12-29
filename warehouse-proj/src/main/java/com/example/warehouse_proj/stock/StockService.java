package com.example.warehouse_proj.stock;

import com.example.warehouse_proj.identity.AppUser;
import com.example.warehouse_proj.identity.AppUserRepository;
import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.inventory.InventoryRepository;
import com.example.warehouse_proj.inventory.InventoryStatus;
import com.example.warehouse_proj.product.Product;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * The one place that changes how much stock there is. Every change is written to the history (stock_movements),
 * re-calculates the record's level and is announced as a StockChanged event, which StockLevelListener turns into
 * alerts and live updates.
 *
 * <p>Quantities are in base units. <b>Available</b> stock can be sold; <b>held</b> stock came back from a customer
 * and waits to be resent or released. Call these methods inside the transaction of the change that causes them, so
 * the stock and its cause are saved together or not at all.
 */
@Service
@Transactional
public class StockService {

    private static final String SYSTEM = "system";

    private final InventoryRepository inventories;
    private final StockMovementRepository movements;
    private final AppUserRepository users;
    private final ApplicationEventPublisher events;

    public StockService(
            InventoryRepository inventories,
            StockMovementRepository movements,
            AppUserRepository users,
            ApplicationEventPublisher events) {
        this.inventories = inventories;
        this.movements = movements;
        this.users = users;
        this.events = events;
    }

    /** The product's record, locked until the transaction ends so nobody else can change it meanwhile. */
    public Optional<Inventory> lock(UUID productId) {
        return inventories.lockByProductId(productId);
    }

    /** Adds available stock, starting a record for the product if it has none. */
    public void add(Product product, long quantity, MovementType type, StockSource source) {
        change(lockOrStart(product), quantity, 0, type, source);
    }

    /**
     * Takes available stock away and returns what is left. Refused if the product has no record or not enough.
     */
    public int subtract(Product product, long quantity, MovementType type, StockSource source) {
        Inventory record = require(product);
        change(record, -quantity, 0, type, source);
        return record.getBaseQuantity();
    }

    /** Puts returned goods on hold: they are back in the building but cannot be sold. */
    public void hold(Product product, long quantity, StockSource source) {
        change(lockOrStart(product), 0, quantity, MovementType.ORDER_RETURNED, source);
    }

    /** Sends held goods out again. */
    public void sendHeld(Product product, long quantity, StockSource source) {
        change(require(product), 0, -quantity, MovementType.ORDER_RESENT, source);
    }

    /** Makes held goods available to sell again. */
    public void release(Product product, long quantity, StockSource source) {
        change(require(product), quantity, -quantity, MovementType.HOLD_RELEASED, source);
    }

    /** A record that has just been created by hand: sets its level and starts its history. */
    public void open(Inventory record, boolean discontinued) {
        record.refreshStatus(discontinued);
        write(record, record.getBaseQuantity(), 0, MovementType.OPENING, StockSource.HAND);
        announce(record, null);
    }

    /** A hand edit: the counted quantity, and whether the product is discontinued. The minimum may have changed. */
    public void adjust(Inventory record, int quantity, boolean discontinued) {
        InventoryStatus previous = record.getStatus();
        int difference = quantity - record.getBaseQuantity();
        record.setBaseQuantity(quantity);
        record.refreshStatus(discontinued);
        if (difference != 0) {
            write(record, difference, 0, MovementType.ADJUSTMENT, StockSource.HAND);
        }
        announce(record, previous);
    }

    /** The latest 100 changes to one record, newest first. */
    @Transactional(readOnly = true)
    public List<StockDtos.Movement> history(UUID inventoryId) {
        if (inventories.findByIdAndActiveTrue(inventoryId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Inventory not found");
        }
        List<StockMovement> found = movements.findTop100ByInventoryIdOrderByCreatedAtDesc(inventoryId);
        List<UUID> userIds = found.stream().map(m -> userId(m.getPerformedBy())).filter(Objects::nonNull)
                .distinct().toList();
        Map<UUID, String> names = StreamSupport.stream(users.findAllById(userIds).spliterator(), false)
                .collect(Collectors.toMap(AppUser::getId, u -> u.getFirstName() + " " + u.getLastName()));
        return found.stream()
                .map(m -> StockDtos.Movement.from(m, names.getOrDefault(userId(m.getPerformedBy()), "System")))
                .toList();
    }

    private void change(Inventory record, long available, long held, MovementType type, StockSource source) {
        if (available == 0 && held == 0) {
            return;
        }
        String product = record.getProduct().getName();
        long newAvailable = record.getBaseQuantity() + available;
        long newHeld = record.getHeldQuantity() + held;
        if (newAvailable < 0) {
            throw conflict("Not enough stock of " + product + ": " + record.getBaseQuantity() + " available");
        }
        if (newHeld < 0) {
            throw conflict("Not enough of " + product + " on hold: " + record.getHeldQuantity() + " held");
        }
        if (newAvailable > Integer.MAX_VALUE || newHeld > Integer.MAX_VALUE) {
            throw conflict("That is more " + product + " than a record can hold");
        }
        InventoryStatus previous = record.getStatus();
        record.setBaseQuantity((int) newAvailable);
        record.setHeldQuantity((int) newHeld);
        record.refreshStatus(previous == InventoryStatus.DISCONTINUED);
        write(record, (int) available, (int) held, type, source);
        announce(record, previous);
    }

    private Inventory require(Product product) {
        return lock(product.getId())
                .orElseThrow(() -> conflict(product.getName() + " has no inventory record"));
    }

    private Inventory lockOrStart(Product product) {
        return lock(product.getId()).orElseGet(() -> {
            Inventory record = new Inventory(product, InventoryStatus.IN_STOCK);
            record.refreshStatus(false);
            inventories.save(record);
            return record;
        });
    }

    private void write(Inventory record, int availableChange, int heldChange, MovementType type, StockSource source) {
        movements.save(new StockMovement(record, type, availableChange, heldChange, source, currentUser()));
    }

    private void announce(Inventory record, InventoryStatus previous) {
        events.publishEvent(StockChanged.of(record, previous));
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static String currentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated() && authentication.getName() != null
                ? authentication.getName()
                : SYSTEM;
    }

    private static UUID userId(String performedBy) {
        try {
            return UUID.fromString(performedBy);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
