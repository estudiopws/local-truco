# Truco Argentino: implementation notes

Source: https://www.pagat.com/put/truco_ar.html. This is a summary for the engine. Where the source is ambiguous, the decision we need is marked **TBD**.

## Players and seating

- **2 players** (1v1), **4 players** (2v2, partners opposite), **6 players** (3v3, teams alternate). All three are in v1.
- Players pick their own team slot in the lobby. Seats alternate between teams around the table.
- Play and deal go **anticlockwise**. The deal passes to the right after each hand.
- **Mano:** the player to the dealer's right, who leads trick 1 and wins ties. **Pie:** the last player of each team to play; the dealer's team pie is the dealer.

## Deck and ranking

40-card Spanish deck: oros, copas, espadas, bastos; ranks 1–7, 10, 11, 12. Three cards each.

Trick ranking, highest first:

1. 1 espadas
2. 1 bastos
3. 7 espadas
4. 7 oros
5. all 3s
6. all 2s
7. 1 oros = 1 copas
8. 12s
9. 11s
10. 10s
11. 7 copas = 7 bastos
12. 6s
13. 5s
14. 4s

Cards in the same row tie. There is no obligation to follow suit.

Envido/flor values: 1–7 count at face value; 10, 11 and 12 count 0.

## Tricks and pardas

- Highest card wins. If the top cards belong to the same team, that team wins the trick, and the first player who played a top card leads next.
- If the top cards are tied across teams, the trick is a **parda**. The previous leader leads again (in trick 1, the mano).
- Winning the hand:
  - No pardas: best of 3.
  - One parda: the winner of the first non-tied trick wins. If trick 1 is a parda, trick 2 decides. If trick 2 or 3 is a parda, the winner of trick 1 wins.
  - Two pardas: the winner of the single non-tied trick wins.
  - Three pardas: the mano's team wins.
- An unraised hand is worth 1 point.

## Envido

- **Value:** for two cards of the same suit, add their values plus 20. Otherwise, take the highest single card. Range 0–33.
- **Timing:** only before the player has played their first card. Envido may interrupt a pending truco ("el envido está primero"); the truco is answered after the envido.
- **Bets:**
  - Envido: +2
  - Real envido: +3
  - Falta envido: the points the leading team needs to win
- **Raise ladder:** Envido can be followed by Envido, Real or Falta. Real can be followed by Real or Falta. Falta can only be accepted or refused.
- **Quiero:** the winner scores the sum of the accepted bets, or the falta value.
- **No quiero:** the betting side scores the previously accepted total, or 1 if only one bet was made. Example: Envido, Real, Real, no quiero scores 5.
- **Showdown:** the mano declares first, then anticlockwise. A player may concede with "son buenas". Ties go to the player nearest the mano, so the dealer loses all ties.
- Envido is scored **before** truco, so it can end the game.
- **TBD:** the falta value when scores are tied, and how it behaves in malas.

## Flor (optional rule, configurable; **on by default**)

- **Holding:** three cards of one suit. Value is the sum of the three values plus 20. It must be announced before the holder plays their first card, and it cancels envido.
- **Base:** 3 points per flor announced, to the best flor. Ties go to the player nearest the mano.
- **Responses:**
  - Contraflor: accept at 3 per flor
  - Contraflor al resto: game-winning points, plus 3 per flor
  - Con flor me achico: concede; the opponents get 3 per flor + 1
- **Pedir flor (penalty):** after the hand, a player can claim an opponent held an unannounced flor.
- **Variants:**
  - With no flor, a three-of-a-suit hand uses its best two cards for envido.
  - Three-picture flor = 30.

## Truco

- Any player may call it, at any time on their turn. Either opponent answers for the team.

| Call        | Accepted value | No quiero gives the caller |
|-------------|----------------|----------------------------|
| (none)      | 1              | –                          |
| Truco       | 2              | 1                          |
| Retruco     | 3              | 2                          |
| Vale cuatro | 4              | 3                          |

- Only the team that **accepted** the last level may raise ("Quiero retruco"). It may do so immediately or later in the hand.
- **Irse al mazo** (fold) concedes the current hand value to the opponents. If the envido is still open on trick 1, it also concedes 1 extra for envido. **TBD:** confirm this house rule. pagat treats the fold as "no quiero" only.

## Scoring and game end

- Target is **30 points** (the default): 15 malas then 15 buenas. Variant: 15 points.
- Order within a hand: flor, then envido, then truco. The game ends as soon as a team reaches the target.

## 6 players

- Alternate **redonda** (a normal 3v3 hand) and **pica‑pica** (three 1v1 hands between opposite players).
- Only redonda is played once a team reaches 25 (10 buenas).
- In scope for v1. The host chooses 1v1, 2v2 or 3v3 when creating the match.
- **Pica‑pica pairing:** each player faces the player sitting opposite (seat *i* vs seat *i+3*). Players choose their own team slot in the lobby, so they decide who they face.

## Out of scope for the engine

- Señas (signals) are a social mechanic; they are not implemented.
- Maldon (misdeal) is an optional variant: **TBD**.
