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
- **Decided:** falta envido is always worth `target − leading team's score` (also when tied, and in malas; no special malas rule).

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
- **Irse al mazo** (fold) concedes the current hand value to the opponents. **Implemented: pagat rule, no extra envido point.** Whether to add the house rule (1 extra point when the envido is still open on trick 1) is still **TBD**.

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
- Maldon (misdeal) is not implemented.
- "Pedir flor" (penalty for an unannounced flor) is not implemented.
- "Son buenas" is not offered: the envido/flor showdown is automatic and every declaration is shown.

## Engine decisions (implemented in `shared/games/truco`)

Code: `Cards.kt` (deck, ranking, envido/flor values), `HandFlow.kt` (deal, tricks, pardas, hand end, scoring),
`Envido.kt` (envido and flor), `Truco.kt`, `Rules.kt` (legal actions, dispatch), `Views.kt`, `TrucoState.kt`, `TrucoGame.kt`.

**Seats and deal**
- Team of seat *i* is `i % 2`. Play order is increasing seat index (anticlockwise).
- The first hand is dealt by the last seat, so **seat 0 is mano of hand 1**. The dealer moves one seat per round.
- Each deal is shuffled with `Random(seed xor handNumber * K)`, so the whole game is reproducible from the seed.

**Calls in general**
- Only the player whose turn it is may start a call (truco, envido, flor) or go to the mazo. Calls never pass the turn.
- A pending call is answered by any player of the responding team who is in the current hand. Exception: a flor duel
  (flor / contraflor / contraflor al resto) is answered only by that team's flor holders.
- Nobody can play a card or go to the mazo while a call is pending.

**Envido**
- The first bet needs: trick 1, the caller has not played a card, envido/flor not yet resolved, and no truco accepted
  yet ("el envido está primero": once the truco is accepted, envido is gone). Raises have no such restriction.
- Ladder: ENVIDO and REAL_ENVIDO may each appear **at most twice** in one chain; FALTA_ENVIDO ends the chain.
- Envido may answer a pending **TRUCO** (not retruco/vale cuatro) during trick 1 by a responder who has not played.
  The truco is suspended and is pending again, with the same caller and responders, once the envido is resolved.
- Showdown is automatic: every player in the hand declares, in order from the mano; ties go to the player nearest the
  mano. With flor off (or for flor holders in an envido), three of a suit use the best two cards.
- Envido points are scored immediately and can end the game mid-hand.

**Flor** (option `flor`, on by default)
- Only a holder of three cards of one suit can sing FLOR, under the same timing as the first envido bet, except that
  flor is still allowed after a truco has been accepted. It can be sung on the holder's turn, in answer to a pending
  envido (the envido is cancelled with no points) or in answer to a pending first TRUCO (the truco is suspended as above).
- Singing flor counts **every flor held in the hand** (partners' too, automatic declaration). Only one flor per hand.
- If the other team holds no flor, the singing team scores **3 per flor of their team** at once.
- Otherwise the other team's flor holders answer:
  - `Quiero` (con flor quiero): best flor wins **3 × all flors in the hand**.
  - `CONTRAFLOR`: if accepted, best flor wins **2 × (3 × all flors)**. (House value; pagat gives no number.)
  - `CONTRAFLOR_AL_RESTO`: if accepted, best flor wins **falta + 3 × all flors**.
  - `ConFlorMeAchico` at any level: the calling team scores **3 per flor of that team + 1**.
  - Contraflor can be raised to al resto; al resto can only be accepted or refused (achico).
- Flor ties go to the holder nearest the mano.

**Truco**
- Before any truco, the turn player may call TRUCO. After a call is accepted, only the accepting team may raise, either
  right away as the answer (`Cantar(RETRUCO)` while TRUCO is pending, meaning "quiero retruco") or later on one of its turns.
- No quiero gives the caller 1 / 2 / 3 for truco / retruco / vale cuatro, and ends the hand.

**Irse al mazo**
- The turn player folds for the **whole team**; the opponents score the current hand value (1–4). No extra envido point.

**Hand end**
- The engine emits `HandWon`, `ScoreChanged`, then `GameWon` if a team reached the target, else `HandDealt` for the next
  deal at once. Scores are not capped at the target.

**Six players**
- Rounds alternate redonda and pica-pica, starting with redonda. A pica-pica round is three 1v1 sub-hands played one
  after another. With round dealer *D*, the pairs are `(D+1+k, D+4+k)` for k = 0..2; the first seat of each pair is mano.
  Each sub-hand is its own deal (`handNumber` increases) and its points go to the team totals. The next round's dealer is D+1.
- The redonda-only check (any team at `target − 5` or more, i.e. 25 of 30 or 10 of 15) runs before **every** deal,
  so reaching it in the middle of a pica-pica round skips the remaining sub-hands.
