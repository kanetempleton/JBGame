# JBGame

A 2D multiplayer tile world. The server is Java on my own backend,
[JBend](https://github.com/kanetempleton/JBend); the client is JavaScript on a canvas, talking to it over a WebSocket.

**Play it:** https://kanetempleton.com/JBend/demo/jbgame/pages/game/play.html

You walk around an island with whoever else is online, see them move, and chat. Arrow keys, or click (on a phone,
tap) where you want to go. Guests can play at once;
registered players keep their position between visits. That is the whole game so far. What it is, mostly, is a
working example of a real-time game server built on JBend: a game loop, a wire protocol, map streaming, logins
and persistence, in about 900 lines of Java.

## How it works

```
browser (play.js)  <--WebSocket-->  GameSocket  -->  PacketHandler  -->  Engine (5 ticks a second)
                                                                          |-- EntityManager: players
                                                                          |-- Map: terrain
                                                                          '-- GameController: login, load, save --> MySQL
```

- **The loop.** `Engine` ticks every 200 ms. A tick moves every entity by its velocity, if the tile it would enter
  is inside the world and walkable, then sends each moved player's position to them and to players within nine tiles.
- **Input.** The client sends key presses and releases, not positions. The server owns where everyone is, so a
  modified client cannot teleport or walk on water.
- **The map.** The world is 250 by 350 tiles, cut into 50x50 sections. The client asks for sections as the view
  approaches them. A section comes from the `jbgame_maps` table if one has been stored there; otherwise it is
  generated from the tile coordinates with value noise, so the same place always looks the same and sections join
  without seams.
- **Threads.** Packets arrive on the WebSocket thread, logins complete on the database thread, and the loop has
  its own. All three take one lock (`Engine.lock`) before touching the world.
- **Accounts.** Logins use JBend's account system. A browser already logged in on the same site joins without
  typing a password, because the WebSocket handshake carries the session cookie.

## The protocol

Text messages over the WebSocket. Client to server, each wrapped as `game::<length>::<payload>`:

| Payload | Meaning |
|---|---|
| `join:<user>&<pass>` | Log in. `join:guest&` plays without an account; `join:&` uses the browser's session. |
| `key:<left\|right\|up\|down>` | Start moving |
| `keyup:<direction>` | Stop moving |
| `walk:<x>,<y>` | Walk to that tile, up to 12 away. The server finds the path around water and walks it a tile per tick; a key press cancels it. |
| `request:map;<slot>;<x>;<y>` | Send me the section containing tile (x, y) |
| `chat:<text>` | Say something to everyone |
| `logoutgame` | Leave |

Server to client:

| Message | Meaning |
|---|---|
| `welcome:<id>:<name>` | Logged in |
| `hereyouare:<x>,<y>,<z>` | Your position; enter the game |
| `updatepos:<x>,<y>,<z>` | You moved |
| `fillmap:<slot>;<mapcode>;<2500 tile ids>` | One map section, column by column |
| `hereisplayer:<id>:<x>,<y>,<z>` | Another player's position; `-2,-2,-2` means they left |
| `playername:<id>:<name>` | That player's name |
| `chat:<name>:<text>` | Chat; an empty name is a server notice |
| `online:<n>` | Players online |
| `invalidpw`, `loginfail:<reason>`, `goodbye` | Login refused; logged out |

## Run it

Needs a JDK (11+) and JBend cloned next to this repository.

```sh
git clone https://github.com/kanetempleton/JBend
git clone https://github.com/kanetempleton/JBGame
cd JBGame
./build.sh
./run.sh          # first run creates universe/config/application.conf; http://localhost:8080
```

Guests can play straight away. For accounts and saved positions, create a MySQL or MariaDB database and put
its details in the `dataserver` block of `universe/config/application.conf`. The tables are created on first start.

The whole server is described by that config file; there is no `main` in this repository:

```
webserver:
listen 8080
home res/front
upgrade /ws 8091

websocket:
listen 8091
bind 127.0.0.1
handler com.game.net.GameSocket

app:
class com.game.Engine
```

Type `players` into the server's terminal to list who is online.

## Layout

```
universe/src/com/game/
  Engine.java            the loop
  GameController.java    joining, leaving, loading and saving characters
  net/GameSocket.java    the WebSocket endpoint
  net/PacketHandler.java the client's messages
  map/Map.java           terrain: stored sections and the generator
  entity/                Entity, Player, EntityManager, Vector
universe/res/front/
  pages/game/play.js     the client
  sprites/               tiles, characters, interface art
  pages/dev/             my development notes from 2021
```

## History

I built this in 2020 and 2021 alongside JBend, as the thing JBend was for. It got as far as walking around a
map that lived in a database I no longer have.

The 2026 release ports it to JBend 2.0 and finishes the parts that were stubbed out: other players are actually
sent to each other (the code was there, commented out), the map is generated when the database has none, movement
checks the terrain, and there is chat and guest play. The client was rewritten into one file; the art is the
original.
