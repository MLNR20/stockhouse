package com.example.warehouse_proj.howsold;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Walks unit conversions down to the base unit: with "1 Pallet = 40 Case" and "1 Case = 12 Each", a pallet
 * is 480 Each, and Each is the base unit because nothing converts it into anything smaller.
 *
 * <p>For a product, a conversion assigned to that product wins over a general one (product = null) for the
 * same larger unit. Built from a snapshot of all active conversions, so one instance can resolve many lines
 * without further queries.
 */
public final class UnitConversions {

    /** How many base units one of the given unit is, and which unit is the base. */
    public record Resolved(BigDecimal factor, HowSold baseUnit) {

        /** For a quantity already counted in base units. */
        public static final Resolved BASE = new Resolved(BigDecimal.ONE, null);

        /** Base units an order for {@code quantity} takes: part of a base unit counts as a whole one. */
        public long needed(int quantity) {
            return inBaseUnits(quantity, RoundingMode.CEILING);
        }

        /** Base units a delivery of {@code quantity} brings: only whole base units count. */
        public long supplied(int quantity) {
            return inBaseUnits(quantity, RoundingMode.FLOOR);
        }

        /** The price of one of this unit, given the price of one base unit: a case of 24 costs 24 times as much. */
        public BigDecimal price(BigDecimal basePrice) {
            return basePrice.multiply(factor).setScale(2, RoundingMode.HALF_UP);
        }

        private long inBaseUnits(int quantity, RoundingMode rounding) {
            return factor.multiply(BigDecimal.valueOf(quantity)).setScale(0, rounding).longValue();
        }
    }

    private final List<HowSoldConversion> all;

    public UnitConversions(List<HowSoldConversion> allActive) {
        this.all = allActive;
    }

    public Resolved toBase(UUID productId, HowSold unit) {
        BigDecimal factor = BigDecimal.ONE;
        HowSold current = unit;
        Set<UUID> seen = new HashSet<>();
        while (seen.add(current.getId())) { // the set also stops a cycle (A -> B -> A) from looping forever
            HowSoldConversion edge = edgeFrom(productId, current.getId());
            if (edge == null) {
                return new Resolved(factor, current);
            }
            factor = factor.multiply(edge.getUnitConversion());
            current = edge.getChildHowSold();
        }
        return new Resolved(factor, current);
    }

    /**
     * Whether a quantity in {@code unit} can be taken from stock kept in {@code stockUnit}: both have to come down to
     * the same base unit, or "2 Case" would be counted as 2 of whatever the stock is in. A quantity with no unit is
     * already in base units, and stock with no unit gives nothing to compare with, so both fit.
     */
    public boolean fitsStock(UUID productId, HowSold unit, HowSold stockUnit) {
        return unit == null || stockUnit == null
                || toBase(productId, unit).baseUnit().getId().equals(toBase(productId, stockUnit).baseUnit().getId());
    }

    /** What to tell someone whose unit does not fit; see fitsStock. */
    public String mismatch(UUID productId, String productName, HowSold unit, HowSold stockUnit) {
        return productName + " stock is counted in " + toBase(productId, stockUnit).baseUnit().getName() + ", and "
                + unit.getName() + " has no conversion to it. Choose another unit or add a unit conversion";
    }

    /** The conversion to follow from a larger unit: this product's own, else a general one. */
    private HowSoldConversion edgeFrom(UUID productId, UUID parentId) {
        HowSoldConversion general = null;
        for (HowSoldConversion c : all) {
            if (!c.getParentHowSold().getId().equals(parentId)) {
                continue;
            }
            if (c.getProduct() == null) {
                if (general == null) {
                    general = c;
                }
            } else if (c.getProduct().getId().equals(productId)) {
                return c;
            }
        }
        return general;
    }
}
