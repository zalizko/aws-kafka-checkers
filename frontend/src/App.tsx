import { useEffect, useReducer, useRef, useState } from 'react'
import Board from './Board'
import { connect, type Connection } from './connection'
import { reducer } from './state'
import * as storage from './storage'
import type { FinishReason, GameView, Side } from './types'

const sideName = (side: Side) => (side === 'WHITE' ? 'white' : 'black')

function finishText(reason: FinishReason | null, won: boolean) {
  switch (reason) {
    case 'RESIGNATION':
      return won ? 'Your opponent resigned.' : 'You resigned.'
    case 'TIMEOUT':
      return won ? 'Your opponent ran out of time.' : 'You ran out of time.'
    case 'AGREEMENT':
      return 'Both players agreed.'
    case 'REPETITION':
      return 'The same position occurred three times.'
    case 'KING_MOVES':
      return '15 moves with kings only, without a capture.'
    case 'THREE_KINGS':
      return 'Three kings did not catch the lone king in 15 moves.'
    default:
      return won ? 'Your opponent has no moves left.' : 'You have no moves left.'
  }
}

export default function App() {
  const [playerId, setPlayerId] = useState<string | null>(null)
  const [connected, setConnected] = useState(false)
  const [startupError, setStartupError] = useState<string | null>(null)
  const [state, dispatch] = useReducer(reducer, {
    games: {},
    gameId: storage.loadGameId(),
    pending: null,
    sentAt: null,
    error: null,
  })
  const connection = useRef<Connection | null>(null)

  useEffect(() => {
    storage.loadPlayerId().then(setPlayerId, (e: Error) => setStartupError(e.message))
  }, [])

  useEffect(() => {
    if (!playerId) {
      return
    }
    const current = connect(playerId, {
      onConnected: setConnected,
      onSnapshot: (games) => dispatch({ type: 'snapshot', games }),
      onGame: (game) => dispatch({ type: 'game', game }),
      onError: (error) => dispatch({ type: 'error', error }),
    })
    connection.current = current
    return () => current.close()
  }, [playerId])

  useEffect(() => {
    storage.saveGameId(state.gameId)
    if (state.gameId && playerId && state.games[state.gameId]) {
      storage.rememberGame({ gameId: state.gameId, playerId })
    }
  }, [state.gameId, state.games, playerId])

  const send = (destination: string, body?: object) => {
    if (!connection.current?.send(destination, body)) {
      const message = 'No connection to the server. Try again in a moment.'
      dispatch({ type: 'error', error: { gameId: state.gameId, reason: 'UNAVAILABLE', message } })
    }
  }
  const game = state.gameId ? state.games[state.gameId] : undefined

  let screen
  if (startupError) {
    screen = <p className="error">{startupError}</p>
  } else if (!playerId || (!connected && !game)) {
    screen = <p className="muted">Connecting…</p>
  } else if (!state.gameId || state.pending?.kind === 'create') {
    screen = (
      <Home
        busy={state.pending !== null}
        onCreate={(name) => {
          dispatch({ type: 'create' })
          send('/games/create', { playerName: name })
        }}
        onJoin={(name, gameId) => {
          dispatch({ type: 'join', gameId })
          send(`/games/${gameId}/join`, { playerName: name })
        }}
        onResume={(recent) => {
          storage.adoptPlayerId(recent.playerId)
          storage.saveGameId(recent.gameId)
          location.reload()
        }}
      />
    )
  } else if (!game) {
    screen = (
      <div className="panel">
        <p className="muted">{state.pending ? 'Joining' : 'Loading'} game {state.gameId}…</p>
        <button onClick={() => dispatch({ type: 'leave' })}>Back to start</button>
      </div>
    )
  } else if (game.status === 'WAITING_FOR_OPPONENT') {
    screen = <Waiting game={game} onLeave={() => dispatch({ type: 'leave' })} />
  } else {
    screen = (
      <Play
        game={game}
        sent={state.sentAt !== null}
        connected={connected}
        onMove={(move) => {
          dispatch({ type: 'sent' })
          send(`/games/${game.gameId}/move`, { move })
        }}
        onResign={() => {
          if (confirm('Resign this game?')) {
            send(`/games/${game.gameId}/resign`)
          }
        }}
        onDraw={(action) => send(`/games/${game.gameId}/draw/${action}`)}
        onLeave={() => {
          storage.forgetGame(game.gameId)
          dispatch({ type: 'leave' })
        }}
      />
    )
  }

  return (
    <main className="app">
      <h1>Checkers on Kafka</h1>
      {state.error && (
        <p className="error" role="alert" onClick={() => dispatch({ type: 'dismissError' })}>
          {state.error}
        </p>
      )}
      {screen}
    </main>
  )
}

