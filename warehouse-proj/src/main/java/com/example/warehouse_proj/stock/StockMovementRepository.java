package com.example.warehouse_proj.stock;

import com.example.warehouse_proj.common.BaseRepository;

import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends BaseRepository<StockMovement> {

    List<StockMovement> findTop100ByInventoryIdOrderByCreatedAtDesc(UUID inventoryId);
}
