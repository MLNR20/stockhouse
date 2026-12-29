package com.example.warehouse_proj.stockledger;

import com.example.warehouse_proj.common.BaseRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface StockLedgerRepository extends BaseRepository<StockLedger> {

    List<StockLedger> findAllByOrderId(UUID orderId);

    @Query("""
            select new com.example.warehouse_proj.stockledger.LedgerStatusTotal(
                e.status, sum(e.unitsShipped), sum(e.amount))
            from StockLedger e
            where e.active = true
            group by e.status""")
    List<LedgerStatusTotal> totalsByStatus();
}
