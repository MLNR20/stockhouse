package com.example.warehouse_proj.inventory;

import com.example.warehouse_proj.analytics.InventoryStatusStat;
import com.example.warehouse_proj.common.BaseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InventoryRepository extends BaseRepository<Inventory> {

    @Override
    @EntityGraph(attributePaths = {"product", "howSold"})
    List<Inventory> findAllByActiveTrue();

    @Override
    @EntityGraph(attributePaths = {"product", "howSold"})
    Page<Inventory> findAllByActiveTrue(Pageable pageable);

    @Override
    @EntityGraph(attributePaths = {"product", "howSold"})
    Optional<Inventory> findByIdAndActiveTrue(UUID id);

    @EntityGraph(attributePaths = {"product", "howSold"})
    List<Inventory> findAllByProductIdAndActiveTrue(UUID productId);

    @Query("""
            select new com.example.warehouse_proj.analytics.InventoryStatusStat(i.status, count(i))
            from Inventory i
            where i.active = true
            group by i.status""")
    List<InventoryStatusStat> statusStats();

    /** Everything in the building, in base units: what can be sold and what is on hold. */
    @Query("""
            select new com.example.warehouse_proj.inventory.StockTotals(
                coalesce(sum(i.baseQuantity), 0L), coalesce(sum(i.heldQuantity), 0L))
            from Inventory i
            where i.active = true""")
    StockTotals totals();

    /** The product's record with a row lock held until the transaction ends, for changing its stock. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Inventory i where i.product.id = :productId and i.active = true")
    Optional<Inventory> lockByProductId(@Param("productId") UUID productId);

    /** One record per product. */
    boolean existsByProductIdAndActiveTrue(UUID productId);

    boolean existsByProductIdAndActiveTrueAndIdNot(UUID productId, UUID id);

    /** How much of each product is on hand (base quantity summed over its active inventory records). */
    @Query("""
            select new com.example.warehouse_proj.inventory.ProductStock(i.product.id, sum(i.baseQuantity))
            from Inventory i
            where i.active = true and i.product.id in :productIds
            group by i.product.id""")
    List<ProductStock> stockFor(@Param("productIds") Collection<UUID> productIds);
}
