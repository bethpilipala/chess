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
import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPosition;
import chess.InvalidMoveException;
import websocket.commands.MakeMoveCommand;

import java.util.Objects;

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
                case MAKE_MOVE -> makeMove(ctx, gson.fromJson(ctx.message(), MakeMoveCommand.class));
                case LEAVE -> leave(ctx, command);
                case RESIGN -> resign(ctx, command);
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

    private void makeMove(WsMessageContext ctx, MakeMoveCommand command)
            throws DataAccessException, InvalidMoveException {
        AuthData auth = authenticate(command.getAuthToken());
        GameData gameData = loadGame(command.getGameID());

        if (!connections.isConnected(gameData.gameID(), ctx)) {
            throw new IllegalArgumentException("Connect to the game first");
        }

        ChessMove move = command.getMove();
        if (move == null || !validPosition(move.getStartPosition())
                || !validPosition(move.getEndPosition())) {
            throw new IllegalArgumentException("Invalid move coordinates");
        }

        //Copy the game so a failed update doesn't change the memory DAO's game.
        ChessGame game = gson.fromJson(gson.toJson(gameData.game()), ChessGame.class);
        ChessGame.TeamColor turn = game.getTeamTurn();

        String player = turn == ChessGame.TeamColor.WHITE ? gameData.whiteUsername() : gameData.blackUsername();

        if (!auth.username().equals(player)) {
            throw new IllegalArgumentException("Not your turn or not a player");
        }

        if (game.isInCheckmate(turn) || game.isInStalemate(turn)) {
            throw new IllegalArgumentException("Game is already over");
        }

        if (game.isResigned() || game.isInCheckmate(turn) || game.isInStalemate(turn)) {
            throw new IllegalArgumentException("Game is already over");
        }

        game.makeMove(move);

        gameDAO.updateGame(new GameData(
                gameData.gameID(),
                gameData.whiteUsername(),
                gameData.blackUsername(),
                gameData.gameName(),
                game
        ));

        connections.broadcast(gameData.gameID(), null,
                gson.toJson(new LoadGameMessage(game)));
        connections.broadcast(gameData.gameID(), ctx,
                gson.toJson(new NotificationMessage(
                        auth.username() + " moved " + square(move.getStartPosition())
                                + " to " + square(move.getEndPosition()))));

        ChessGame.TeamColor nextTurn = game.getTeamTurn();
        String nextPlayer = nextTurn == ChessGame.TeamColor.WHITE
                ? gameData.whiteUsername()
                : gameData.blackUsername();

        //a color might not have a player yet
        String playerName = nextPlayer != null ? nextPlayer : nextTurn.toString();

        String status = null;
        if (game.isInCheckmate(nextTurn)) {
            status = playerName + " is in checkmate. Game over.";
        } else if (game.isInStalemate(nextTurn)) {
            status = "Stalemate. Game over.";
        } else if (game.isInCheck(nextTurn)) {
            status = playerName + " is in check.";
        }

        if (status != null) {
            connections.broadcast(gameData.gameID(), null, gson.toJson(new NotificationMessage(status)));
        }
    }

    private boolean validPosition(ChessPosition position) {
        if(position == null) {
            return false;
        }

        int row = position.getRow();
        int column = position.getColumn();

        if(row < 1 || row > 8 || column < 1 || column > 8) {
            return false;
        }
        else {
            return true;
        }
    }

    private String square(ChessPosition position) {
        return "" + (char) ('a' + position.getColumn() - 1) + position.getRow();
    }

    private void resign(WsMessageContext ctx, UserGameCommand command) throws DataAccessException {
        AuthData auth = authenticate(command.getAuthToken());
        GameData data = loadGame(command.getGameID());

        if (!connections.isConnected(data.gameID(), ctx)) {
            throw new IllegalArgumentException("Connect to the game first");
        }
        if (!auth.username().equals(data.whiteUsername())
                && !auth.username().equals(data.blackUsername())) {
            throw new IllegalArgumentException("Only a player can resign");
        }

        ChessGame game = gson.fromJson(gson.toJson(data.game()), ChessGame.class);
        ChessGame.TeamColor turn = game.getTeamTurn();

        if (game.isResigned() || game.isInCheckmate(turn) || game.isInStalemate(turn)) {
            throw new IllegalArgumentException("Game is already over");
        }

        game.resign();
        gameDAO.updateGame(new GameData(
                data.gameID(), data.whiteUsername(), data.blackUsername(),
                data.gameName(), game
        ));

        connections.broadcast(data.gameID(), null, gson.toJson(new NotificationMessage(auth.username() + " resigned")));
    }

    private void leave(WsMessageContext ctx, UserGameCommand command) throws DataAccessException {
        AuthData auth = authenticate(command.getAuthToken());
        GameData data = loadGame(command.getGameID());
        String username = auth.username();

        //Free the player's slot so someone else can join, lkke for joinAfterLeaveGame
        String white = data.whiteUsername();
        String black = data.blackUsername();
        if (username.equals(white)) {
            white = null;
        } else if (username.equals(black)) {
            black = null;
        }
        if (!Objects.equals(white, data.whiteUsername()) || !Objects.equals(black, data.blackUsername())) {
            gameDAO.updateGame(new GameData(data.gameID(), white, black, data.gameName(), data.game()));
        }

        connections.remove(data.gameID(), ctx);
        connections.broadcast(data.gameID(), null, gson.toJson(new NotificationMessage(username + " left the game")));
    }
}