# ByteMon

A multiplayer game about catching and battling ByteMon, creatures made of old computer hardware. (This
repository is still called JBGame, which is what the game was before it had creatures in it.) The server is
Java on my own backend, [JBend](https://github.com/kanetempleton/JBend); the client is JavaScript on a canvas,
talking to it over a WebSocket.

**Play it:** https://kanetempleton.com/play/jbgame

You walk around an island with whoever else is online. Arrow keys, or click (on a phone, tap) where you want to
go. Guests can play at once; registered players keep their ByteMon and their position between visits.

It is also a working example of a real-time game server built on JBend: a game loop, a wire protocol, map
streaming, turn-based battles run on the server, logins and persistence, in about 2,000 lines of Java.

## The game

Everyone starts with **BitChu**, a pocket calculator. Wild **Floppits**, floppy disks, wander the map. Walk into
one and a battle starts.

A battle is one ByteMon against another, taking turns. Each has 16 health; BitChu has five moves, Floppit four:

| | Move | What it does |
|---|---|---|
| BitChu | ADD | +1 health |
| | SUBTRACT | -1 enemy health |
| | MULTIPLY | Twice as many BitChus: 2, 4, then 8 (8 bits make a byte). They share one health bar, and every ADD and SUBTRACT after that counts once for each of them. |
| | DIVIDE | Cuts both healths in half, rounding up |
| | CLEAR | Back to one BitChu |
| Floppit | SAVE | Remembers its health |
| | LOAD | Goes back to the health it saved. The save is used up. |
| | WRITE | -5 enemy health |
| | CORRUPT | The enemy's next move does nothing. Needs a turn to recharge. |

**Against a wild ByteMon** you move first. Get it down to a quarter of its health and **CATCH** makes it yours.
It knows that, so it stops fighting and begs for mercy instead (unless it saved earlier, in which case it LOADs
its way out). Take it to 0 anyway and it is deleted: there is nothing to catch, and everyone online is told what
you did. If you lose, the ByteMon you fought with is deleted. **RUN** gets you out half the time.

**Against another player:** click a player within three tiles and then the BATTLE button over them. If they
accept, you each pick a ByteMon and a coin decides who moves first. The winner takes the loser's ByteMon.
Logging out in the middle is a loss. A battle nobody finishes in 25 rounds is a draw.

**Your BitChu can never be lost**, to a wild ByteMon or to a player, so nobody can run out and be unable to play.

### Balance

The numbers weren't picked by feel. I wrote a solver that plays every possible battle perfectly from both
sides. With my first guess, WRITE at 2 damage, BitChu won every time, even moving second. With 16 health each
and WRITE at 5, BitChu against Floppit is won by whoever moves first, either way round, which is why a coin
decides who that is. That still holds since DIVIDE became unlimited and CLEAR was added.

Wild ByteMon play badly on purpose (`Battle.wildMove`). Against a wild Floppit, a BitChu that multiplies twice
and then subtracts catches it about three times in four; one that only ever subtracts, about one time in ten.

## How it works

```
browser (play.js)  <--WebSocket-->  GameSocket  -->  PacketHandler  -->  Engine (5 ticks a second)
                                                                          |-- EntityManager: players, wild ByteMon
                                                                          |-- Map: terrain
                                                                          |-- Mons: wild ByteMon, battles, who owns what --> MySQL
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
- **Battles.** A battle lives on the server (`Battle`), and each move is checked there. After every move each
  player is sent the whole battle as they see it, as one JSON message, so the client only draws. A wild
  ByteMon's turn comes 1.3 seconds after yours, from the game loop.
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
| `mon:challenge:<player id>` | Challenge a player within 3 tiles to a battle |
| `mon:accept`, `mon:decline` | Answer a challenge |
| `mon:choose:<bytemon id>` | In a battle: which of mine fights. `0` is BitChu. |
| `mon:move:<0-3>` | In a battle: use a move |
| `mon:catch`, `mon:run` | Against a wild ByteMon |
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
| `species:[...]` | The kinds of ByteMon and their moves, as JSON, when you join |
| `mons:[...]` | The ByteMon you own, as JSON: `{"id","sp","name"}` |
| `wild:<id>,<species>,<x>,<y>,<busy>;...` | The wild ByteMon near you, once a second |
| `busy:<id>:<1\|0>` | That player is in a battle, or no longer |
| `challenge:<id>:<ms>:<name>`, `challengeoff` | Someone wants to battle you; the challenge is gone |
| `battle:{...}` | The battle you are in, as you see it: both ByteMon, whose turn, your moves and whether each can be used, the time left, what the wild one is saying, and the result |
| `battlelog:<text>` | A line for the battle log |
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

Guests can play straight away. For accounts, saved positions and saved ByteMon, create a MySQL or MariaDB database and put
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
  mon/Species.java       the kinds of ByteMon and their moves
  mon/Fighter.java       a ByteMon in a battle: the rules of every move
  mon/Battle.java        a battle: picking, turns, catching, begging, winning and losing
  mon/Mons.java          wild ByteMon on the map, challenges, who owns what
  mon/WildMon.java       a wild ByteMon wandering about
  mon/ByteMon.java       one that somebody owns
universe/res/front/
  pages/game/play.js     the client: the map, and ByteMon's sprites and battle screen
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

Later in 2026 it became ByteMon: the creatures, the battles and the retro arcade battle screen are all from then.
The ByteMon sprites are 16x16 grids of characters in `play.js`, drawn a square at a time.
