package websocket;

import com.google.gson.Gson;
import dataaccess.AuthDAO;
import dataaccess.DataAccessException;
import dataaccess.GameDAO;
import io.javalin.websocket.*;
import model.AuthData;
import model.GameData;
import websocket.commands.UserGameCommand;
import websocket.messages.*;

public class WebSocketHandler {
    private final Gson gson = new Gson();
    private final ConnectionManager connections = new ConnectionManager();
    private final AuthDAO authDAO;
    private final GameDAO gameDAO;

    public WebSocketHandler(AuthDAO authDAO, GameDAO gameDAO) {
        this.authDAO = authDAO;
        this.gameDAO = gameDAO;
    }

    public void onConnect(WsConnectContext ctx) {}

    public void onMessage(WsMessageContext ctx) {
        try {
            UserGameCommand command = gson.fromJson(ctx.message(), UserGameCommand.class);
            if (command == null || command.getCommandType() == null) {
                throw new IllegalArgumentException("invalid command");
            }
            switch (command.getCommandType()) {
                case CONNECT -> connect(ctx, command);
                case MAKE_MOVE -> {}
                case LEAVE -> {}
                case RESIGN -> {}
            }
        } catch (Exception e) {
            connections.sendTo(ctx, gson.toJson(new ErrorMessage(String.valueOf(e.getMessage()))));
        }
    }

    private void connect(WsMessageContext ctx, UserGameCommand command) throws Exception {
        AuthData auth = authenticate(command.getAuthToken());
        GameData game = loadGame(command.getGameID());

        String username = auth.username();
        String role;
        if (username.equals(game.whiteUsername())) {
            role = "as the white player";
        } else if (username.equals(game.blackUsername())) {
            role = "as the black player";
        } else {
            role = "as an observer";
        }

        //Register only after validation, so a bad request never joins the game
        connections.add(game.gameID(), ctx);
        connections.sendTo(ctx, gson.toJson(new LoadGameMessage(game.game())));
        connections.broadcast(game.gameID(), ctx,
                gson.toJson(new NotificationMessage(username + " joined the game " + role)));
    }

    private AuthData authenticate(String authToken) throws DataAccessException {
        AuthData auth = authToken == null ? null : authDAO.getAuth(authToken);
        if (auth == null) {
            throw new IllegalArgumentException("unauthorized");
        }
        return auth;
    }

    private GameData loadGame(Integer gameID) throws DataAccessException {
        GameData game = gameID == null ? null : gameDAO.getGame(gameID);
        if (game == null) {
            throw new IllegalArgumentException("game not found");
        }
        return game;
    }

    public void onClose(WsCloseContext ctx) {
        connections.removeEverywhere(ctx);
    }

    public void onError(WsErrorContext ctx) {
        connections.removeEverywhere(ctx);
    }
}