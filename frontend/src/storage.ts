const PLAYER_ID = 'checkers.playerId'
const GAME_ID = 'checkers.gameId'
const NAME = 'checkers.name'
const RECENT_GAMES = 'checkers.recentGames'

export interface RecentGame {
  gameId: string
  playerId: string
}

export async function loadPlayerId(): Promise<string> {
  const stored = sessionStorage.getItem(PLAYER_ID)
  if (stored) {
    return stored
  }
  const response = await fetch('/api/players', { method: 'POST' })
  if (!response.ok) {
    throw new Error(`Could not get a player ID: HTTP ${response.status}`)
  }
  const { playerId } = (await response.json()) as { playerId: string }
  sessionStorage.setItem(PLAYER_ID, playerId)
  return playerId
}

export function adoptPlayerId(playerId: string) {
  sessionStorage.setItem(PLAYER_ID, playerId)
}

export function loadGameId(): string | null {
  return sessionStorage.getItem(GAME_ID)
}

export function saveGameId(gameId: string | null) {
  if (gameId) {
    sessionStorage.setItem(GAME_ID, gameId)
  } else {
    sessionStorage.removeItem(GAME_ID)
  }
}

export function loadName(): string {
  return localStorage.getItem(NAME) ?? ''
}

export function saveName(name: string) {
  localStorage.setItem(NAME, name)
}

export function recentGames(): RecentGame[] {
  try {
    return JSON.parse(localStorage.getItem(RECENT_GAMES) ?? '[]') as RecentGame[]
  } catch {
    return []
  }
}

export function rememberGame(game: RecentGame) {
  const others = recentGames().filter((g) => g.gameId !== game.gameId)
  localStorage.setItem(RECENT_GAMES, JSON.stringify([game, ...others].slice(0, 5)))
}

export function forgetGame(gameId: string) {
  localStorage.setItem(RECENT_GAMES, JSON.stringify(recentGames().filter((g) => g.gameId !== gameId)))
}
