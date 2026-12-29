package com.example.warehouse_proj.stockledger;

import com.example.warehouse_proj.common.PageQuery;
import com.example.warehouse_proj.common.PageResponse;
import com.example.warehouse_proj.common.PaginationService;
import com.example.warehouse_proj.inventory.InventoryRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/** Read-only: ledger rows are written when orders ship, never through the API. */
@RestController
@RequestMapping("/stock-ledger")
public class StockLedgerController {

    private static final Set<String> SORT_FIELDS = Set.of("amount", "unitsSold", "unitsShipped", "remainingUnits");
    private static final List<String> SEARCH_FIELDS = List.of("product.name", "orderId", "status");

    private final StockLedgerRepository ledger;
    private final InventoryRepository inventories;
    private final PaginationService pagination;

    public StockLedgerController(
            StockLedgerRepository ledger, InventoryRepository inventories, PaginationService pagination) {
        this.ledger = ledger;
        this.inventories = inventories;
        this.pagination = pagination;
    }

    /** The totals shown above the table. */
    @GetMapping("/summary")
    @Transactional(readOnly = true)
    public StockLedgerDtos.Summary summary() {
        return StockLedgerDtos.Summary.of(ledger.totalsByStatus(), inventories.totals());
    }

    /** Newest first: GET /api/v1/stock-ledger/page?page=0&size=10&search=mouse */
    @GetMapping("/page")
    @Transactional(readOnly = true)
    public PageResponse<StockLedgerDtos.Response> page(@ModelAttribute PageQuery query) {
        return pagination.page(ledger, query, SORT_FIELDS, SEARCH_FIELDS, StockLedgerDtos.Response::from);
    }
}
