import type { ErrorView, GameStatus, GameView } from './types'

export interface State {
  games: Record<string, GameView>
  gameId: string | null
  pending: { kind: 'create' } | { kind: 'join'; gameId: string } | null
  sentAt: number | null
  error: string | null
}

export type Action =
  | { type: 'snapshot'; games: GameView[] }
  | { type: 'game'; game: GameView }
  | { type: 'error'; error: ErrorView }
  | { type: 'create' }
  | { type: 'join'; gameId: string }
  | { type: 'sent' }
  | { type: 'leave' }
  | { type: 'dismissError' }

const statusRank: Record<GameStatus, number> = { WAITING_FOR_OPPONENT: 0, IN_PROGRESS: 1, FINISHED: 2 }

function isOlder(known: GameView | undefined, game: GameView) {
  if (!known) {
    return false
  }
  return known.moveNumber > game.moveNumber
    || (known.moveNumber === game.moveNumber && statusRank[known.status] > statusRank[game.status])
}

function withGame(state: State, game: GameView): State {
  if (isOlder(state.games[game.gameId], game)) {
    return state
  }
  const games = { ...state.games, [game.gameId]: game }
  let { gameId, pending, sentAt } = state
  if (pending?.kind === 'create' && !state.games[game.gameId] && game.status === 'WAITING_FOR_OPPONENT') {
    gameId = game.gameId
    pending = null
  }
  if (pending?.kind === 'join' && pending.gameId === game.gameId) {
    pending = null
  }
  if (sentAt !== null && game.gameId === gameId && game.moveNumber > sentAt) {
    sentAt = null
  }
  return { ...state, games, gameId, pending, sentAt }
}

export function reducer(state: State, action: Action): State {
  switch (action.type) {
    case 'snapshot':
      return action.games.reduce(withGame, state)
    case 'game':
      return withGame(state, action.game)
    case 'error': {
      const { error } = action
      const joinFailed = state.pending?.kind === 'join' && state.pending.gameId === error.gameId
      return {
        ...state,
        error: error.message,
        pending: joinFailed || state.pending?.kind === 'create' ? null : state.pending,
        gameId: joinFailed ? null : state.gameId,
        sentAt: error.gameId === state.gameId ? null : state.sentAt,
      }
    }
    case 'create':
      return { ...state, pending: { kind: 'create' }, error: null }
    case 'join':
      return { ...state, pending: { kind: 'join', gameId: action.gameId }, gameId: action.gameId, error: null }
    case 'sent':
      return { ...state, sentAt: state.gameId ? state.games[state.gameId]?.moveNumber ?? null : null, error: null }
    case 'leave':
      return { ...state, gameId: null, pending: null, sentAt: null, error: null }
    case 'dismissError':
      return { ...state, error: null }
  }
}
