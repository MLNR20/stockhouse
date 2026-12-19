import { useMemo, useState } from 'react'
import { Link } from 'react-router-dom'
import CrudPage from '../components/CrudPage.tsx'
import type { Column } from '../components/DataTable.tsx'
import type { FieldConfig } from '../components/EntityFormModal.tsx'
import RecordName from '../components/RecordName.tsx'
import StatusBadge from '../components/StatusBadge.tsx'
import { useCrud } from '../hooks/useCrud.ts'
import {
  isEditableOrder,
  orderInputSchema,
  orderSchema,
  type Order,
  type OrderFormValues,
  type OrderInput,
} from '../schemas/order.ts'
import { useStockUpdates } from '../realtime/useStockUpdates.ts'
import { customerLookupSchema, type CustomerLookup } from '../schemas/shipment.ts'
import { keptDeleted } from '../utils/deleted.ts'
import { formatDate, formatMoney, humanize, shortId, titleCase } from '../utils/format.ts'

const emptyValues: OrderFormValues = { customerId: '', totalPrice: '', targetDeliveryDate: '', status: 'PENDING' }

export default function Orders() {
  // A status change moves stock, so this also catches orders changed elsewhere.
  const [changes, setChanges] = useState(0)
  useStockUpdates(() => setChanges((n) => n + 1))

  // Only used to offer customers, so a failure here just leaves the dropdown empty.
  const { items: customers } = useCrud<CustomerLookup>('/api/customers', { schema: customerLookupSchema })

  const columns = useMemo<Column<Order>[]>(
    () => [
      {
        key: 'order',
        header: 'Order',
        render: (o) => `#${shortId(o.id)}`,
        searchValue: (o) => shortId(o.id),
      },
      {
        key: 'customer',
        header: 'Customer',
        render: (o) => <RecordName name={o.customerName} active={o.customerActive} />,
        searchValue: (o) => o.customerName,
      },
      {
        key: 'totalPrice',
        header: 'Total',
        render: (o) => formatMoney(o.totalPrice),
        searchValue: (o) => o.totalPrice,
      },
      {
        key: 'targetDeliveryDate',
        header: 'Delivery date',
        render: (o) => formatDate(o.targetDeliveryDate),
        searchValue: (o) => formatDate(o.targetDeliveryDate),
      },
      {
        key: 'status',
        header: 'Status',
        render: (o) => <StatusBadge status={o.status} />,
        searchValue: (o) => humanize(o.status),
      },
    ],
    [],
  )

  const allFields = (editing: Order | null): FieldConfig<OrderFormValues>[] => [
    {
      name: 'customerId',
      label: 'Customer',
      type: 'select',
      placeholder: 'Select a customer',
      options: [
        ...customers.map((c) => ({ value: c.id, label: `${c.firstName} ${c.lastName}` })),
        ...(editing ? keptDeleted(editing.customerId, editing.customerName, editing.customerActive) : []),
      ],
    },
    { name: 'totalPrice', label: 'Total price (₱)' },
    { name: 'targetDeliveryDate', label: 'Target delivery date', type: 'date' },
    {
      name: 'status',
      label: 'Status',
      type: 'select',
      placeholder: 'Select a status',
      // Only the order's own status and the ones it may move to.
      options: (editing ? [editing.status, ...editing.nextStatuses] : []).map((status) => ({
        value: status,
        label: titleCase(status),
      })),
    },
  ]

  // A shipped or closed order is read-only: the form offers its status and nothing else.
  const fields = (editing: Order | null) =>
    allFields(editing).filter((field) => !editing || isEditableOrder(editing) || field.name === 'status')

  return (
    <CrudPage<Order, OrderFormValues, OrderInput>
      title="Orders"
      refreshKey={changes}
      addTo="/orders/new"
      subtitle="Customer orders: what they cost, when they are due and where they stand."
      rowActions={(o) => (
        <Link to={`/orders/${o.id}`} className="text-sm font-medium text-slate-700 hover:underline">
          Details
        </Link>
      )}
      singular="order"
      resource="/api/orders"
      schema={orderSchema}
      columns={columns}
      fields={fields}
      inputSchema={orderInputSchema}
      emptyValues={emptyValues}
      toFormValues={(o) => ({
        customerId: o.customerId,
        totalPrice: o.totalPrice.toFixed(2),
        targetDeliveryDate: o.targetDeliveryDate,
        status: o.status,
      })}
      itemName={(o) => `order #${shortId(o.id)}`}
      permissionResource="orders"
      canEditRow={(o) => isEditableOrder(o) || o.nextStatuses.length > 0}
      canDeleteRow={isEditableOrder}
      searchPlaceholder="Search orders…"
    />
  )
}
