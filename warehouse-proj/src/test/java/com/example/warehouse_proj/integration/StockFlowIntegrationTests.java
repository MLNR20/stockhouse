package com.example.warehouse_proj.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** What only a real database can show: transactions that roll back, row locks and record versions. */
class StockFlowIntegrationTests extends IntegrationTest {

    @Test
    void shippingTakesStockAndRecordsTheMovement() throws Exception {
        String token = signInAsAdmin();
        Stock stock = stockOf(token, 10);
        Order order = confirmedOrder(token, stock, 4);

        assertEquals(200, ship(token, order));

        assertEquals(6, available(token, stock));
        assertEquals(1, shipmentsOfStock(token, stock));
        String ledger = read(token, "/api/v1/stock-ledger/page?search=" + order.id());
        assertEquals(List.of(4), JsonPath.read(ledger, "$.items[*].unitsShipped"), ledger);
        assertEquals(List.of(6), JsonPath.read(ledger, "$.items[*].remainingUnits"), ledger);
        // Totals cover every test's records, so only that they can be read is checked here.
        read(token, "/api/v1/stock-ledger/summary");
    }

    @Test
    void aShortOrderIsRefusedAndNothingChanges() throws Exception {
        String token = signInAsAdmin();
        Stock plenty = stockOf(token, 10);
        Stock scarce = stockOf(token, 1);
        Order order = confirmedOrder(token, plenty, 4);
        addLine(token, order.id(), scarce, 2);

        assertEquals(409, ship(token, order));

        assertEquals(10, available(token, plenty));
        assertEquals(1, available(token, scarce));
        assertEquals("CONFIRMED", JsonPath.read(read(token, "/api/v1/orders/" + order.id()), "$.status"));
    }

    @RepeatedTest(5)
    void shippingTheSameOrderTwiceAtOnceTakesStockOnce() throws Exception {
        String token = signInAsAdmin();
        Stock stock = stockOf(token, 10);
        Order order = confirmedOrder(token, stock, 4);

        List<Integer> statuses = atTheSameTime(() -> ship(token, order), () -> ship(token, order));

        // The loser is refused, or arrives late enough to find the order already shipped and change nothing.
        assertEquals(1, shipmentsOfStock(token, stock), statuses.toString());
        assertEquals(6, available(token, stock), statuses.toString());
    }

    @RepeatedTest(5)
    void twoOrdersCannotBothTakeTheLastOfTheStock() throws Exception {
        String token = signInAsAdmin();
        Stock stock = stockOf(token, 10);
        Order first = confirmedOrder(token, stock, 6);
        Order second = confirmedOrder(token, stock, 6);

        List<Integer> statuses = atTheSameTime(() -> ship(token, first), () -> ship(token, second));

        assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
        assertEquals(4, available(token, stock));
        assertEquals(1, shipmentsOfStock(token, stock));
    }

    @Test
    void aSaveBasedOnAnOldVersionIsRefused() throws Exception {
        String token = signInAsAdmin();
        String name = "Category " + unique();
        String created = create(token, "/api/v1/categories", """
                {"name": "%s"}""".formatted(name));
        String path = "/api/v1/categories/" + id(created);
        String change = """
                {"name": "%s", "description": "changed"}""".formatted(name);
        String version = String.valueOf(JsonPath.<Integer>read(created, "$.version"));

        assertEquals(200, sendJson(put(path).header("If-Match", version), token, change)
                .getResponse().getStatus());
        assertEquals(409, sendJson(put(path).header("If-Match", version), token, change)
                .getResponse().getStatus());
    }

    private record Stock(String productId, String inventoryId) {
    }

    private record Order(String id, String customerId) {
    }

    /** A new product with this many in stock. */
    private Stock stockOf(String token, int quantity) throws Exception {
        String product = id(create(token, "/api/v1/products", """
                {"name": "Product %s", "basePrice": 2.50}""".formatted(unique())));
        String inventory = id(create(token, "/api/v1/inventory", """
                {"productId": "%s", "baseQuantity": %d}""".formatted(product, quantity)));
        return new Stock(product, inventory);
    }

    private Order confirmedOrder(String token, Stock stock, int quantity) throws Exception {
        String customer = id(create(token, "/api/v1/customers", """
                {"firstName": "Cora", "lastName": "Customer", "email": "%s@example.test",
                 "phoneNumber": "000", "address": "1 Test Street"}""".formatted(unique())));
        String order = id(create(token, "/api/v1/orders", """
                {"customerId": "%s", "totalPrice": 10.00, "targetDeliveryDate": "2030-01-01",
                 "status": "CONFIRMED"}""".formatted(customer)));
        addLine(token, order, stock, quantity);
        return new Order(order, customer);
    }

    private void addLine(String token, String orderId, Stock stock, int quantity) throws Exception {
        create(token, "/api/v1/orders/" + orderId + "/details", """
                {"productId": "%s", "quantity": %d}""".formatted(stock.productId(), quantity));
    }

    private int ship(String token, Order order) throws Exception {
        return update(token, "/api/v1/orders/" + order.id(), """
                {"customerId": "%s", "totalPrice": 10.00, "targetDeliveryDate": "2030-01-01",
                 "status": "SHIPPED"}""".formatted(order.customerId()))
                .getResponse().getStatus();
    }

    private int available(String token, Stock stock) throws Exception {
        return JsonPath.read(read(token, "/api/v1/inventory/" + stock.inventoryId()), "$.baseQuantity");
    }

    /** How many times an order has taken from this record, according to its history. */
    private int shipmentsOfStock(String token, Stock stock) throws Exception {
        String history = read(token, "/api/v1/inventory/" + stock.inventoryId() + "/movements");
        return JsonPath.<List<Object>>read(history, "$[?(@.type == 'ORDER_SHIPPED')]").size();
    }

    /** Runs both calls on their own threads, released together. */
    private static <T> List<T> atTheSameTime(Callable<T> one, Callable<T> two) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<T>> running = new ArrayList<>();
            for (Callable<T> call : List.of(one, two)) {
                running.add(threads.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return call.call();
                }));
            }
            List<T> results = new ArrayList<>();
            for (Future<T> future : running) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        }
    }
}
