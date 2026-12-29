import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api.ts'
import { StatCard, StatIcon } from '../components/AnalyticsWidgets.tsx'
import DataTable, { type Column } from '../components/DataTable.tsx'
import RecordName from '../components/RecordName.tsx'
import { CardsSkeleton } from '../components/Skeleton.tsx'
import StatusBadge from '../components/StatusBadge.tsx'
import { usePagedCrud } from '../hooks/usePagedCrud.ts'
import { useStockUpdates } from '../realtime/useStockUpdates.ts'
import {
  stockLedgerEntrySchema,
  stockLedgerSummarySchema,
  type StockLedgerEntry,
  type StockLedgerSummary,
} from '../schemas/stockLedger.ts'
import { apiErrorMessage } from '../utils/apiError.ts'
import { formatDateTime, formatMoney, shortId } from '../utils/format.ts'

const columns: Column<StockLedgerEntry>[] = [
  { key: 'createdAt', header: 'Shipped on', render: (row) => formatDateTime(row.createdAt) },
  {
    key: 'orderId',
    header: 'Order',
    render: (row) => (
      <Link to={`/orders/${row.orderId}`} className="text-blue-600 hover:underline">
        <code className="text-xs">{shortId(row.orderId)}</code>
      </Link>
    ),
  },
  {
    key: 'productName',
    header: 'Product',
    render: (row) => <RecordName name={row.productName} active={row.productActive} />,
  },
  { key: 'status', header: 'Status', render: (row) => <StatusBadge status={row.status} /> },
  { key: 'amount', header: 'Amount', render: (row) => formatMoney(row.amount) },
  {
    key: 'unitsSold',
    header: 'Units sold',
    render: (row) => (row.soldAs ? `${row.unitsSold} ${row.soldAs}` : row.unitsSold),
  },
  { key: 'unitsShipped', header: 'Units shipped' },
  { key: 'remainingUnits', header: 'Remaining units' },
]

/** Every shipped order line, with totals of how goods have moved (read-only). */
export default function StockLedger() {
  const { items, loading, error, reload, paging } = usePagedCrud<StockLedgerEntry, never>(
    '/api/stock-ledger',
    stockLedgerEntrySchema,
  )

  const [summary, setSummary] = useState<StockLedgerSummary | null>(null)
  const [summaryError, setSummaryError] = useState<string | null>(null)

  const loadSummary = useCallback(async () => {
    setSummaryError(null)
    try {
      const { data } = await api.get('/api/stock-ledger/summary')
      setSummary(stockLedgerSummarySchema.parse(data))
    } catch (err) {
      setSummaryError(apiErrorMessage(err))
    }
  }, [])

  useEffect(() => {
    void loadSummary()
  }, [loadSummary])

  const refresh = () => {
    void loadSummary()
    void reload()
  }
  useStockUpdates(refresh)

  return (
    <div>
      <div className="mb-6 flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <h1 className="text-2xl font-bold">Stock Ledger</h1>
          <p className="mt-1 text-[1.175rem] text-slate-500">What has been sold and shipped, and what is left.</p>
        </div>
        <button
          type="button"
          onClick={refresh}
          disabled={loading}
          className="shrink-0 rounded-md border border-slate-300 px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-100 disabled:opacity-50"
        >
          {loading ? 'Refreshing…' : 'Refresh'}
        </button>
      </div>

      <div className="space-y-4">
        {(error ?? summaryError) && (
          <p role="alert" className="rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
            {error ?? summaryError}
          </p>
        )}

        {!summary && !summaryError && <CardsSkeleton cards={3} />}

        {summary && (
          <div className="grid gap-4 sm:grid-cols-3">
            <StatCard
              label="Units sold"
              value={summary.unitsSold}
              hint={`${formatMoney(summary.salesAmount)} in sales`}
              icon={
                <StatIcon>
                  <path d="M3 17l6-6 4 4 8-8M15 7h6v6" />
                </StatIcon>
              }
            />
            <StatCard
              label="Units shipped"
              value={summary.unitsShipped}
              hint={`${summary.unitsCameBack} came back (returned or cancelled)`}
              icon={
                <StatIcon>
                  <path d="M1 4h13v12H1zM14 9h4l4 4v3h-8M6 20a2 2 0 100-4 2 2 0 000 4zM18 20a2 2 0 100-4 2 2 0 000 4z" />
                </StatIcon>
              }
            />
            <StatCard
              label="Remaining units"
              value={summary.remainingUnits}
              hint={`Available now, plus ${summary.heldUnits} on hold`}
              icon={
                <StatIcon>
                  <path d="M21 8l-9-5-9 5 9 5 9-5zM3 8v8l9 5 9-5V8M12 13v8" />
                </StatIcon>
              }
            />
          </div>
        )}

        <DataTable
          columns={columns}
          data={items}
          rowKey={(row) => row.id}
          loading={loading}
          server={paging}
          searchPlaceholder="Search ledger…"
          emptyMessage="Nothing has shipped since the ledger started."
        />
      </div>
    </div>
  )
}
