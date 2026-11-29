import { useCallback, useEffect, useState } from 'react'
import axios from 'axios'
import { Link, useParams } from 'react-router-dom'
import { api, ifVersion } from '../api.ts'
import { usePermissions } from '../auth/usePermissions.ts'
import OrderLines from '../components/OrderLines.tsx'
import RecordName from '../components/RecordName.tsx'
import StatusBadge from '../components/StatusBadge.tsx'
import { useCrud } from '../hooks/useCrud.ts'
import { useStockUpdates } from '../realtime/useStockUpdates.ts'
import { orderSchema, type Order } from '../schemas/order.ts'
import { productSchema, type Product } from '../schemas/product.ts'
import { unitOfMeasureSchema, type UnitOfMeasure } from '../schemas/unitOfMeasure.ts'
import { apiErrorMessage } from '../utils/apiError.ts'
import { formatDate, formatDateTime, formatMoney, shortId } from '../utils/format.ts'
import { DetailSkeleton } from '../components/Skeleton.tsx'

type LoadState = 'loading' | 'ready' | 'missing' | 'error'

const PRIMARY = 'bg-blue-600 text-white hover:bg-blue-700'
const PLAIN = 'border border-slate-300 text-slate-700 hover:bg-slate-100'
const WARN = 'border border-amber-400 text-amber-800 hover:bg-amber-50'
const DANGER = 'border border-red-300 text-red-700 hover:bg-red-50'

/** The button that moves an order to `next`, and what to ask before doing it (null asks nothing). */
function action(order: Order, next: string): { label: string; style: string; question: string | null } {
  const moves = order.stockState !== 'UNTRACKED'
  const say = (question: string, stock: string) => (moves ? `${question} ${stock}` : question)
  switch (next) {
    case 'CONFIRMED':
      return { label: 'Confirm order', style: PRIMARY, question: null }
    case 'PENDING':
      return { label: 'Back to pending', style: PLAIN, question: null }
    case 'SHIPPED':
      return order.status === 'RETURNED'
        ? { label: 'Resend', style: PRIMARY, question: say('Send this order out again?', 'The goods on hold are used.') }
        : { label: 'Ship', style: PRIMARY, question: say('Ship this order?', 'Its items are taken out of stock.') }
    case 'DELIVERED':
      return { label: 'Mark delivered', style: PRIMARY, question: null }
    case 'RETURNED':
      return {
        label: 'Mark returned',
        style: WARN,
        question: say(
          'Mark this order as returned?',
          'The goods are put on hold until the order is resent or cancelled.',
        ),
      }
    default: {
      const stock =
        order.status === 'SHIPPED'
          ? 'Its items are added back to stock.'
          : order.status === 'RETURNED'
            ? 'The goods on hold become available again.'
            : ''
      return {
        label: 'Cancel order',
        style: DANGER,
        question: say('Cancel this order? It cannot be changed afterwards.', stock),
      }
    }
  }
}

