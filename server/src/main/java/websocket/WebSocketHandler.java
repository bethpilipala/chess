package websocket;

import com.google.gson.Gson;
import io.javalin.websocket.WsCloseContext;
import io.javalin.websocket.WsConnectContext;
import io.javalin.websocket.WsErrorContext;
import io.javalin.websocket.WsMessageContext;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;

public class WebSocketHandler {
    private final Gson gson = new Gson();
    private final ConnectionManager connections = new ConnectionManager();

    public void onConnect(WsConnectContext ctx) {
        // Nothing yet: a socket only joins a game once it sends CONNECT
    }

    public void onMessage(WsMessageContext ctx) {
        try {
            UserGameCommand command = gson.fromJson(ctx.message(), UserGameCommand.class);
            if (command == null || command.getCommandType() == null) {
                throw new IllegalArgumentException("invalid command");
            }
            switch (command.getCommandType()) {
                case CONNECT -> { /* step 4 */ }
                case MAKE_MOVE -> { /* step 5 */ }
                case LEAVE -> { /* step 8 */ }
                case RESIGN -> { /* step 7 */ }
            }
        } catch (Exception e) {
            connections.sendTo(ctx, gson.toJson(new ErrorMessage(String.valueOf(e.getMessage()))));
        }
    }

    public void onClose(WsCloseContext ctx) {
        connections.removeEverywhere(ctx);
    }

    public void onError(WsErrorContext ctx) {
        connections.removeEverywhere(ctx);
    }
}