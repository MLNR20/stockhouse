package com.example.warehouse_proj.howsold;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static com.example.warehouse_proj.common.ServiceTestSupport.invalidFields;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The checks made on a unit of measure, and on a conversion between two, before they reach the service (create and
 * update share them).
 */
class HowSoldRequestValidationTests {

    private static Set<String> unitErrors(String name, Integer level) {
        return invalidFields(new HowSoldDtos.Request(name, level));
    }

    private static Set<String> conversionErrors(String amount) {
        return invalidFields(new HowSoldConversionDtos.Request(UUID.randomUUID(), UUID.randomUUID(),
                amount == null ? null : new BigDecimal(amount), null));
    }

    // ---- units -------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {HowSold.HIGHEST_LEVEL, 3, HowSold.LOWEST_LEVEL})
    void acceptsAUnitOnLevelsOneToFive(int level) {
        assertEquals(Set.of(), unitErrors("Case", level));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 6})
    void rejectsALevelOutsideOneToFive(int level) {
        assertEquals(Set.of("level"), unitErrors("Case", level));
    }

    @Test
    void requiresALevel() {
        assertEquals(Set.of("level"), unitErrors("Case", null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void requiresAUnitName(String name) {
        assertEquals(Set.of("name"), unitErrors(name, 3));
    }

    @Test
    void allowsAUnitNameOfUpTo100Characters() {
        assertEquals(Set.of(), unitErrors("x".repeat(100), 3));
        assertEquals(Set.of("name"), unitErrors("x".repeat(101), 3));
    }

    // ---- conversions ---------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"0.0001", "0.5", "12", "999999999999999.9999"})
    void acceptsAnAmountAboveZeroWithUpToFourDecimals(String amount) {
        assertEquals(Set.of(), conversionErrors(amount));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "0.0000", "-1", "0.00001", "1000000000000000"})
    void rejectsZeroNegativeAndOversizedAmounts(String amount) {
        assertEquals(Set.of("unitConversion"), conversionErrors(amount));
    }

    @Test
    void requiresBothUnitsAndAnAmountButNoProduct() {
        assertEquals(Set.of("parentHowSoldId", "childHowSoldId", "unitConversion"),
                invalidFields(new HowSoldConversionDtos.Request(null, null, null, null)));
    }
}
