package com.example.warehouse_proj.product;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static com.example.warehouse_proj.common.ServiceTestSupport.invalidFields;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The checks made on a product before it reaches the service (create and update share them). */
class ProductRequestValidationTests {

    private static Set<String> errors(String name, String price) {
        return invalidFields(new ProductDtos.Request(name, price == null ? null : new BigDecimal(price), null));
    }

    @Test
    void acceptsANameAndAPriceWithOrWithoutACategory() {
        assertEquals(Set.of(), errors("Wireless Mouse", "19.99"));
        assertEquals(Set.of(), invalidFields(
                new ProductDtos.Request("Wireless Mouse", BigDecimal.TEN, UUID.randomUUID())));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void requiresAName(String name) {
        assertEquals(Set.of("name"), errors(name, "1.00"));
    }

    @Test
    void allowsANameOfUpTo200Characters() {
        assertEquals(Set.of(), errors("x".repeat(200), "1.00"));
        assertEquals(Set.of("name"), errors("x".repeat(201), "1.00"));
    }

    @Test
    void requiresAPrice() {
        assertEquals(Set.of("basePrice"), errors("Mouse", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.00", "0.01", "99999999999999999.99"})
    void acceptsZeroUpToSeventeenWholeDigitsAndTwoDecimals(String price) {
        assertEquals(Set.of(), errors("Mouse", price));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "-5", "1.999", "100000000000000000"})
    void rejectsNegativeAndOversizedPrices(String price) {
        assertEquals(Set.of("basePrice"), errors("Mouse", price));
    }
}
