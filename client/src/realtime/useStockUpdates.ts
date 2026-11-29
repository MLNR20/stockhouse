import { useEffect, useRef } from 'react'
import { useAuth } from '../auth/useAuth.ts'
import { listen } from './liveConnection.ts'

/** Several records often change together (one order, many items): wait this long and reload once. */
const SETTLE_MS = 300

/**
 * Calls `onChange` when stock changes anywhere, and after a dropped connection comes back. The server sends these
 * only to people who may view inventory.
 */
export function useStockUpdates(onChange: () => void) {
  const userId = useAuth().user?.id ?? null
  const callback = useRef(onChange)
  useEffect(() => {
    callback.current = onChange
  })

  useEffect(() => {
    if (!userId) return
    let timer: ReturnType<typeof setTimeout> | undefined
    const changed = () => {
      clearTimeout(timer)
      timer = setTimeout(() => callback.current(), SETTLE_MS)
    }
    const stop = listen('/user/queue/inventory', {
      onMessage: changed,
      onConnect: (reconnected) => {
        if (reconnected) changed()
      },
    })
    return () => {
      clearTimeout(timer)
      stop()
    }
  }, [userId])
}
