import { z } from 'zod'

/** GET /api/stock-ledger/page: one shipped order line. */
export const stockLedgerEntrySchema = z.object({
  id: z.string(),
  orderId: z.string(),
  productName: z.string(),
  productActive: z.boolean(),
  /** The order's status now; the figures are those of the moment the line shipped. */
  status: z.string(),
  amount: z.number(),
  /** Counted in `soldAs`, e.g. 2 cases; null means base units. */
  unitsSold: z.number(),
  soldAs: z.string().nullable(),
  /** Counted in base units, as is remainingUnits. */
  unitsShipped: z.number(),
  remainingUnits: z.number(),
  createdAt: z.string(),
})

export type StockLedgerEntry = z.infer<typeof stockLedgerEntrySchema>

/** GET /api/stock-ledger/summary: how goods have moved, in base units. */
export const stockLedgerSummarySchema = z.object({
  unitsSold: z.number(),
  salesAmount: z.number(),
  unitsShipped: z.number(),
  unitsCameBack: z.number(),
  remainingUnits: z.number(),
  heldUnits: z.number(),
})

export type StockLedgerSummary = z.infer<typeof stockLedgerSummarySchema>
