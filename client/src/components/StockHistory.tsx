import { useCallback, useEffect, useState } from 'react'
import { z } from 'zod'
import { api } from '../api.ts'
import { useStockUpdates } from '../realtime/useStockUpdates.ts'
import { MOVEMENT_LABELS, movementSchema, type Inventory, type Movement } from '../schemas/inventory.ts'
import { apiErrorMessage } from '../utils/apiError.ts'
import { formatDateTime, shortId } from '../utils/format.ts'
import Modal from './Modal.tsx'
import { ListSkeleton } from './Skeleton.tsx'

const signed = (n: number) => (n > 0 ? `+${n.toLocaleString()}` : n.toLocaleString())

function History({ record }: { record: Inventory }) {
  const [movements, setMovements] = useState<Movement[] | null>(null)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(async () => {
    try {
      const { data } = await api.get(`/api/inventory/${record.id}/movements`)
      setMovements(z.array(movementSchema).parse(data))
      setError(null)
    } catch (err) {
      setError(apiErrorMessage(err))
    }
  }, [record.id])

  useEffect(() => {
    void load()
  }, [load])
  useStockUpdates(() => void load())

  if (error) return <p className="text-sm text-red-700">{error}</p>
  if (!movements) return <ListSkeleton />
  if (movements.length === 0) return <p className="text-sm text-slate-500">No stock changes recorded yet.</p>

  return (
    <div className="overflow-x-auto">
      <table className="w-full text-left text-sm">
        <thead className="text-xs uppercase text-slate-500">
          <tr>
            <th className="py-2 pr-4 font-medium">When</th>
            <th className="py-2 pr-4 font-medium">What happened</th>
            <th className="py-2 pr-4 font-medium">Available</th>
            <th className="py-2 pr-4 font-medium">On hold</th>
            <th className="py-2 font-medium">By</th>
          </tr>
        </thead>
        <tbody>
          {movements.map((m) => (
            <tr key={m.id} className="border-t border-slate-100 align-top">
              <td className="py-2 pr-4 text-slate-500">{formatDateTime(m.createdAt)}</td>
              <td className="py-2 pr-4">
                {MOVEMENT_LABELS[m.type] ?? m.type}
                {(m.orderId ?? m.reorderId) && (
                  <span className="block text-xs text-slate-400">
                    {m.orderId ? `Order #${shortId(m.orderId)}` : `Reorder #${shortId(m.reorderId ?? '')}`}
                  </span>
                )}
              </td>
              <td className="py-2 pr-4">
                {m.availableChange !== 0 && <span className="mr-1 font-medium">{signed(m.availableChange)}</span>}
                <span className="text-slate-500">→ {m.availableAfter.toLocaleString()}</span>
              </td>
              <td className="py-2 pr-4">
                {m.heldChange !== 0 && <span className="mr-1 font-medium">{signed(m.heldChange)}</span>}
                <span className="text-slate-500">→ {m.heldAfter.toLocaleString()}</span>
              </td>
              <td className="py-2">{m.performedByName}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

/** The stock history of one inventory record, in a dialog. */
export default function StockHistory({ record, onClose }: { record: Inventory | null; onClose: () => void }) {
  return (
    <Modal open={record !== null} title={`Stock history: ${record?.productName ?? ''}`} onClose={onClose} size="xl">
      {record && <History key={record.id} record={record} />}
    </Modal>
  )
}
