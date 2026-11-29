import { useMemo, useState } from 'react'
import CrudPage from '../components/CrudPage.tsx'
import type { Column } from '../components/DataTable.tsx'
import type { FieldConfig } from '../components/EntityFormModal.tsx'
import RecordName from '../components/RecordName.tsx'
import StatusBadge from '../components/StatusBadge.tsx'
import StockHistory from '../components/StockHistory.tsx'
import { useCrud } from '../hooks/useCrud.ts'
import {
  inventoryInputSchema,
  inventorySchema,
  type Inventory as InventoryRecord,
  type InventoryFormValues,
  type InventoryInput,
} from '../schemas/inventory.ts'
import { useStockUpdates } from '../realtime/useStockUpdates.ts'
import { productSchema, type Product } from '../schemas/product.ts'
import { unitOfMeasureSchema, type UnitOfMeasure } from '../schemas/unitOfMeasure.ts'
import { keptDeleted, withDeleted } from '../utils/deleted.ts'
import { humanize } from '../utils/format.ts'

const emptyValues: InventoryFormValues = {
  productId: '',
  discontinued: 'no',
  baseQuantity: '0',
  minimumThreshold: '0',
  howSoldId: '',
}

const yesNo = [
  { value: 'no', label: 'No' },
  { value: 'yes', label: 'Yes' },
]

export default function Inventory() {
  /** Goes up when stock changes anywhere, so the list reloads. */
  const [changes, setChanges] = useState(0)
  useStockUpdates(() => setChanges((n) => n + 1))
  const [history, setHistory] = useState<InventoryRecord | null>(null)
  // Only used to name and offer products and units, so a failure here just leaves the dropdowns empty.
  const { items: products } = useCrud<Product>('/api/products', { schema: productSchema })
  const { items: units } = useCrud<UnitOfMeasure>('/api/how-sold', { schema: unitOfMeasureSchema })

  const columns = useMemo<Column<InventoryRecord>[]>(
    () => [
      {
        key: 'product',
        header: 'Product',
        render: (row) => <RecordName name={row.productName} active={row.productActive} />,
        searchValue: (row) => row.productName,
      },
      {
        key: 'status',
        header: 'Status',
        render: (row) => <StatusBadge status={row.status} />,
        searchValue: (row) => humanize(row.status),
      },
      {
        key: 'baseQuantity',
        header: 'Available',
        render: (row) => (
          <span className={row.belowMinimum ? 'font-semibold text-red-600' : undefined}>
            {row.baseQuantity.toLocaleString()}
            {row.belowMinimum && <span className="ml-2 text-xs font-medium">low</span>}
          </span>
        ),
        searchValue: (row) => row.baseQuantity,
      },
      {
        key: 'heldQuantity',
        header: 'On hold',
        render: (row) => (row.heldQuantity > 0 ? row.heldQuantity.toLocaleString() : '—'),
        searchValue: (row) => row.heldQuantity,
      },
      {
        key: 'minimumThreshold',
        header: 'Minimum',
        render: (row) => row.minimumThreshold.toLocaleString(),
        searchValue: (row) => row.minimumThreshold,
      },
      {
        key: 'howSold',
        header: 'Sold as',
        render: (row) => <RecordName name={row.howSoldName} active={row.howSoldActive} />,
        searchValue: (row) => row.howSoldName,
      },
    ],
    [],
  )

  const fields = (editing: InventoryRecord | null): FieldConfig<InventoryFormValues>[] => [
    {
      name: 'productId',
      label: 'Product',
      type: 'select',
      placeholder: 'Select a product',
      options: [
        ...products.map((p) => ({ value: p.id, label: p.name })),
        ...(editing ? keptDeleted(editing.productId, editing.productName, editing.productActive) : []),
      ],
    },
    { name: 'baseQuantity', label: 'Available quantity (base units)', type: 'number' },
    { name: 'minimumThreshold', label: 'Minimum threshold', type: 'number' },
    { name: 'discontinued', label: 'Discontinued', type: 'select', placeholder: 'Yes or no', options: yesNo },
    {
      name: 'howSoldId',
      label: 'How sold',
      type: 'select',
      placeholder: 'Not set',
      options: withDeleted(
        units.map((u) => ({ value: u.id, label: u.name })),
        ...(editing ? [{ id: editing.howSoldId, name: editing.howSoldName, active: editing.howSoldActive }] : []),
      ),
    },
  ]

  return (
    <>
      <CrudPage<InventoryRecord, InventoryFormValues, InventoryInput>
        refreshKey={changes}
        rowActions={(row) => (
          <button
            type="button"
            onClick={() => setHistory(row)}
            className="text-sm font-medium text-slate-700 hover:underline"
          >
            History
          </button>
        )}
        title="Inventory"
        subtitle="Stock for each product. The status follows the quantity: warning at the minimum or below, danger at half of it or less."
      singular="inventory record"
      resource="/api/inventory"
      schema={inventorySchema}
      columns={columns}
      fields={fields}
      inputSchema={inventoryInputSchema}
      emptyValues={emptyValues}
      toFormValues={(row) => ({
        productId: row.productId,
        discontinued: row.status === 'DISCONTINUED' ? 'yes' : 'no',
        baseQuantity: String(row.baseQuantity),
        minimumThreshold: String(row.minimumThreshold),
        howSoldId: row.howSoldId ?? '',
      })}
      itemName={(row) => row.productName}
      permissionResource="inventory"
      searchPlaceholder="Search inventory…"
      />
      <StockHistory record={history} onClose={() => setHistory(null)} />
    </>
  )
}
