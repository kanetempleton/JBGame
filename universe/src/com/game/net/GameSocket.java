package com.game.net;

import com.game.Engine;
import com.game.entity.player.Player;
import com.server.entity.ServerConnection;
import com.server.protocol.WebSocket;

/**
 * JBGame's WebSocket endpoint. JBend builds it from the config:
 *
 * <pre>
 * websocket:
 * listen 8091
 * handler com.game.net.GameSocket
 * </pre>
 *
 * Messages go to the {@link PacketHandler}; a closed socket takes its player
 * out of the world.
 */
public class GameSocket extends WebSocket {

    public GameSocket(int port) {
        super(port);
        setIdleTimeout(10 * 60 * 1000); // ten minutes without a key press and you are logged out
    }

    @Override
    public void processCustomMessage(ServerConnection c, String message) {
        Engine game = Engine.get();
        if (game != null)
            game.getPacketHandler().handleNetworkPacket(c, message.length(), message);
    }

    @Override
    public void onClose(ServerConnection c) {
        Engine game = Engine.get();
        if (game == null)
            return;
        synchronized (game.lock) {
            Player p = game.entityManager().getPlayerForConnection(c);
            if (p != null)
                game.controller().leave(p, false);
        }
    }
}
