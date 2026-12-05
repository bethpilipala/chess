package server;

import com.google.gson.Gson;
import dataaccess.*;
import dataaccess.sql.SqlAuthDAO;
import dataaccess.sql.SqlGameDAO;
import dataaccess.sql.SqlUserDAO;
import io.javalin.*;
import service.*;
import websocket.WebSocketHandler;

import java.util.Map;

public class Server {

    private final Javalin javalin;
    private final Gson gson = new Gson();

    private static final boolean USE_SQL_DAOS = true;

    // DAOs
    private final UserDAO userDAO;
    private final AuthDAO authDAO;
    private final GameDAO gameDAO;

    // Services
    private final ClearService clearService;
    private final UserService userService;
    private final GameService gameService;

    private final WebSocketHandler wsHandler;

    public Server() {
        if (USE_SQL_DAOS) {
            userDAO = new SqlUserDAO();
            authDAO = new SqlAuthDAO();
            gameDAO = new SqlGameDAO();
        } else {
            userDAO = new MemoryUserDAO();
            authDAO = new MemoryAuthDAO();
            gameDAO = new MemoryGameDAO();
        }

        wsHandler = new WebSocketHandler(authDAO, gameDAO);

        clearService = new ClearService(userDAO, authDAO, gameDAO);
        userService = new UserService(userDAO, authDAO);
        gameService = new GameService(authDAO, gameDAO);

        javalin = Javalin.create(config -> config.staticFiles.add("web"));

        configureExceptionHandlers();

        //ENDPOINTS
        //DELETE /db
        javalin.delete("/db", ctx -> {
            clearService.clear();
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of()));
        });

        //POST /user
        javalin.post("/user", ctx -> {
            RegisterRequest request = gson.fromJson(ctx.body(), RegisterRequest.class);
            AuthResult result = userService.register(request);
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(result));
        });

        //POST /session
        javalin.post("/session", ctx -> {
            LoginRequest request = gson.fromJson(ctx.body(), LoginRequest.class);
            AuthResult result = userService.login(request);
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(result));
        });

        //DELETE /session
        javalin.delete("/session", ctx -> {
            String authToken = ctx.header("Authorization");
            userService.logout(authToken);
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of()));
        });

        //GET /game
        javalin.get("/game", ctx -> {
            String authToken = ctx.header("Authorization");
            ListGamesResult result = gameService.listGames(authToken);
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(result));
        });

        //POST /game
        javalin.post("/game", ctx -> {
            String authToken = ctx.header("Authorization");
            CreateGameRequest request = gson.fromJson(ctx.body(), CreateGameRequest.class);
            CreateGameResult result = gameService.createGame(request, authToken);
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(result));
        });

        //PUT /game
        javalin.put("/game", ctx -> {
            String authToken = ctx.header("Authorization");
            JoinGameRequest request = gson.fromJson(ctx.body(), JoinGameRequest.class);
            gameService.joinGame(request, authToken);
            ctx.status(200);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of()));
        });

        javalin.ws("/ws", ws -> {
            ws.onConnect(wsHandler::onConnect);
            ws.onMessage(wsHandler::onMessage);
            ws.onClose(wsHandler::onClose);
            ws.onError(wsHandler::onError);
        });
    }

    private void configureExceptionHandlers() {
        //EXCEPTIONS
        //400: bad request input
        javalin.exception(BadRequestException.class, (e, ctx) -> {
            ctx.status(400);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of("message", e.getMessage())));
        });
        //401: invalid/missing auth token
        javalin.exception(UnauthorizedException.class, (e, ctx) -> {
            ctx.status(401);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of("message", e.getMessage())));
        });
        //403- username already taken, color already taken, etc.
        javalin.exception(AlreadyTakenException.class, (e, ctx) -> {
            ctx.status(403);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of("message", e.getMessage())));
        });
        //500: data/storage failures
        javalin.exception(DataAccessException.class, (e, ctx) -> {
            String message = e.getMessage();
            if (message == null || !message.toLowerCase().contains("error")) {
                message = "Error: " + message;
            }
            ctx.status(500);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of("message", message)));
        });
        //500 other
        javalin.exception(Exception.class, (e, ctx) -> {
            ctx.status(500);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(Map.of("message", "Error: " + e.getMessage())));
        });
    }

    public int run(int desiredPort) {
        if (USE_SQL_DAOS) {
            try {
                DatabaseSchema.initialize();
            } catch (DataAccessException e) {
                throw new IllegalStateException("Error: unable to initialize database", e);
            }
        }

        javalin.start(desiredPort);
        return javalin.port();
    }

    public void stop() {
        javalin.stop();
    }
}