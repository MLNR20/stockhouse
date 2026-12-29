package com.example.warehouse_proj.order;

import com.example.warehouse_proj.howsold.HowSoldConversionRepository;
import com.example.warehouse_proj.howsold.UnitConversions;
import com.example.warehouse_proj.inventory.Inventory;
import com.example.warehouse_proj.notification.NotificationService;
import com.example.warehouse_proj.notification.NotificationType;
import com.example.warehouse_proj.orderdetail.OrderDetail;
import com.example.warehouse_proj.orderdetail.OrderDetailRepository;
import com.example.warehouse_proj.stock.MovementType;
import com.example.warehouse_proj.stock.StockService;
import com.example.warehouse_proj.stock.StockSource;
import com.example.warehouse_proj.stockledger.StockLedger;
import com.example.warehouse_proj.stockledger.StockLedgerRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The only way an order's status changes. It refuses moves the rules do not allow (see OrderStatus) and moves the
 * stock to match:
 *
 * <ul>
 *   <li>Shipped: the items are taken out of available stock, all of them or none.</li>
 *   <li>Shipped, then cancelled: they are added back.</li>
 *   <li>Returned: they come back on hold, not available to other orders.</li>
 *   <li>Returned, then shipped again: the held goods are resent.</li>
 *   <li>Returned, then cancelled: the held goods become available again.</li>
 * </ul>
 *
 * <p>Each line remembers what was taken for it, so exactly that comes back even if unit conversions change later.
 *
 * <p>Each line taken from stock is also entered in the stock ledger, whose status then follows the order's.
 */
@Component
public class OrderFulfilment {

    private final OrderRepository orders;
    private final OrderDetailRepository details;
    private final HowSoldConversionRepository conversions;
    private final StockService stock;
    private final NotificationService notifications;
    private final StockLedgerRepository ledger;

    public OrderFulfilment(
            OrderRepository orders,
            OrderDetailRepository details,
            HowSoldConversionRepository conversions,
            StockService stock,
            NotificationService notifications,
            StockLedgerRepository ledger) {
        this.orders = orders;
        this.details = details;
        this.conversions = conversions;
        this.stock = stock;
        this.notifications = notifications;
        this.ledger = ledger;
    }

    /** Does nothing if the order already has that status. */
    @Transactional
    public void move(CustomerOrder order, OrderStatus next) {
        if (order.getStatus() == next) {
            return;
        }
        orders.lockById(order.getId()); // two people shipping at once: one waits, then is refused
        OrderStatus from = order.getStatus();
        if (!from.next().contains(next)) {
            throw conflict("A " + word(from) + " order cannot become " + word(next));
        }
        switch (next) {
            case SHIPPED -> ship(order);
            case RETURNED -> takeBack(order);
            case CANCELLED -> cancel(order);
            default -> {
                // Confirmed, pending and delivered move no stock.
            }
        }
        order.setStatus(next);
        ledger.findAllByOrderId(order.getId()).forEach(entry -> entry.setStatus(next));
        notifications.notifyAllUsers(
                NotificationType.ORDER_STATUS_CHANGED,
                "Order status changed",
                "Order " + order.getId().toString().substring(0, 8) + " for "
                        + order.getCustomer().getFirstName() + " " + order.getCustomer().getLastName()
                        + " went from " + from + " to " + next,
                "Order",
                order.getId());
    }

    /** Takes the goods out: from available stock the first time, from the held goods when resending. */
    private void ship(CustomerOrder order) {
        List<OrderDetail> lines = lines(order);
        if (lines.isEmpty()) {
            throw conflict("Add items to the order before shipping it");
        }
        StockSource source = StockSource.order(order.getId());
        if (order.getStockState() == StockState.ON_HOLD) {
            forEachTaken(lines, (line, quantity) -> stock.sendHeld(line.getProduct(), quantity, source));
            order.setStockState(StockState.TAKEN);
        } else if (order.getStockState() == StockState.NOT_TAKEN) {
            takeFromStock(lines, source);
            order.setStockState(StockState.TAKEN);
        }
        // UNTRACKED: shipped before stock was tracked, so nothing was held for it and nothing moves.
    }

