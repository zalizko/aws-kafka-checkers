package checkers.gameservice;

import checkers.messages.Command;
import checkers.messages.Command.AcceptDraw;
import checkers.messages.Command.CreateGame;
import checkers.messages.Command.DeclineDraw;
import checkers.messages.Command.JoinGame;
import checkers.messages.Command.MakeMove;
import checkers.messages.Command.OfferDraw;
import checkers.messages.Command.Resign;
import checkers.messages.Event;
import checkers.messages.Event.CommandRejected;
import checkers.messages.Event.DrawDeclined;
import checkers.messages.Event.DrawOffered;
import checkers.messages.Event.GameCreated;
import checkers.messages.Event.GameFinished;
import checkers.messages.Event.MoveMade;
import checkers.messages.Event.PlayerJoined;
import checkers.messages.FinishReason;
import checkers.messages.GameState.Player;
import checkers.messages.GameStatus;
import checkers.messages.RejectionReason;
import checkers.messages.Side;
import checkers.rules.Color;
import checkers.rules.DrawCounters;
import checkers.rules.GameResult;
import checkers.rules.IllegalMoveException;
import checkers.rules.Move;
import checkers.rules.Position;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

final class GameLogic {

    record Outcome(Game updated, List<Event> events) {
    }

    private final Duration moveTime;

    GameLogic(Duration moveTime) {
        this.moveTime = moveTime;
    }

    Outcome handle(Game game, Command command, long now) {
        Outcome timedOut = timeout(game, now);
        if (timedOut == null) {
            return apply(game, command, now);
        }
        List<Event> events = new ArrayList<>(timedOut.events());
        events.addAll(apply(timedOut.updated(), command, now).events());
        return new Outcome(timedOut.updated(), events);
    }

    Outcome timeout(Game game, long now) {
        if (game == null || game.status() != GameStatus.IN_PROGRESS || game.turnDeadline() == null
                || now < game.turnDeadline()) {
            return null;
        }
        Color winner = game.position().turn().opponent();
        return new Outcome(game.finished(winner, FinishReason.TIMEOUT), List.of(new GameFinished(game.gameId(),
                "timeout-" + game.moveNumber(), Side.valueOf(winner.name()), FinishReason.TIMEOUT)));
    }

    private Outcome apply(Game game, Command command, long now) {
        return switch (command) {
            case CreateGame create -> create(game, create);
            case JoinGame join -> join(game, join, now);
            case MakeMove move -> move(game, move, now);
            case Resign resign -> resign(game, resign);
            case OfferDraw offer -> offerDraw(game, offer);
            case AcceptDraw accept -> acceptDraw(game, accept);
            case DeclineDraw decline -> declineDraw(game, decline);
        };
    }

    private Outcome create(Game game, CreateGame command) {
        if (game != null) {
            return rejected(command, RejectionReason.GAME_ALREADY_EXISTS, "Game " + command.gameId() + " already exists");
        }
        Game created = Game.created(command.gameId(), new Player(command.playerId(), command.playerName()));
        return new Outcome(created, List.of(
                new GameCreated(command.gameId(), command.commandId(), command.playerId(), command.playerName())));
    }

    private Outcome join(Game game, JoinGame command, long now) {
        if (game == null) {
            return rejected(command, RejectionReason.GAME_NOT_FOUND, "Game " + command.gameId() + " does not exist");
        }
        if (game.colorOf(command.playerId()) != null) {
            return rejected(command, RejectionReason.ALREADY_IN_GAME, "You are already in this game");
        }
        if (game.status() != GameStatus.WAITING_FOR_OPPONENT) {
            return rejected(command, RejectionReason.GAME_FULL, "The game already has two players");
        }
        Game joined = game.joined(new Player(command.playerId(), command.playerName()), now + moveTime.toMillis());
        return new Outcome(joined, List.of(
                new PlayerJoined(command.gameId(), command.commandId(), command.playerId(), command.playerName())));
    }

    private Outcome move(Game game, MakeMove command, long now) {
        Outcome refused = checkPlaying(game, command);
        if (refused != null) {
            return refused;
        }
        if (game.colorOf(command.playerId()) != game.position().turn()) {
            return rejected(command, RejectionReason.NOT_YOUR_TURN, "It is not your turn");
        }
        Move move;
        Position next;
        try {
            move = Move.parse(command.move());
            next = game.position().play(move);
        } catch (IllegalMoveException e) {
            return rejected(command, reasonOf(e.reason()), e.getMessage());
        } catch (IllegalArgumentException e) {
            return rejected(command, RejectionReason.INVALID_MOVE, e.getMessage());
        }
        String notation = notation(game.position(), move);
        Game moved = game.moved(move, next, notation, now + moveTime.toMillis());
        List<Event> events = new ArrayList<>();
        events.add(new MoveMade(command.gameId(), command.commandId(), command.playerId(), notation, moved.moveNumber()));
        GameResult result = next.result();
        DrawCounters.Reason draw = moved.drawCounters().draw();
        if (result != GameResult.ONGOING) {
            Color winner = result == GameResult.WHITE_WON ? Color.WHITE : Color.BLACK;
            moved = moved.finished(winner, FinishReason.NO_MOVES);
            events.add(new GameFinished(command.gameId(), command.commandId(), Side.valueOf(winner.name()),
                    FinishReason.NO_MOVES));
        } else if (draw != null) {
            FinishReason reason = switch (draw) {
                case REPETITION -> FinishReason.REPETITION;
                case KING_MOVES -> FinishReason.KING_MOVES;
                case THREE_KINGS -> FinishReason.THREE_KINGS;
            };
            moved = moved.finished(null, reason);
            events.add(new GameFinished(command.gameId(), command.commandId(), null, reason));
        }
        return new Outcome(moved, events);
    }

