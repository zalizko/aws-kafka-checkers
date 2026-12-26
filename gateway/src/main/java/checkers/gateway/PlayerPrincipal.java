package checkers.gateway;

import java.security.Principal;

record PlayerPrincipal(String playerId) implements Principal {

    @Override
    public String getName() {
        return playerId;
    }
}