    /** All or nothing: every line is checked first, and the message names everything that stops it. */
    private void takeFromStock(List<OrderDetail> lines, StockSource source) {
        UnitConversions units = new UnitConversions(conversions.findAllByActiveTrue());
        List<Long> needed = new ArrayList<>();
        List<String> shortages = new ArrayList<>();
        List<String> mismatches = new ArrayList<>();
        for (OrderDetail line : lines) {
            UnitConversions.Resolved unit = line.getHowSold() == null
                    ? UnitConversions.Resolved.BASE
                    : units.toBase(line.getProduct().getId(), line.getHowSold());
            long quantity = unit.needed(line.getQuantity());
            needed.add(quantity);
            Optional<Inventory> record = stock.lock(line.getProduct().getId());
            if (record.isEmpty()) {
                shortages.add(line.getProduct().getName() + " has no inventory record");
            } else if (!units.fitsStock(
                    line.getProduct().getId(), line.getHowSold(), record.get().getHowSold())) {
                // Also caught when the line is saved, but units and conversions can change afterwards.
                mismatches.add(units.mismatch(line.getProduct().getId(), line.getProduct().getName(),
                        line.getHowSold(), record.get().getHowSold()));
            } else if (record.get().getBaseQuantity() < quantity) {
                shortages.add(line.getProduct().getName() + " needs " + quantity + " but has "
                        + record.get().getBaseQuantity());
            }
        }
        if (!mismatches.isEmpty()) {
            throw conflict("Cannot ship: " + String.join("; ", mismatches));
        }
        if (!shortages.isEmpty()) {
            throw conflict("Not enough stock to ship: " + String.join("; ", shortages));
        }
        for (int i = 0; i < lines.size(); i++) {
            OrderDetail line = lines.get(i);
            int shipped = Math.toIntExact(needed.get(i));
            int remaining = stock.subtract(line.getProduct(), shipped, MovementType.ORDER_SHIPPED, source);
            line.setStockTaken(shipped);
            ledger.save(new StockLedger(line, shipped, remaining));
        }
    }

    private void takeBack(CustomerOrder order) {
        if (order.getStockState() == StockState.TAKEN) {
            StockSource source = StockSource.order(order.getId());
            forEachTaken(lines(order), (line, quantity) -> stock.hold(line.getProduct(), quantity, source));
            order.setStockState(StockState.ON_HOLD);
        }
    }

    private void cancel(CustomerOrder order) {
        StockSource source = StockSource.order(order.getId());
        if (order.getStockState() == StockState.TAKEN) {
            forEachTaken(lines(order), (line, quantity) -> {
                stock.add(line.getProduct(), quantity, MovementType.ORDER_CANCELLED, source);
                line.setStockTaken(null);
            });
            order.setStockState(StockState.NOT_TAKEN);
        } else if (order.getStockState() == StockState.ON_HOLD) {
            forEachTaken(lines(order), (line, quantity) -> {
                stock.release(line.getProduct(), quantity, source);
                line.setStockTaken(null);
            });
            order.setStockState(StockState.NOT_TAKEN);
        }
    }

    private interface LineAction {
        void apply(OrderDetail line, int quantity);
    }

    private static void forEachTaken(List<OrderDetail> lines, LineAction action) {
        for (OrderDetail line : lines) {
            if (line.getStockTaken() != null) {
                action.apply(line, line.getStockTaken());
            }
        }
    }

    /** In product order, so two orders locking the same products never wait for each other in a circle. */
    private List<OrderDetail> lines(CustomerOrder order) {
        return details.findAllByCustomerOrderIdAndActiveTrue(order.getId()).stream()
                .sorted(Comparator.comparing(line -> line.getProduct().getId()))
                .toList();
    }

    private static String word(OrderStatus status) {
        return status.name().toLowerCase(Locale.ROOT);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
