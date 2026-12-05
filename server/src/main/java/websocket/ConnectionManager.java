package websocket;

import io.javalin.websocket.WsContext;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ConnectionManager {
    private final Map<Integer, Map<String, WsContext>> games = new ConcurrentHashMap<>();

    public void add(int gameID, WsContext ctx) {
        games.computeIfAbsent(gameID, id -> new ConcurrentHashMap<>())
                .put(ctx.sessionId(), ctx);
    }

    public void remove(int gameID, WsContext ctx) {
        var sockets = games.get(gameID);
        if (sockets != null) {
            sockets.remove(ctx.sessionId());
            if (sockets.isEmpty()) {
                games.remove(gameID);
            }
        }
    }

    //Used on close/error, when the clients gameId isnt known
    public void removeEverywhere(WsContext ctx) {
        games.keySet().forEach(id -> remove(id, ctx));
    }

    public void sendTo(WsContext ctx, String json) {
        if (ctx.session.isOpen()) {
            ctx.send(json);
        }
    }

    public void broadcast(int gameID, WsContext exclude, String json) {
        for (var ctx : games.getOrDefault(gameID, Map.of()).values()) {
            if (exclude == null || !ctx.sessionId().equals(exclude.sessionId())) {
                sendTo(ctx, json);
            }
        }
    }

    public boolean isConnected(int gameID, WsContext ctx) {
        var sockets = games.get(gameID);
        return sockets != null && sockets.containsKey(ctx.sessionId());
    }
}