/** One order on its own page: a summary, buttons that move it along, then its items. */
export default function OrderDetail() {
  const { orderId } = useParams()
  const { can } = usePermissions()

  // Only used to name and offer products and units, so a failure here just leaves the dropdowns empty.
  const { items: products } = useCrud<Product>('/api/products', { schema: productSchema })
  const { items: units } = useCrud<UnitOfMeasure>('/api/how-sold', { schema: unitOfMeasureSchema })

  const [order, setOrder] = useState<Order | null>(null)
  const [state, setState] = useState<LoadState>('loading')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(async () => {
    try {
      const { data } = await api.get(`/api/orders/${orderId}`)
      setOrder(orderSchema.parse(data))
      setState('ready')
    } catch (err) {
      setState(axios.isAxiosError(err) && err.response?.status === 404 ? 'missing' : 'error')
    }
  }, [orderId])

  useEffect(() => {
    setState('loading')
    setError(null)
    void load()
  }, [load])
  // A shipment or another person may have moved the order on.
  useStockUpdates(() => void load())

  async function changeStatus(current: Order, next: string) {
    const { question } = action(current, next)
    if (question && !window.confirm(question)) return
    setBusy(true)
    setError(null)
    try {
      await api.put(
        `/api/orders/${current.id}`,
        {
          customerId: current.customerId,
          totalPrice: current.totalPrice,
          targetDeliveryDate: current.targetDeliveryDate,
          status: next,
        },
        ifVersion(current.version),
      )
    } catch (err) {
      setError(apiErrorMessage(err)) // e.g. which products are short
    } finally {
      await load()
      setBusy(false)
    }
  }

  const back = (
    <Link to="/orders" className="text-sm font-medium text-blue-600 hover:underline">
      ← Back to orders
    </Link>
  )

  if (state !== 'ready' || !order || order.id !== orderId) {
    return (
      <div className="rounded-lg border border-slate-200 bg-white p-8">
        {back}
        {state === 'loading' || state === 'ready' ? (
          <DetailSkeleton />
        ) : (
          <p className="mt-6 text-slate-600">
            {state === 'missing' && 'This order does not exist (it may have been deleted).'}
            {state === 'error' && 'Could not load this order. Please try again.'}
          </p>
        )}
      </div>
    )
  }

  const customerName = <RecordName name={order.customerName} active={order.customerActive} />

  return (
    <div className="rounded-lg border border-slate-200 bg-white p-8">
      {back}

      <div className="mb-6 mt-4 flex flex-col gap-3 sm:flex-row sm:items-start sm:justify-between">
        <div>
          <h1 className="text-2xl font-bold">Order #{shortId(order.id)}</h1>
          <p className="mt-1 text-[1.175rem] text-slate-500">{customerName}</p>
        </div>
        <StatusBadge status={order.status} />
      </div>

      {order.stockState === 'ON_HOLD' && (
        <p className="mb-4 rounded-md border border-amber-200 bg-amber-50 px-4 py-3 text-sm text-amber-800">
          Returned: the items are on hold and cannot be sold. Resend the order, or cancel it to make them available
          again.
        </p>
      )}
      {order.stockState === 'UNTRACKED' && (
        <p className="mb-4 rounded-md border border-slate-200 bg-slate-50 px-4 py-3 text-sm text-slate-600">
          This order shipped before stock was tracked, so changing it does not change stock.
        </p>
      )}

      <hr className="border-slate-200" />
      <dl className="grid grid-cols-2 gap-4 py-5 text-sm sm:grid-cols-4">
        <div>
          <dt className="text-slate-500">Customer</dt>
          <dd className="mt-1 font-medium text-slate-900">{customerName}</dd>
        </div>
        <div>
          <dt className="text-slate-500">Delivery date</dt>
          <dd className="mt-1 font-medium text-slate-900">{formatDate(order.targetDeliveryDate)}</dd>
        </div>
        <div>
          <dt className="text-slate-500">Order total</dt>
          <dd className="mt-1 font-medium text-slate-900">{formatMoney(order.totalPrice)}</dd>
        </div>
        <div>
          <dt className="text-slate-500">Created / updated</dt>
          <dd className="mt-1 font-medium text-slate-900">
            {formatDateTime(order.createdAt)}
            <span className="block text-xs font-normal text-slate-400">
              {order.updatedAt ? `updated ${formatDateTime(order.updatedAt)}` : 'not edited yet'}
            </span>
          </dd>
        </div>
      </dl>
      <hr className="mb-8 border-slate-200" />

      <OrderLines key={order.id} order={order} products={products} units={units} canEdit={can('orders:update')} />

      {(error || (can('orders:update') && order.nextStatuses.length > 0)) && (
        <hr className="mt-6 border-slate-200" />
      )}

      {/* Moving the order along comes last, after its items; a refusal is shown next to the buttons. */}
      {error && (
        <p role="alert" className="mt-6 rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700">
          {error}
        </p>
      )}
      {can('orders:update') && order.nextStatuses.length > 0 && (
        <div className="mt-6 flex flex-wrap justify-end gap-3">
          {order.nextStatuses.map((next) => {
            const { label, style } = action(order, next)
            return (
              <button
                key={next}
                type="button"
                disabled={busy}
                onClick={() => void changeStatus(order, next)}
                className={`rounded-md px-4 py-2 text-sm font-medium disabled:opacity-50 ${style}`}
              >
                {label}
              </button>
            )
          })}
        </div>
      )}
    </div>
  )
}
