package com.example.warehouse_proj.howsold;

import com.example.warehouse_proj.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A unit a product is sold in (e.g. Each, Case, Pallet). The how-sold id is the BaseEntity id. */
@Entity
@Table(name = "how_sold")
public class HowSold extends BaseEntity {

    public static final int HIGHEST_LEVEL = 1;
    public static final int LOWEST_LEVEL = 5;

    @Column(nullable = false, length = 100)
    private String name;

    /** Place in the hierarchy, from 1 (highest, e.g. Pallet) to 5 (lowest, e.g. Each). */
    @Column(nullable = false)
    private int level;

    protected HowSold() {
    }

    public HowSold(String name, int level) {
        this.name = name;
        this.level = level;
    }

    /** Whether a conversion may go from this unit down to {@code other}. */
    public boolean isHigherThan(HowSold other) {
        return level < other.level;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
