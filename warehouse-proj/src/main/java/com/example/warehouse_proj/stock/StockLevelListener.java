package com.example.warehouse_proj.stock;

import com.example.warehouse_proj.inventory.InventoryStatus;
import com.example.warehouse_proj.notification.NotificationService;
import com.example.warehouse_proj.notification.NotificationType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.UUID;

/**
 * Watches stock changes. When a record falls to its minimum (warning) or to half of it (danger) the people who may
 * view inventory are notified, and every change is pushed to their open screens over the WebSocket (STOMP, Java's
 * counterpart of SignalR). A change that is rolled back reaches nobody.
 */
@Component
public class StockLevelListener {

    /** Clients subscribe to /user/queue/inventory; Spring routes it to that user's sessions only. */
    static final String DESTINATION = "/queue/inventory";
    private static final String AUDIENCE = "inventory:view";
    private static final String ENTITY = "Inventory";

    private static final Logger log = LoggerFactory.getLogger(StockLevelListener.class);

    private final NotificationService notifications;
    private final SimpMessagingTemplate messaging;

    public StockLevelListener(NotificationService notifications, SimpMessagingTemplate messaging) {
        this.notifications = notifications;
        this.messaging = messaging;
    }

    /** Before the commit, so the alert is saved together with the change that caused it. */
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void alertWhenStockRunsLow(StockChanged change) {
        if (!change.gotWorse()) {
            return;
        }
        boolean danger = change.status() == InventoryStatus.DANGER;
        notifications.notifyUsersWith(
                AUDIENCE,
                danger ? NotificationType.STOCK_DANGER : NotificationType.STOCK_WARNING,
                danger ? "Stock in danger" : "Stock warning",
                change.productName() + " is down to " + change.available() + " (minimum " + change.minimum() + ")",
                ENTITY,
                change.inventoryId());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void pushToOpenScreens(StockChanged change) {
        for (UUID userId : notifications.usersWith(AUDIENCE)) {
            try {
                messaging.convertAndSendToUser(userId.toString(), DESTINATION, change);
            } catch (RuntimeException e) {
                // The change is saved; a failed live push must not fail the request.
                log.warn("Could not push a stock change to user {}", userId, e);
            }
        }
    }
}
