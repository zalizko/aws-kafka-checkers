import { useEffect, useState } from 'react'
import type { GameView } from './types'

const FILES = ['a', 'b', 'c', 'd', 'e', 'f', 'g', 'h']

interface Props {
  game: GameView
  interactive: boolean
  onMove: (move: string) => void
}

const squaresOf = (move: string) => move.split(/[-:]/)

const startsWith = (path: string[], prefix: string[]) => prefix.every((square, i) => path[i] === square)

export default function Board({ game, interactive, onMove }: Props) {
  const [selection, setSelection] = useState<string[]>([])

  useEffect(() => setSelection([]), [game.moveNumber, interactive])

  const moves = interactive ? game.legalMoves : []
  const candidates = moves.filter((move) => startsWith(squaresOf(move), selection))
  const starts = new Set(moves.map((move) => squaresOf(move)[0]))
  const targets = new Set(
    selection.length === 0
      ? []
      : candidates.map(squaresOf).filter((path) => path.length > selection.length).map((path) => path[selection.length]),
  )
  const lastMove = new Set(game.lastMove ? squaresOf(game.lastMove) : [])

  const click = (square: string) => {
    if (targets.has(square)) {
      const path = [...selection, square]
      const complete = candidates.find((move) => squaresOf(move).length === path.length && startsWith(squaresOf(move), path))
      if (complete) {
        setSelection([])
        onMove(complete)
      } else {
        setSelection(path)
      }
    } else if (starts.has(square)) {
      setSelection([square])
    } else {
      setSelection([])
    }
  }

  const ranks = game.you === 'WHITE' ? [8, 7, 6, 5, 4, 3, 2, 1] : [1, 2, 3, 4, 5, 6, 7, 8]
  const files = game.you === 'WHITE' ? FILES : [...FILES].reverse()

  return (
    <div className="board-frame">
      <div className="board">
        {ranks.map((rank) =>
          files.map((file) => {
            const square = `${file}${rank}`
            const dark = (FILES.indexOf(file) + rank - 1) % 2 === 0
            const piece = game.board[square]
            const classes = ['square', dark ? 'dark' : 'light']
            if (selection.includes(square)) classes.push('selected')
            if (targets.has(square)) classes.push('target')
            if (selection.length === 0 && starts.has(square)) classes.push('movable')
            if (lastMove.has(square)) classes.push('last')
            return (
              <div key={square} className={classes.join(' ')} data-square={square} onClick={() => click(square)}>
                {piece && (
                  <div className={`piece ${piece.startsWith('WHITE') ? 'white' : 'black'}`}>
                    {piece.endsWith('KING') ? '♛' : ''}
                  </div>
                )}
              </div>
            )
          }),
        )}
      </div>
      <div className="files">{files.map((file) => <span key={file}>{file}</span>)}</div>
      <div className="ranks">{ranks.map((rank) => <span key={rank}>{rank}</span>)}</div>
    </div>
  )
}
