export type Side = 'WHITE' | 'BLACK'
export type GameStatus = 'WAITING_FOR_OPPONENT' | 'IN_PROGRESS' | 'FINISHED'
export type Piece = 'WHITE_MAN' | 'WHITE_KING' | 'BLACK_MAN' | 'BLACK_KING'
export type FinishReason =
  | 'NO_MOVES' | 'RESIGNATION' | 'TIMEOUT' | 'AGREEMENT' | 'REPETITION' | 'KING_MOVES' | 'THREE_KINGS'

export interface GameView {
  gameId: string
  status: GameStatus
  you: Side
  whiteName: string
  blackName: string | null
  board: Record<string, Piece>
  turn: Side
  legalMoves: string[]
  moveNumber: number
  lastMove: string | null
  winner: Side | null
  finishReason: FinishReason | null
  turnMillisLeft: number | null
  drawOfferedBy: Side | null
  receivedAt: number
}

export interface ErrorView {
  gameId: string | null
  reason: string
  message: string
}
