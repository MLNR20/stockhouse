import { useCallback, useEffect, useState } from 'react'
import { api } from '../api.ts'
import { useAuth } from '../auth/useAuth.ts'
import { listen } from '../realtime/liveConnection.ts'
import {
  notificationPageSchema,
  notificationSchema,
  unreadCountSchema,
  type AppNotification,
} from '../schemas/notification.ts'

/** How many notifications the bell keeps in memory. */
const MAX_ITEMS = 50

/**
 * The signed-in user's notifications: loaded over REST, then kept live over STOMP/WebSocket
 * (subscribed to /user/queue/notifications). Does nothing while signed out.
 */
export function useNotifications() {
  const { isAuthenticated, user } = useAuth()
  const userId = user?.id ?? null

  const [items, setItems] = useState<AppNotification[]>([])
  const [unread, setUnread] = useState(0)
  const [loading, setLoading] = useState(false)
  const [connected, setConnected] = useState(false)

  const reload = useCallback(async () => {
    setLoading(true)
    try {
      const [page, count] = await Promise.all([
        api.get('/api/notifications/page', { params: { size: MAX_ITEMS } }),
        api.get('/api/notifications/unread-count'),
      ])
      setItems(notificationPageSchema.parse(page.data).items)
      setUnread(unreadCountSchema.parse(count.data).count)
    } catch {
      // Keep what we have; the next reload (reconnect or opening the bell) tries again.
    } finally {
      setLoading(false)
    }
  }, [])

  // Live updates. Re-subscribed when the signed-in user changes so one user never sees another's feed.
  useEffect(() => {
    if (!isAuthenticated) {
      setItems([])
      setUnread(0)
      setConnected(false)
      return
    }

    const stop = listen('/user/queue/notifications', {
      onMessage: (body) => {
        const parsed = notificationSchema.safeParse(JSON.parse(body))
        if (!parsed.success) return
        const incoming = parsed.data
        setItems((prev) => [incoming, ...prev.filter((n) => n.id !== incoming.id)].slice(0, MAX_ITEMS))
        if (!incoming.read) setUnread((count) => count + 1)
      },
      onConnect: () => {
        setConnected(true)
        void reload() // catch anything missed while disconnected
      },
      onDisconnect: () => setConnected(false),
    })
    return () => {
      setConnected(false)
      stop()
    }
  }, [isAuthenticated, userId, reload])

  const markRead = useCallback(
    async (id: string) => {
      const target = items.find((n) => n.id === id)
      if (!target || target.read) return
      // Optimistic: update now, roll back by reloading if the server says no.
      setItems((prev) => prev.map((n) => (n.id === id ? { ...n, read: true } : n)))
      setUnread((count) => Math.max(0, count - 1))
      try {
        await api.put(`/api/notifications/${id}/read`)
      } catch {
        void reload()
      }
    },
    [items, reload],
  )

  const markAllRead = useCallback(async () => {
    setItems((prev) => prev.map((n) => ({ ...n, read: true })))
    setUnread(0)
    try {
      await api.put('/api/notifications/read-all')
    } catch {
      void reload()
    }
  }, [reload])

  return { items, unread, loading, connected, reload, markRead, markAllRead }
}
