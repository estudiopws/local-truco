# CLAUDE.md

Guidance for Claude (and humans) working in this repository.

## Objective

Build a **mobile app for iOS and Android** for playing **card games with nearby people over a local network (Wi‑Fi LAN or Bluetooth)**, with no internet or server required.

The app is a **framework that games plug into**. The first game is **Truco Argentino** (rules: https://www.pagat.com/put/truco_ar.html; implementation summary in `docs/games/truco.md`).

### Core user flows

1. **Host a match.** A player picks a game and creates a room. Their phone advertises it over Wi‑Fi and/or Bluetooth.
2. **Join a match.** Nearby players see the room and join it. The lobby shows who has joined. While waiting, **each player picks their own seat**, which is a slot on one of the teams. Seat order around the table follows the slots.
3. **Start.** Only the **host** can start, and only once every required seat is filled. The host picks the format and game options.
4. **Play.** Every phone shows that player's own view: their hand, the public table and the score.
5. **Watch a match.** If the host has turned on sharing, nearby people can join as **spectators** and see every player's cards.
6. **Host failover.** If the host's phone drops, another player becomes host within a short window. The match continues from the last confirmed state, and the dropped player can rejoin by connecting to the new host. This happens **automatically**. Players only see an in-game notice (e.g. "Ana disconnected, waiting…", "Ana rejoined").

## Status

**Project initialized. No code written yet.** The stack and main rules are decided (see Decisions). Next step: scaffold the Kotlin Multiplatform project.

## Architecture (intended)

Layers, from most to least platform-independent:

```
┌───────────────────────────────────────────────┐
│ UI: Compose screens + table renderer (AAA)    │
├───────────────────────────────────────────────┤
│ Session layer: lobby, seats, host election,   │
│ heartbeats, reconnection, state sync          │
├───────────────────────────────────────────────┤
│ Game engine API  ←  game plugins (Truco, …)   │
├───────────────────────────────────────────────┤
│ Transport abstraction                         │
│   ├─ Wi‑Fi LAN: mDNS/Bonjour discovery + TCP  │
│   └─ Bluetooth LE: GATT (advertise/connect)   │
└───────────────────────────────────────────────┘
```

### 1. Game engine / plugin contract

A game is a **pure, deterministic, serializable state machine** with no I/O, no platform APIs, no clocks and no networking. It is shared code and is fully unit-tested. Each game provides roughly:

- `id`, display name, `minPlayers`, `maxPlayers`, valid player counts and team layouts (Truco: 2, 4 or 6 players; the host picks the format). Team slots are part of the lobby model, so players can pick a seat before the game starts.
- `options` schema (Truco: flor, on by default; target score, 30 by default).
- `awaitingPlayers(state)`: the players whose input the game needs right now. The session layer uses it to decide whether a disconnection pauses the game.
- `initialState(players, options, seed)`, where all randomness (shuffles) comes from the seed.
- `legalActions(state, playerId)`
- `apply(state, action) -> (state, events) | error`, the only way state changes. The events, such as `CardPlayed`, `TrickWon` or `TrucoCalled`, drive animations and sound.
- `viewFor(state, playerId)`, which projects what a player may see (hides other hands and the deck).
- `spectatorView(state)`, the full view with every hand visible, for spectators.
- `isFinished(state)` / result.

The host runs `apply`. Clients send **intents** (actions) and render the views they receive. Adding a game means implementing this contract plus its UI, without touching the session or transport layers.

### 2. Session layer (host‑authoritative star topology)

- The **host is authoritative**. It validates actions, applies them, bumps a monotonically increasing `stateVersion` and broadcasts.
- **Identity:** each install has a stable `playerId`. Each match has a `matchId`. Rejoining uses `(matchId, playerId, rejoinToken)`, not the network address.
- **Heartbeats** run in both directions so drops are detected within a few seconds.
- **Host migration:**
  - The **successor order** is deterministic and known to everyone: seat order, counting from the host. It is sent with every state update.
  - Every client keeps the **latest full authoritative snapshot** so any successor can take over without losing state. (See the trust-model decision below.)
  - When the host is lost, the next live successor promotes itself, re-advertises **the same `matchId`** and the other clients reconnect to it automatically. If that successor is also gone, the next one takes over.
  - A disconnected player, including the old host, has a **3‑minute rejoin window**. The current host can **extend it by another 3 minutes, as many times as they want**. If the window expires without an extension, the match is abandoned.
  - The game **pauses only when the missing player is needed to continue**, e.g. it is their turn to play or they must answer a call (quiero / no quiero). Otherwise play continues until the game reaches a point that needs them. The game engine tells the session layer which players it is waiting on.
  - Conflicts are resolved by the highest `stateVersion`, with successor rank as tie-break, to prevent split-brain.
- **Protocol:** versioned message envelope (`protocolVersion`, `matchId`, `senderId`, `seq`, `stateVersion`, `type`, `payload`). Messages are small, so they also fit over BLE.

### 3. Transport abstraction

One interface: `advertise`, `discover`, `connect`, `send`, `onMessage`, `onDisconnect`. Implementations:

- **Wi‑Fi LAN:** Bonjour/NSD (mDNS) service discovery plus TCP (or WebSocket) streams. This is the primary, fastest transport and works iOS ↔ Android.
- **Bluetooth LE:** GATT peripheral (host) and central (clients), with message framing and chunking over characteristics. This is the fallback when there is no shared Wi‑Fi, and it works iOS ↔ Android.
- Apple Multipeer Connectivity and Android‑only Nearby/Wi‑Fi Direct are **not** used as the primary path because they do not interoperate across platforms.

Platform permissions to remember:

- **iOS:** `NSLocalNetworkUsageDescription`, `NSBonjourServices`, `NSBluetoothAlwaysUsageDescription`, background modes if needed.
- **Android:** `NEARBY_WIFI_DEVICES`, `BLUETOOTH_SCAN`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT`, location permission on older API levels, multicast lock for mDNS.

## Decisions

1. **Tech stack: Kotlin Multiplatform.** The engine, session layer and protocol are shared Kotlin. Transports are platform implementations via `expect/actual`: NSD and BLE on Android, Network.framework and CoreBluetooth on iOS. The UI is Compose Multiplatform, with SwiftUI on iOS kept as an option.
2. **Hidden information.** The full snapshot, including every hand, is replicated to all peers and hidden only in the UI. This is accepted for a casual game among friends, and it lets any player take over as host.
3. **Rejoin window.** 3 minutes, which the host can extend by 3 minutes any number of times. If it expires without an extension, the **match is abandoned**. The game pauses only when the dropped player is needed (see Host migration).
4. **Truco defaults.** Flor is **on**. Games go to **30** (15 malas + 15 buenas). The host chooses **1v1 (2 players)**, **2v2 (4 players)** or **3v3 (6 players, with redonda and pica‑pica)**.
5. **Seating.** In the lobby, players choose their own team slot. Seats alternate between teams around the table, so the slot a player picks also sets their partners and opponents. In pica‑pica, each player faces the player sitting opposite.
6. **Spectators: in scope.** The host can turn on **sharing the match** so third parties can watch.
   - Spectators discover and join the match like players do, but they don't take a seat.
   - They see **all cards** (the full table, every hand and the score). They can't act.
   - They can join an ongoing match.
   - They are never in the host successor order, and their disconnecting never pauses the game.
   - The sharing setting is part of the match state, so it survives host migration. The host can turn sharing on or off at any time. Turning it off disconnects the current spectators.
7. **Bots** are out of scope for v1.

## Visual quality: AAA target

Graphics are a **first-class requirement**, not polish added at the end. The app should look and feel like a premium, top-tier mobile card game.

- **Table scene:** a rich, lit table, such as felt or wood, with depth, soft shadows and subtle ambient motion. Cards have a physical feel: thickness, a slight bend while dragging, realistic flips, and arcs when thrown to the table.
- **Motion:** every state change is animated. That covers dealing, playing a card, winning a trick, pardas, and scores moving. Animations are driven by game events from the engine, and players can interrupt or skip them. The target is a stable 60 fps, or 120 fps on ProMotion and high-refresh Android screens.
- **Calls as moments:** truco, retruco, vale cuatro, envido and flor get distinct, dramatic presentation (typography, effects, sound, haptics). Each call shows the avatar of the player who made it.
- **Art:** **original**, custom-illustrated Spanish-suited cards and UI art. Don't copy Fournier or other commercial deck designs. Assets are high resolution, at least @3x, with vector art where possible.
- **Audio and haptics:** sound design for cards (shuffle, deal, play), calls and ambient sound, with haptic feedback on both platforms.
- **Rendering approach:** the menus, lobby and HUD are Compose Multiplatform. The table is a dedicated rendering layer, isolated behind a `TableRenderer` boundary so it can be upgraded without touching game or session code.
  - **Decided: polished 2.5D**, built entirely in shared Compose Multiplatform code. It uses Compose/Skia Canvas, `graphicsLayer` 3D transforms (perspective flips via `rotationY` and `cameraDistance`), Skia runtime shaders for felt, lighting, foil and glow, and a lightweight in-house particle system.
  - Real-time 3D (e.g. Filament) is out of scope. The `TableRenderer` boundary keeps it possible later.
- **Accessibility:** a reduced-motion setting, color-blind-safe suit markings and scalable text, without compromising the look.

## Conventions

- Game engines are pure and deterministic: same seed plus same actions gives the same state. Every rule gets a unit test; Truco scoring edge cases (pardas, falta envido, flor) need explicit tests.
- Keep Spanish game terminology in domain code (`envido`, `truco`, `retruco`, `valeCuatro`, `flor`, `mano`, `pie`, `parda`, `irseAlMazo`) rather than inventing English names. Everything else is in English.
- UI text should be localizable, starting with Spanish (es‑AR) and English.
- The session and transport layers must never import game-specific code.
- Networking code must be testable with an in-memory fake transport, so failover can be simulated in tests.

## Repository layout

Planned Kotlin Multiplatform layout (to be confirmed when scaffolding):

```
docs/            design notes, game rules (docs/games/<game>.md)
shared/          engine API, session layer, protocol, games (pure code)
  games/truco/
androidApp/
iosApp/
```
