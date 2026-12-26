package checkers.gateway;

import checkers.messages.GameState;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

@Component
class GameStore {

    private record Entry(GameState state, long sequence) {
    }

    private final Map<String, Entry> games = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> gamesByPlayer = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    void put(GameState state) {
        games.put(state.gameId(), new Entry(state, sequence.incrementAndGet()));
        index(state.white().playerId(), state.gameId());
        if (state.black() != null) {
            index(state.black().playerId(), state.gameId());
        }
    }

    void remove(String gameId) {
        if (games.remove(gameId) != null) {
            gamesByPlayer.values().forEach(ids -> ids.remove(gameId));
        }
    }

    List<GameState> gamesOf(String playerId) {
        return gamesByPlayer.getOrDefault(playerId, Set.of()).stream()
                .map(games::get)
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingLong(Entry::sequence).reversed())
                .map(Entry::state)
                .toList();
    }

    private void index(String playerId, String gameId) {
        gamesByPlayer.computeIfAbsent(playerId, id -> ConcurrentHashMap.newKeySet()).add(gameId);
    }
}
