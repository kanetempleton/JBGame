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

Everyone starts with **BitChu**, a pocket calculator. Wild ByteMon wander the map: walk into one and a battle
starts. A battle is one ByteMon against another, taking turns, each using one of its moves.

### The ByteMon

| ByteMon | What it is | Health | Found | Moves |
|---|---|---|---|---|
| **BitChu** | A pocket calculator | 16 | Everyone starts with one | ADD +1 health. SUBTRACT -1 enemy health. MULTIPLY: twice as many BitChus, up to 8 (8 bits make a byte); they share one health bar, and every ADD and SUBTRACT after that counts once for each. DIVIDE halves both healths. CLEAR: back to one BitChu. |
| **Floppit** | A floppy disk | 16 | Common | SAVE remembers its health and LOAD goes back to it. WRITE -5. CORRUPT: the enemy's next move does nothing. |
| **Windows OS** | Windows | 20 | Common | The worst one. UPDATE: 25% closer to updated; at 100% it heals 4, clears its viruses and restarts, losing a turn. DEFENDER removes a virus, and sometimes quarantines part of itself. POP-UP -1. BLUE SCREEN -3 to both of them. **Anything done to it gives it a virus** (up to 6), and with any viruses, every turn it either takes damage from them or does something stupid instead of its move: blue-screens, opens Internet Explorer, gets help from Clippy. |
| **Cursory** | A computer mouse | 14 | Common | CLICK -3. DOUBLE CLICK -2 twice, unless it only registers as one. DRAG & DROP bins the enemy's build-up: extra BitChus, a save, blocks, a combo, a call stack, update progress, signal. SCROLL AWAY dodges the next attack. |
| **Qwerty** | A keyboard key | 18 | Common | CLACK -2, and 1 more for each CLACK in a row (up to -6). CAPS LOCK: the next attack does double. CTRL+Z undoes the last hit it took. ALT+F4: the enemy loses its next turn. |
| **USBee** | A flash drive | 16 | Uncommon | PLUG IN: wrong way up, flip, wrong way up again, then -8 on the third try. AUTORUN: malware drains the enemy 2 a turn for 3 turns. TRANSFER -2, +2 to itself. EJECT dodges the next attack. |
| **WiFido** | A router with a dog's face | 16 | Uncommon | PING: -1, -3, -5 or -7 by how many bars it has (it starts with 3). BOOST +1 bar. BUFFER +4 health. JAM: the enemy's next attack does half. Its signal drops a bar now and then. |
| **Printergeist** | A haunted office printer | 20 | Uncommon | PRINT -6, unless it jams (a quarter of the time), which costs its next turn. PC LOAD LETTER: the enemy's next move is a random one. INK BLOT: the enemy's next attack does half. REFILL +4 health. |
| **Trojan Horse** | A Trojan horse | 18 | Rare | GIFT: the enemy gets 2 health, and two turns later the gift goes off for -6. BACKDOOR -2, +2 to itself. KICK -4. DISGUISE dodges the next attack. |
| **Blockchain** | A blockchain | 26 | Rare | MINE: +1 block, -1 health (the electricity bill). 51% ATTACK: -3 per block, and spends half of them. GAS FEE: the enemy loses 2 a turn for 3 turns. LEDGER: +1 health per block. Every block takes 1 off each hit on it, up to 3. Wild ones have already mined 3 blocks. |
| **Recursaur** | A recursive dinosaur | 22 | Rare | RECURSE: -2, then -4, then -8, and a fourth in a row overflows the stack for -10 to itself. BASE CASE: +2 health per level, back to the top. INFINITE LOOP: the enemy repeats its last move. CONSOLE.LOG -1. |
| **sudo** | Root access | 32 | Legendary: one on the whole island | RM -RF -9. KILL -9 ends an enemy at 10 health or less. CHMOD 000: the enemy loses its next turn. ROOT +8 health and clears any malware. **Immune to every status effect, can't be dodged, ignores blocks, and can't be divided.** Its one weakness: every third turn it has to type its password. |

Some moves need a turn or more to recharge after use (the battle screen says which). The status effects are
shared, so the same kind of thing works the same whoever does it: misfiring, losing a turn, dodging, half or
double damage, draining, a random move, a repeated move.

**Against a wild ByteMon** you move first. Get it down to a quarter of its health (a third, for sudo) and
**CATCH** makes it yours. It knows that, so it stops fighting and begs for mercy instead, each kind in its own
words (a Floppit with a good save LOADs its way out, and sudo sometimes uses ROOT). Take it to 0 anyway and it is
deleted: there is nothing to catch, and everyone online is told what you did. If you lose, the ByteMon you fought
with is deleted. **RUN** gets you out half the time.

There are 60 wild ByteMon around the island and 6 near where new players appear (only common ones there),
picked by how common each kind is. A caught or deleted one is replaced. There is only ever one sudo: when it's
caught or deleted, another appears somewhere far from the start ten minutes later, and everyone is told.

**Against another player:** click a player within three tiles and then the BATTLE button over them. If they
accept, you each pick a ByteMon and a coin decides who moves first. The winner takes the loser's ByteMon.
Logging out in the middle is a loss. A battle nobody finishes in 25 rounds is a draw.

**Your BitChu can never be lost**, to a wild ByteMon or to a player, so nobody can run out and be unable to play.

### Balance

The numbers weren't picked by feel. For the first two, BitChu and Floppit, I wrote a solver that plays every
possible battle perfectly from both sides: with 16 health each and WRITE at 5, BitChu against Floppit is won by
whoever moves first, either way round, which is why a coin decides who that is.

With twelve kinds that's no longer possible, so the rest were tuned by simulation (`Duel` and `Ai`): every pair
fought 60 times with both sides playing well, and a BitChu tried to catch each wild kind 180 times. How often
each wins against all the others, on average:

| | Wins | | Wins |
|---|---|---|---|
| sudo | 100% | Recursaur | 57% |
| Blockchain | 72% | Floppit | 51% |
| Trojan Horse | 69% | USBee | 50% |
| WiFido | 52% | Printergeist | 47% |
| Qwerty | 45% | Cursory | 35% |
| BitChu | 15% | Windows OS | 9% |

A BitChu catches a wild common one about three times in four, a rare one between one time in eight (Trojan
Horse) and three in four (Blockchain), and sudo about one time in a hundred. A well-chosen rare does better
against sudo, around one in five, but a ByteMon that loses to sudo is deleted. DIVIDE is the BitChu's best
catching move: two of them take anything (except sudo, which refuses) from full health to the catch window.

**How the wild ones think** (`Ai`): for each move it could make, play the rest of the battle out many times with
random moves, and pick the move that wins most. It knows nothing about any particular ByteMon, so a new kind
needs no new AI code. Wild ones only think that hard some of the time (their species' skill) and otherwise make a
random move, which is what makes them catchable.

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
  For testing, `-Dbytemon.near=sudo,windows` (a Java option) puts those kinds right by the start.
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
| `mon:move:<0-4>` | In a battle: use a move |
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
  mon/Species.java       the kinds of ByteMon: health, rarity, moves, what they say when they beg
  mon/Fighter.java       a ByteMon in a battle: the rules of every move, and the status effects
  mon/Duel.java          two ByteMon taking turns, with nothing else attached
  mon/Ai.java            how a ByteMon picks a move when nobody is playing it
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