    private Outcome resign(Game game, Resign command) {
        Outcome refused = checkPlaying(game, command);
        if (refused != null) {
            return refused;
        }
        Color winner = game.colorOf(command.playerId()).opponent();
        return new Outcome(game.finished(winner, FinishReason.RESIGNATION), List.of(
                new GameFinished(command.gameId(), command.commandId(), Side.valueOf(winner.name()),
                        FinishReason.RESIGNATION)));
    }

    private Outcome offerDraw(Game game, OfferDraw command) {
        Outcome refused = checkPlaying(game, command);
        if (refused != null) {
            return refused;
        }
        Color side = game.colorOf(command.playerId());
        if (game.drawOfferedBy() == side) {
            return rejected(command, RejectionReason.DRAW_ALREADY_OFFERED, "You have already offered a draw");
        }
        if (game.drawOfferedBy() == side.opponent()) {
            return agreedDraw(game, command);
        }
        return new Outcome(game.withDrawOffer(side), List.of(
                new DrawOffered(command.gameId(), command.commandId(), command.playerId())));
    }

    private Outcome acceptDraw(Game game, AcceptDraw command) {
        Outcome refused = checkDrawOffered(game, command);
        return refused != null ? refused : agreedDraw(game, command);
    }

    private Outcome declineDraw(Game game, DeclineDraw command) {
        Outcome refused = checkDrawOffered(game, command);
        if (refused != null) {
            return refused;
        }
        return new Outcome(game.withDrawOffer(null), List.of(
                new DrawDeclined(command.gameId(), command.commandId(), command.playerId())));
    }

    private static Outcome agreedDraw(Game game, Command command) {
        return new Outcome(game.finished(null, FinishReason.AGREEMENT), List.of(
                new GameFinished(command.gameId(), command.commandId(), null, FinishReason.AGREEMENT)));
    }

    private static Outcome checkDrawOffered(Game game, Command command) {
        Outcome refused = checkPlaying(game, command);
        if (refused != null) {
            return refused;
        }
        if (game.drawOfferedBy() != game.colorOf(command.playerId()).opponent()) {
            return rejected(command, RejectionReason.NO_DRAW_OFFER, "Your opponent has not offered a draw");
        }
        return null;
    }

    private static Outcome checkPlaying(Game game, Command command) {
        if (game == null) {
            return rejected(command, RejectionReason.GAME_NOT_FOUND, "Game " + command.gameId() + " does not exist");
        }
        if (game.colorOf(command.playerId()) == null) {
            return rejected(command, RejectionReason.NOT_A_PLAYER, "You are not a player in this game");
        }
        return switch (game.status()) {
            case WAITING_FOR_OPPONENT -> rejected(command, RejectionReason.GAME_NOT_STARTED, "Waiting for an opponent");
            case FINISHED -> rejected(command, RejectionReason.GAME_FINISHED, "The game is over");
            case IN_PROGRESS -> null;
        };
    }

    private static String notation(Position position, Move move) {
        return position.legalMoves().stream()
                .filter(legal -> legal.path().equals(move.path()))
                .findFirst()
                .orElseThrow()
                .toString();
    }

    private static RejectionReason reasonOf(IllegalMoveException.Reason reason) {
        return switch (reason) {
            case GAME_OVER -> RejectionReason.GAME_FINISHED;
            case NO_PIECE -> RejectionReason.NO_PIECE;
            case NOT_YOUR_PIECE -> RejectionReason.NOT_YOUR_PIECE;
            case CAPTURE_REQUIRED -> RejectionReason.CAPTURE_REQUIRED;
            case CAPTURE_INCOMPLETE -> RejectionReason.CAPTURE_INCOMPLETE;
            case ILLEGAL_MOVE -> RejectionReason.ILLEGAL_MOVE;
        };
    }

    private static Outcome rejected(Command command, RejectionReason reason, String message) {
        return new Outcome(null, List.of(
                new CommandRejected(command.gameId(), command.commandId(), command.playerId(), reason, message)));
    }
}