function Home({ busy, onCreate, onJoin, onResume }: {
  busy: boolean
  onCreate: (name: string) => void
  onJoin: (name: string, gameId: string) => void
  onResume: (recent: storage.RecentGame) => void
}) {
  const [name, setName] = useState(storage.loadName())
  const [gameId, setGameId] = useState(new URLSearchParams(location.search).get('game') ?? '')
  const playerName = name.trim()
  const recent = storage.recentGames()

  const withName = (action: () => void) => () => {
    storage.saveName(playerName)
    action()
  }

  return (
    <div className="panel">
      <label>
        Your name
        <input value={name} maxLength={30} onChange={(e) => setName(e.target.value)} autoFocus />
      </label>
      <button disabled={busy || !playerName} onClick={withName(() => onCreate(playerName))}>
        {busy ? 'Creating…' : 'Play'}
      </button>
      <div className="join">
        <input
          aria-label="Game ID"
          placeholder="Game ID, e.g. K7F2QX"
          value={gameId}
          maxLength={6}
          onChange={(e) => setGameId(e.target.value.toUpperCase())}
        />
        <button disabled={busy || !playerName || gameId.length !== 6} onClick={withName(() => onJoin(playerName, gameId))}>
          Join
        </button>
      </div>
      {recent.length > 0 && (
        <div className="recent">
          <p className="muted">Earlier games in this browser</p>
          {recent.map((game) => (
            <button key={game.gameId} className="link" onClick={() => onResume(game)}>
              Resume {game.gameId}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}

function Waiting({ game, onLeave }: { game: GameView; onLeave: () => void }) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    await navigator.clipboard.writeText(game.gameId)
    setCopied(true)
  }
  return (
    <div className="panel">
      <p>Send this game ID to your opponent:</p>
      <p className="game-id" data-testid="game-id">{game.gameId}</p>
      <button onClick={copy}>{copied ? 'Copied' : 'Copy'}</button>
      <p className="muted">Waiting for an opponent… You play white and move first.</p>
      <button className="link" onClick={onLeave}>Back to start</button>
    </div>
  )
}

function Play({ game, sent, connected, onMove, onResign, onDraw, onLeave }: {
  game: GameView
  sent: boolean
  connected: boolean
  onMove: (move: string) => void
  onResign: () => void
  onDraw: (action: 'offer' | 'accept' | 'decline') => void
  onLeave: () => void
}) {
  const finished = game.status === 'FINISHED'
  const myTurn = !finished && game.turn === game.you
  const mustCapture = myTurn && game.legalMoves.some((move) => move.includes(':'))
  const offeredToMe = !finished && game.drawOfferedBy !== null && game.drawOfferedBy !== game.you
  const offeredByMe = !finished && game.drawOfferedBy === game.you

  let status
  if (finished) {
    const draw = game.winner === null
    const won = game.winner === game.you
    const outcome = draw ? 'Draw.' : won ? 'You won!' : 'You lost.'
    status = (
      <p className={`status ${draw ? 'draw' : won ? 'won' : 'lost'}`} data-testid="result">
        {outcome} {finishText(game.finishReason, won)}
      </p>
    )
  } else if (!connected) {
    status = <p className="status">Reconnecting…</p>
  } else if (sent) {
    status = <p className="status">Move sent…</p>
  } else if (myTurn) {
    status = <p className="status mine">Your move{mustCapture ? ': you must capture' : ''} <Clock game={game} /></p>
  } else {
    status = <p className="status">Opponent's move <Clock game={game} /></p>
  }

  return (
    <div className="play">
      <p className="players">
        {game.whiteName} (white) vs {game.blackName} (black) · game {game.gameId} · you play {sideName(game.you)}
      </p>
      {status}
      <Board game={game} interactive={myTurn && !sent && connected} onMove={onMove} />
      {offeredToMe && (
        <div className="draw-offer" role="status">
          <span>Your opponent offers a draw</span>
          <button onClick={() => onDraw('accept')}>Accept draw</button>
          <button className="link" onClick={() => onDraw('decline')}>Decline</button>
        </div>
      )}
      <div className="actions">
        {finished && <button onClick={onLeave}>New game</button>}
        {!finished && offeredByMe && <span className="muted">Draw offered</span>}
        {!finished && !offeredByMe && !offeredToMe && (
          <button className="link" onClick={() => onDraw('offer')}>Offer draw</button>
        )}
        {!finished && <button className="link" onClick={onResign}>Resign</button>}
      </div>
    </div>
  )
}

function Clock({ game }: { game: GameView }) {
  const [now, setNow] = useState(Date.now())
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 250)
    return () => clearInterval(timer)
  }, [])
  if (game.turnMillisLeft === null) {
    return null
  }
  const seconds = Math.ceil(Math.max(0, game.turnMillisLeft - (now - game.receivedAt)) / 1000)
  const text = `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`
  return <span className={`clock${seconds <= 15 ? ' low' : ''}`} data-testid="clock">{text}</span>
}
