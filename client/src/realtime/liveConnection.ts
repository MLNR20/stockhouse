import { Client, type StompSubscription } from '@stomp/stompjs'
import { API_URL, ensureFreshAccessToken } from '../api.ts'

/**
 * One STOMP-over-WebSocket connection to the server (Java's counterpart of SignalR), shared by everything that
 * listens for live updates. It opens with the first listener and closes with the last.
 */

export type LiveListener = {
  /** A message sent to the listener's destination. */
  onMessage: (body: string) => void
  /** The connection is up. `reconnected` means it had dropped, so messages may have been missed. */
  onConnect?: (reconnected: boolean) => void
  onDisconnect?: () => void
}

/** http://host -> ws://host, https://host -> wss://host */
const WS_URL = `${API_URL.replace(/^http/, 'ws')}/ws`

const listeners = new Map<string, Set<LiveListener>>()
const subscriptions = new Map<string, StompSubscription>()
let client: Client | null = null

const everyListener = () => [...listeners.values()].flatMap((set) => [...set])

function subscribe(destination: string) {
  if (!client?.connected || subscriptions.has(destination)) return
  subscriptions.set(
    destination,
    client.subscribe(destination, (message) => listeners.get(destination)?.forEach((l) => l.onMessage(message.body))),
  )
}

function open() {
  let connectedBefore = false
  const next = new Client({
    brokerURL: WS_URL,
    reconnectDelay: 5000,
    // The JWT goes in the STOMP CONNECT frame (browsers cannot set headers on a WebSocket handshake). Fetch a
    // fresh one on every (re)connect so an expired token never loops.
    beforeConnect: async () => {
      const token = await ensureFreshAccessToken()
      next.connectHeaders = token ? { Authorization: `Bearer ${token}` } : {}
    },
    onConnect: () => {
      subscriptions.clear()
      listeners.forEach((_, destination) => subscribe(destination))
      everyListener().forEach((l) => l.onConnect?.(connectedBefore))
      connectedBefore = true
    },
    onWebSocketClose: () => {
      subscriptions.clear()
      everyListener().forEach((l) => l.onDisconnect?.())
    },
  })
  client = next
  next.activate()
}

/** Starts listening to a destination such as '/user/queue/inventory'. Returns the function that stops. */
export function listen(destination: string, listener: LiveListener): () => void {
  let set = listeners.get(destination)
  if (!set) listeners.set(destination, (set = new Set()))
  set.add(listener)

  if (!client) open()
  else if (client.connected) {
    subscribe(destination)
    listener.onConnect?.(false)
  }

  return () => {
    set.delete(listener)
    if (set.size > 0) return
    listeners.delete(destination)
    subscriptions.get(destination)?.unsubscribe()
    subscriptions.delete(destination)
    if (listeners.size === 0) {
      void client?.deactivate()
      client = null
      subscriptions.clear()
    }
  }
}
