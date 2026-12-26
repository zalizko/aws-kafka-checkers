import { Client } from '@stomp/stompjs'
import type { ErrorView, GameView } from './types'

export interface Handlers {
  onConnected: (connected: boolean) => void
  onSnapshot: (games: GameView[]) => void
  onGame: (game: GameView) => void
  onError: (error: ErrorView) => void
}

export interface Connection {
  send: (destination: string, body?: object) => boolean
  close: () => void
}

const received = (game: GameView): GameView => ({ ...game, receivedAt: Date.now() })

export function connect(playerId: string, handlers: Handlers): Connection {
  const protocol = location.protocol === 'https:' ? 'wss' : 'ws'
  const client = new Client({
    brokerURL: `${protocol}://${location.host}/ws`,
    connectHeaders: { playerId },
    reconnectDelay: 2000,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    onConnect: () => {
      client.subscribe('/user/queue/games', (message) => handlers.onGame(received(JSON.parse(message.body))))
      client.subscribe('/user/queue/errors', (message) => handlers.onError(JSON.parse(message.body)))
      const snapshot = client.subscribe('/app/games', (message) => {
        snapshot.unsubscribe()
        handlers.onSnapshot(JSON.parse(message.body).map(received))
      })
      handlers.onConnected(true)
    },
    onWebSocketClose: () => handlers.onConnected(false),
  })
  client.activate()
  return {
    send: (destination, body = {}) => {
      if (!client.connected) {
        return false
      }
      client.publish({ destination: `/app${destination}`, body: JSON.stringify(body) })
      return true
    },
    close: () => void client.deactivate(),
  }
}
