# Sign ground truth — transcriptions & derived rules

## About this file
**Purpose:** permanent transcription of the 2026-07-19 in-game research (screenshots in `screenshots/`, owner's notes in `in-game-checklist.md`) and the rules derived from it. This is the evidence base for `../docs/specs/sign-grammar.md`; when the two disagree, THIS file wins (it's the observation; the spec is the interpretation).
**Captured on:** EMC, res `FierendenMDS-2` (address 5496), account `FierendenMDS`, MC 1.21.x era, 2026-07-19.

## Transcriptions (finalized shop signs, front face, rendered text)

Line colors: only noted where non-default. (g) = green, (r) = red. All other text renders dark/black.

### A1 — the owner's existing shop rows (wall signs on the shop wall; containers are the blocks behind/adjacent — probably barrels for the main wall; B1/E tests used chests)

Glazed terracotta row — all `FierendenMDS` / `64` / `B 128`(g):
| Line 4 shown | Actual item |
|---|---|
| `Lime Gl Tcotta` | Lime Glazed Terracotta |
| `Green Gl Tcotta` | Green Glazed Terracotta |
| `Cyan Gl Tcotta` | Cyan Glazed Terracotta |
| `Lt Blue Gl Tcotta` | Light Blue Glazed Terracotta |
| `Blue Gl Tcotta` | Blue Glazed Terracotta |
| `Purple Gl Tcotta` | Purple Glazed Terracotta |
| `Magenta Gl Tcotta` | Magenta Glazed Terracotta |
| `Pink Gl Tcotta` | Pink Glazed Terracotta |

Stained glass row — all `FierendenMDS` / `64` / `B 128`(g):
| Line 4 shown | Actual item |
|---|---|
| `Lime Glass` | Lime Stained Glass |
| `Green Glass` | Green Stained Glass |
| `Cyan Glass` | Cyan Stained Glass |
| `Light Blue Glass` | Light Blue Stained Glass |
| `Blue Glass` | Blue Stained Glass |
| `Purple Glass` | Purple Stained Glass |
| `Magenta Glass` | Magenta Stained Glass |
| `Pink Glass` | Pink Stained Glass |

Concrete powder row — all `FierendenMDS` / `64` / `B 96`(g):
| Line 4 shown | Actual item |
|---|---|
| `Lime Con Pwdr` | Lime Concrete Powder |
| `Green Con Pwdr` | Green Concrete Powder |
| `Cyan Con Pwdr` | Cyan Concrete Powder |
| `Lt Blue Con Pwdr` | Light Blue Concrete Powder |
| `Blue Con Pwdr` | Blue Concrete Powder |
| `Purple Con Pwdr` | Purple Concrete Powder |
| `Magenta Con Pwdr` | Magenta Concrete Powder |
| `Pink Con Pwdr` | Pink Concrete Powder |

Deepslate row — all `FierendenMDS` / `64`:
| Line 3 | Line 4 shown | Actual item |
|---|---|---|
| `B 112`(g) | `Polishd Deepslate` | Polished Deepslate |
| `B 176`(g) | `Cr Deepslt Tiles` | Cracked Deepslate Tiles |
| `B 160`(g) | `Cr Deepslt Bricks` | Cracked Deepslate Bricks |
| `B 112`(g) | `Chiseld Deepslate` | Chiseled Deepslate |
| `B 144`(g) | `Deepslate Tiles` | Deepslate Tiles (fits — unabbreviated) |
| `B 128`(g) | `Deepslate Bricks` | Deepslate Bricks |
| `B 96`(g) | `Deepslate` | Deepslate |
| `B 96`(g) | `Cobbld Deepslate` | Cobbled Deepslate |

### B1 — creation sequence (wall sign attached directly to a chest's front face — this placement works)

1. **Typed skeleton** (vanilla "Edit Sign Message" GUI): lines = *(blank)* / `1` / `1000` / `#`.
2. **Intermediate state** after the first finalization step: `FierendenMDS` / `1` / `B 1K`(g) / `## PENDING ##`(r) — the server has taken over the sign (owner written, price reformatted `1000`→`B 1K`) but no item is set yet.
3. **Finalized** (after hitting the sign with the held item — Deepslate Lapis Lazuli Ore): `FierendenMDS` / `1` / `B 1K`(g) / `Dpslt Lapis Ore`.

### E — price-line variants (wall signs on chests, item Deepslate Lapis Lazuli Ore unless noted)

| Line 3 rendered | Meaning |
|---|---|
| `B 10K`(g) ` : ` `1K S`(r) | buy 10,000 · sell 1,000 (buy part green, sell part red, colon between) |
| `: 1K S`(r) | sell-only 1,000 — the leading colon is kept |
| `B FREE`(g) | free to take (item was "Spruce Sign") |

### D3 — `/res info` chat output (colored; the residence/ownership tag source)

```
~~  Residence Info  ~~        (aqua header)
Residence: FierendenMDS-2     (label aqua, value yellow)
Owner: FierendenMDS           (yellow)
Address: 5496                 (yellow)
Derelict Status: In 30 days   (orange)
Area Flags: -container{+preview|-lectern}, +move, -use   (mixed red/blue/green)
Your Flags: none
Player Flags: AltAccount, AltAccount2
```

### Owner's written observations (from the checklist)

- **A3:** finalized shop signs cannot be edited like normal signs; `/createshopmode` only swaps the sold item. Any other change = break and re-place. (So the vanilla edit GUI can't be used to inspect stored text — the mod's NBT read is the only way to see it.)
- **A4:** EMC uses its own shorthand for long names, probably hand-curated. Notorious under-abbreviation: all splash potions show just `Splash Potion` — kind not identifiable from the sign; owners work around with a second sign or a CHOOSE shop.
- **B1:** `#` is removed on finalization; color applied to buy/sell values.
- **B3/E3:** prices show metric abbreviations `1K` = 1,000 and `1M` = 1,000,000; no thousands commas.
- **F1:** shop-sign backs are blank and can't be written after creation — but text written on the back BEFORE shop creation is retained. ⇒ backs can contain arbitrary leftover text on a valid shop sign; only the front carries shop data.
- **C section:** untested (owner ran out of time) — sign↔container placement rules remain open (see spec).

## Derived rules (feed the spec)

1. **The server rewrites the sign at finalization.** Parse target = the finalized rendered grammar, not the wiki's typed skeleton. Typed forms (`1000`, `:40`, `100:40`, `#…`) appear only on not-yet-shops.
2. **Price line finalized forms:** `B <amt>` · `: <amt> S` · `B <amt> : <amt> S` · `FREE` substitutes an amount (`B FREE` observed). Buy segment green, sell segment red — a strong "this is a real shop" tell (verify at NBT level during implementation).
3. **Amounts:** integer or metric-abbreviated (`1K`, `10K`, `1M` observed/reported). Unknown: decimals (`1.5K`?), and whether K applies at exactly 1000 always. Accept `\d+(\.\d+)?[KkMm]?`.
4. **`## PENDING ##`** (red) on line 4 = shop mid-creation, no item. Recognize, don't resolve.
5. **Item-name shorthand is deterministic, per full name, width-driven, hand-curated-looking.** Observed transformations, in escalating aggressiveness: unchanged (`Deepslate Tiles`) → whole-word drop (`Stained`, `Lazuli` vanish) → vowel-ish squeeze (`Polishd`, `Chiseld`, `Cobbld`) → heavy squeeze (`Deepslt`, `Tcotta`, `Pwdr`, `Con`) → hard truncation (`Cr`, `Lt`, `Gl`). Same word can compress differently per sign (`Deepslt` in "Cr Deepslt Tiles", `Dpslt` in "Dpslt Lapis Ore") — driven by total width needed. **Every observed abbreviated token is a first-letter-preserving subsequence of its source word**, and word ORDER is always preserved. This grounds the resolution algorithm.
6. **The same rendered name can be identity-lossy** (`Splash Potion`) — resolution must support "unresolvable from sign alone."
7. **Back faces:** may hold junk; front face only for shop data (record the back raw for completeness).
8. **`/res info` chat block** is machine-parseable and the reliable residence identity source (residence name, owner, address). Passive capture only — the mod never sends commands.
9. **Placements confirmed working by observation:** wall sign attached directly to chest front (B1/E tests); the owner's main shop wall implies sign-attached-to-container-face at scale. Systematic placement matrix (C1–C9) still untested.
   *2026-07-26: no longer true — the whole C matrix was measured, and EMC's rule is deterministic. See the addendum at the end of this file; it supersedes this line.*

*2026-07-19 addendum:* the "Actual item" column above uses Minecraft's names; Shopkeeper's catalog CANONICAL name for stained glass is EMC's short form itself (`Lime Glass` — `Lime Stained Glass` is an alias), since the catalog was named after EMC's rupee-history spellings. The stained-glass sign texts therefore exact-match the catalog; the terracotta/powder/deepslate rows resolve by inference as expected (all verified by the core test suite, 95 checks green).

---

# 2026-07-26 addendum — placement matrix, server tagging, and four grammar answers

**Captured on:** EMC, owner's own residence (`FierendenMDS-2`, utopia) plus a visit to a shop on smp5, account `FierendenMDS`, 2026-07-26. **Raw answers:** `in-game-checklist-2.md` (PLAN 0.7). **Screenshots:** `screenshots/in-game-check-2/`. Written up by the following session; the checklist and screenshots are the primary record, this is the transcription.

This round tested section C of the 2026-07-19 checklist, which was skipped then. It answers the biggest open question in the project — which container a shop sign belongs to — and it turns out EMC's rule is **deterministic**, not the ambiguous mess the spec had been defending against.

## C. Placement matrix

| Row | Arrangement | Result | Evidence |
|---|---|---|---|
| C1 | Standing sign on **top** of the chest | **works** | `C1-works.png` |
| C2 | Wall sign attached to the chest's face (2026-07-19 case, re-shot) | **works** | `C2-works.png` |
| C3 | Standing sign on the ground **beside** the chest, touching it | **works — cardinal only**, diagonal fails | — |
| C4 | Wall sign on a **separate block** beside the chest (sign not touching the chest) | **works — all 6 cardinal neighbours**, diagonals fail | `C4-cardinal-works.png`, `C4-diagonals-dont-work.png` |
| C5 | Sign one block above the chest with an **air gap** | **rejected** — the container must be one of the 6 cardinally adjacent blocks | `C5-dont-work.png` |
| C6 | **Double chest**, sign on one half | **works**; stock is the combined inventory (a double chest is one inventory in vanilla, and a sign can only sit over one half — nothing in Minecraft is placed between blocks) | `C6-works.png` |
| C7 | Sign with **several qualifying containers** | **priority order, not ambiguity** — see below | `C7-a.png`, `C7-b.png` |
| C8 | **Barrel**; **shulker box** | **both work**, identically to chests | — |
| C9 | **Hanging sign** as a shop sign | **impossible** — cannot be created; confirmed in game and by an EMC forum note ([1.20 update thread](https://empireminecraft.com/threads/1-20-update-trails-tales-7-10-23.87106/)) | `C9.png` |
| C10 | What the owner's real shop actually uses | **all barrels** | — |

### The linking rule (C3/C4/C5/C7 together — the headline finding)

1. **Only the 6 cardinally adjacent blocks of the sign are searched.** No diagonals, no air gaps, no range.
2. **When more than one of those blocks holds a container, a fixed priority order decides**, relative to the sign:

   **Below > Attached > Above > East > North > West > South**

3. **A lower-priority container is never consulted, even when the winner is empty** — the customer gets "shop is out of stock" rather than the shop falling through to the next container.
4. **"Attached" is a position property, not an orientation.** An attached (wall) sign still occupies its own block; it is the block the sign visually hangs on that gets the Attached tier. Apart from Attached, **sign orientation is irrelevant** — only compass directions matter. A sign does not have to face its container.

*Owner's caveat, kept verbatim in spirit:* the order is what extensive in-game testing showed ("appears to be"), not a quotation from EMC's source.

### Two consequences the owner recorded separately, both load-bearing

- **A shop sign finalizes wherever it is placed.** "Placement can not fail, since the location of a shop container is not checked when placing a shop sign. It is only checked when a player attempts to buy/sell." This is visible in `C4-diagonals-dont-work.png`: the rejected diagonal signs are fully finalized (owner line, green price, item name) and yet link to nothing. **A finalized sign is therefore not evidence of a link** — the geometry rule above is the only way to know.
- **Several shop signs may legitimately link to the SAME container** (owner-verified; all of them work). Different signs on one container may sell different items out of one shared inventory — the owner has not tested that specific combination but expects it to work. This is normal shop design, not an error case.

Also: breaking a shop sign requires crouching (an EMC anti-accident measure) and returns a blank vanilla sign — the text is not recoverable, so a mis-placed sign is retyped.

## D. Server & residence tagging

- **D1 — the tab list names the current server in its header:** `Empire Minecraft » UTOPIA` (`D1-tab.png`) and `Empire Minecraft » SMP5` (`tab-menu-smp5.png`). Uppercase, `»` separator, two samples. The bracketed prefix on each *player* row (`[U]`, `[5]`, `[3]`) is that player's current server, not the viewer's, and not a residence.
- **D2 — nothing is painted on the sidebar** consistently (a compass and event boss bars exist; neither names the server). `/res info` remains the only reliable residence source. `D2-res-info.png` re-confirms the 2026-07-19 D3 block format exactly — labels `Residence:`, `Owner:`, `Address:`, then derelict status and flags.

## Grammar answers (the optional extras)

- **B2 — a `#custom` sign loses its `#` on finalization** (`B2-custom.png`). Closes OQ1: a custom-text sign is textually indistinguishable from an unrecognised abbreviation, so it ends up unresolved rather than mislabeled — the safe outcome the spec assumed.
- **A5 — the "old method" (typing a real item name, no `#`) still works** and produces a sign identical to the new method (`A5-old-method.png`). It is single-step, so there is no "before" state. **An invalid item id erases the sign** and chats an error. Closes OQ2.
- **E4 — a finalized CHOOSE sign's line 4 reads `[CHOOSE]`, with square brackets** (`E4-Choose.png`: `AnotherPlayer3` / `1` / `B 500`(g) / `[CHOOSE]`, beside a decorative "Assorted Diamond Hoes" sign). Closes OQ4. The price line is an ordinary buy line.
- **Legacy signs have NO colour formatting** (`sign-pre-format.png`, `tab-menu-smp5.png` — an old shop on smp5: `anotherplayer2` / `4` / `B 28 : 16 S` / `Blaze Rod`, every line plain black). EMC added the green/red price styling a few years ago and **did not retro-fit existing signs**; the owner verified these old signs still function as shops. Colour is therefore **evidence, never a requirement** — the mod will meet uncoloured shop signs on EMC for as long as those shops stand. Note the dual price form renders identically apart from colour (`B 28 : 16 S`).

---

## Addendum, 2026-08-10 — the first real capture run on EMC (checklist #3, sections A–C)

**Source:** 225 capture records written by the mod itself on **utopia**, residence `FierendenMDS-2` (address 5496), 02:07:59Z–02:20:04Z on 2026-08-11 UTC, over 224 distinct shop signs. This is the first ground truth produced *by the mod* rather than by a human reading signs, and it is a far larger sample than checklists #1 and #2 combined. Screenshots: `research/screenshots/checklist-3/`. Raw log kept outside the repo — see the JOURNAL entry for why.

**What the population looks like** — useful because every earlier estimate of "what an EMC shop is like" was drawn from a handful of signs:

- **224 barrels, 1 chest. No double chests.** The owner's shop is barrels almost exclusively, as D-17 anticipated.
- **224 wall signs (spruce), 1 standing sign (dark oak).** 224 links are *attached*; exactly one is *below*. **No diagonals, no gaps, no remote signs linked** — consistent with D-17 throughout.
- **One sign per container, every time.** D-19's several-signs-one-container case did not occur once here; it remains real (it was observed in #2) but it is not the common shape.
- **`linkAmbiguous` is false on all 225.** The priority rule never had to break a tie on this res, so D-17's *ordering* is consistent with 224 real shops while its **tie-break half remains untested on real ground**.
- **224 of 225 containers are hopper-fed** (`feeder`), none draining. The shop is built on hopper restocking, which raises the stakes on the still-open question of whether EMC counts hoppers as containers in its own search.

**Sign grammar, measured at scale** (all 225 parsed as SHOP; zero unparseable, zero PENDING):

- **Price line is `B <number>` in every single case.** Range **4r to 1,152r**. **No `K`/`M` abbreviation anywhere** — so EMC's metric threshold is **above 1,152**, higher than the 1K the spec assumed. The parser accepts both forms, but the metric forms are still unverified against real EMC output.
- **No sell prices at all.** 225 buy-only signs; the `: <amt> S` and `B x : y S` forms are untested on real ground (the only real sample remains the legacy smp5 sign in the section above).
- **Lot line takes three values only:** `64` (207), `16` (16), `1` (2). Nothing exotic.
- **Every price line carries the green buy styling.** No legacy uncoloured signs on this res.
- **EMC sends the client exactly what it renders.** `Bubble Coral Blck` on screen, `"Bubble Coral Blck"` in the log, character for character, with the styling on the price line only. **This closes OQ5's server half** — the last piece of the sign-reading question.

**Two shops where sign and stock disagree** — recorded here as observation; the interpretation and the code consequences are checklist #3 findings F-1/F-2 and PLAN 4.4:

| Sign at | Sign line 4 | Container holds |
|---|---|---|
| `1336,67,1262` | `Honey Block` | `minecraft:honeycomb_block` × 1,728 |
| `1337,67,1262` | `Honeycomb Block` | `minecraft:honey_block` × 1,728 |
| `1305,67,1267` | `Melon` | `minecraft:melon` (the block) × 1,728 |

The first two are adjacent, both signs face south, and each links to the barrel it hangs on — the mod is not crossing them, so the barrels themselves appear cross-stocked. **Pending the owner's inspection of those two barrels.** The third is an EMC naming question: does a sign reading `Melon` mean melon slices (Shopkeeper's catalog says EMC calls slices "Melon") or the melon block that is actually in the barrel?

---

## Addendum, 2026-08-11 — the owner's answers to checklist #3 sections D–F, and four rules we did not have

**Source:** the owner's own in-game experiments on utopia, deliberately set up to answer the open questions rather than observed in passing. Screenshots: `research/screenshots/checklist-3/D7/`. Four of these are new *rules*, not samples, and two of them change code (D-29, D-30).

### The item-match rule — the big one

**An EMC shop sign carries a configured item of its own, and it will only sell that item out of the linked container.** If the container holds something else, the shop tells the customer it is **out of stock**. Confirmed by the owner, who had deliberately swapped the contents of the Honeycomb/Honey pair recorded in the previous addendum: both those shops are unbuyable, not mislabelled.

Consequences, recorded as **D-29**: counting the *resolved item* rather than the container's total is EMC's own rule; "the container holds none of the sign's item" genuinely means **0 in stock**; and the sign — not the container — is authoritative for what a shop is selling.

### Containers: the wiki's list is incomplete

The wiki names barrels, chests, trapped chests and shulker boxes. The owner tested further: **a furnace, a dropper, a dispenser and a hopper all work as shop containers too.** Not exhaustively tested, but the reasonable reading is any inventory-holding block, under the same positional priority. Recorded as **D-30**; the mod's eligible set is too narrow (PLAN 4.5).

Note the interaction the owner pointed out: it is possible to build a shop that unintentionally sells out of its **hopper** instead of its barrel. The item-match rule limits the damage — the hopper still only sells the sign's configured item — but the *stock* would be whatever is in transit.

### How EMC renders prices — measured, not inferred

`K` and `M` are the only suffixes, and **EMC abbreviates only when doing so loses nothing** (no rounding):

| Typed | Renders |
|---|---|
| 1000 | `1K` |
| 1001 | `1001` |
| 9999 | `9999` |
| 10000 | `10K` |
| 10001 | `10001` |
| 1000000 | `1M` |
| 1000000000 | `1000M` |
| 1000000001 | `1000000001` |

Plus a length rule: **a number too long to fit the sign row is rejected at creation** — `B 1000000000000` is refused, and a dual sign `1000001:1000001` is refused while `1000000:1000000` is accepted and renders `1M : 1M`.

Two open questions close on this. **OQ3 (decimal metric amounts, `1.5K`) cannot occur** — abbreviation happens only where it is exact, so a fractional form is never produced. **OQ6 (metric lot quantity)** likewise has no observed instance. The shipped parser was checked against every row of the table above and reads all of them correctly, including the unanticipated **`1000M` → 1,000,000,000**; no parser change is needed, only test rows.

### Previews do not open a capturable window — with one untested exception

The owner right-clicked both a **Preview sign** and a **Choose sign**. In both cases a display **based on a double chest** opens on screen, and **the mod said nothing and its capture count did not move.** The prediction in checklist D6 holds: a preview is opened by clicking a *sign*, and the mod only notes clicks on *containers*. This is the answer the 2026-07-28 review's F4 was worried about, and it is the reassuring one.

**Still untested, and it is the one that matters:** EMC residences have an advanced **flag** letting visitors preview the contents of *all* chests on the residence, with no preview sign involved (<https://empireminecraft.com/wiki/flags-advanced/>). If that flag makes right-clicking an actual container block open a window, the mod's container-click path would fire on someone else's shop. Testing it needs another player's residence with the flag set. Tracked as PLAN 4.6.

### Odd shapes, now real instead of fabricated

- **Double chest, one sign:** ✅ correct — `Cr Deepslt Tiles` → Cracked Deepslate Tiles, 32 in stock.
- **Double chest, two signs, different items:** ✅ both correct and separately counted — White Wool 59, Orange Wool 62 from the same chest. D-19's multi-sign case, on real ground at last. Both signs were standing signs above the chest.
- **Remote Shop Sign, several blocks from its container:** records **nothing** — the accepted limitation, confirmed.
- **Remote Shop Sign placed next to a container:** records like an ordinary sign. Worth stating precisely, because it is a latent trap rather than a success: the mod linked it *geometrically*, and it was right only because the owner put it beside the container it was configured for. A remote sign standing next to some *other* container would be recorded against that one.
- **A finalized remote sign is visually identical to a normal one** — same text, same styling. There is no way to tell them apart from the client, which is why the limitation is permanent.

## 2026-08-12 addendum — the residence preview FLAG fires, and the mod recorded a stranger's shop (PLAN 4.6)

**Method:** the owner found a residence with EMC's advanced **preview flag** set, walked to a shop barrel selling **red terracotta** (`B FREE : FREE S`), and right-clicked the *container* — no preview sign involved. Recording was on.

**Result: ⚠️ it opened, and the mod wrote it down.** One record, appended to the live log at `2026-08-13T02:36:46Z`:

- sign `AnotherPlayer` / `1` / `B FREE : FREE S` / `Red Tcotta` on a birch wall sign (position withheld — another player's residence), owner line in dark aqua
- container `minecraft:barrel` directly behind it, `feeder: true`, **255 red terracotta in four stacks**
- `resolve: CONFIRMED — Red Terracotta`, `server: utopia`, `linkAmbiguous: false`
- parse notes included *"sign owner AnotherPlayer is not one of your accounts"* — **the mod knew, and recorded it anyway**

Three details that shaped the fix rather than merely decorating it:

1. **It is a real container screen at the real block.** The window carried the barrel's own contents and the mod bound it to the actual block position, so this is not a plugin GUI the mod could learn to tell apart. Whatever EMC's preview flag does server-side, from the client it is indistinguishable from opening your own barrel.
2. **`res` was `null`.** No `/res info` had been run there, so the record does not even say whose residence it was. This is why the guard is keyed on **the sign's owner line** and not on the residence — a residence-based rule would have let this exact capture through.
3. **The export would have dropped it** (`ShopExport.isMine` counts it as `foreign`), so it could never have reached a Shopkeeper CSV. Checked against the owner's real files afterwards: of 230 records in the test instance's log, **1** is another player's, the export drops it, and `shopkeeper-inventory.csv` is clean. The problem was the local log, not the export.

**Consequence:** **D-36** — the sign's owner now decides whether there is a record at all, hard-enabled in the build (`Config.FOREIGN_CAPTURE_AVAILABLE = false`) rather than left as a setting. Opening somebody else's shop now writes nothing and says so in chat. Capture-probe **case 13** is the regression case.

---

## Addendum, 2026-08-16 — EMC on Minecraft 26.2: what changed (almost nothing) and what ViaBackwards does to an old client

EMC upgraded from Minecraft 1.21.11 to **26.2**, running ViaBackwards so 1.21.x clients still
connect. The owner walked their whole utopia residence **twice within seven minutes** — once on a
26.2 client, once on the 1.21.11 client through ViaBackwards — having first built two shops selling
items that exist only in 26.2 (**Sulfur** and **Cinnabar**) specifically to test the substitution
question. Both logs are the mod's own output; this addendum records what they show.

### 1. EMC's own formats did not change — the whole ground-truth document still stands

This was the phase's biggest unmeasured risk: a server upgrade usually brings plugin updates, and
every rule in this document was measured on 1.21.11. Nothing moved.

| Measured | Before (2026-08-14, 224 signs) | After (2026-08-16, 226 signs, both clients) |
|---|---|---|
| Price-line styling | `dark_green` × 224 | `dark_green` × 226 |
| Signs parsed as `SHOP` | all | all, on both clients |
| Priority-rule ties (`linkAmbiguous`) | none | none |
| Residence block (`/res info`) | read | read — every record carries `FierendenMDS-2` |
| Tab header (sub-server, D-18) | read | read — every record carries `utopia` |

Prices, lot quantities, stock counts and the parsed sign text are **identical across the two
clients on all 226 shops**, as is the full colour-run structure of every sign.

### 2. ViaBackwards substitutes unknown items — the finding, and the shape of it

An item added after 1.21.11 does not exist in the old protocol, so Via must show the old client
*something*. It shows a visually similar old block:

| Shop sign | 26.2 client sees | 1.21.11 client is handed |
|---|---|---|
| `Cinnabar` | `minecraft:cinnabar` | **`minecraft:granite`** |
| `Sulfur` | `minecraft:sulfur` | **`minecraft:sandstone`** |

The **stock counts are correct on both** — it is the identity that is wrong, and nothing on screen
says so. This is the failure shape this project likes least: silent, confident, and indistinguishable
from a real reading.

**The mod did not fall for it.** D-29 (from PLAN 4.4, written for cross-stocked shops and not for
this at all) requires that a container may *confirm* a sign, never *replace* it: the sign says
Cinnabar, the container says Granite, they are different items and the container's claim came from
inference — so the container's answer is refused. Both shops recorded **UNRESOLVED**, kept their own
sign text, taught the dictionary nothing, and were named in `unresolved.txt`. Confirmed in the real
files: the 1.21.11 `learned-names.properties` has no `cinnabar=` or `sulfur=` key, and the inventory
CSV holds 224 rows from 226 shops — dropped, not mis-filed.

**The substitution labels itself** *(added 2026-08-16, checked after the owner asked how likely a
name collision really is)*. The substituted stacks are not merely the wrong block — they carry the
**real name as their display name**, prefixed with the version that introduced the item:

| Client | stack `id` | stack `name` |
|---|---|---|
| 26.2 | `minecraft:cinnabar` | `Cinnabar` |
| 1.21.11 via Via | `minecraft:granite` | **`26.2 Cinnabar`** |
| 26.2 | `minecraft:sulfur` | `Sulfur` |
| 1.21.11 via Via | `minecraft:sandstone` | **`26.2 Sulfur`** |

Every capture record stores both fields, so **the truth is already in the log** — the resolver simply
never consults display names, and must not (D-40: a renamed stack would otherwise teach the
dictionary somebody's nickname). The owner's reasoning about how Via chooses — matching colour and
texture, as a nautilus once rendered as an octopus wearing a "Nautilus" name tag — is consistent with
both substitutions here: granite for cinnabar, sandstone for sulfur.

⚠️ **Do not read this as "old clients are fine."** The guard held because *Cinnabar* and *Granite*
share no words. An item whose substitute resembles its sign text could still confirm wrongly, because
the protection is D-29's general shape and not a check for Via. Recorded as **D-42**: the 26.2 build
is the accurate one; the 1.21.11 build is a safe but **lossy** fallback that silently loses every
item added since 1.21.11 — and tells you which ones.

### 3. Two things worth not rediscovering

- **A no-catalog install now resolves *better* than it used to.** The 26.2 instance was created with
  an empty `catalog.path` and still resolved **225 of 226** shops, because the shipped 223-name seed
  (PLAN 4.3/4.9) does the work `items.xml` used to. The one it missed, `Dark Prismarine`, has an
  **empty barrel** — sold out, so the container cannot confirm it and there is no catalog to ask.
  That is correct behaviour, not a defect.
- **The two vocabularies are still two vocabularies.** With no catalog the export writes Minecraft's
  names (`Lime Stained Glass`, `Block of Gold`, `Mycelium`, `Stone Bricks`); with `items.xml` it
  writes Shopkeeper's (`Lime Glass`, `Gold Block`, `Mycel`, `Stone Brick`) — 32 rows differ on this
  shop. Shopkeeper's importer wants its own spellings, so a real import needs `catalog.path` set
  (PLAN 6.9). The exception is `Melon`, where the *no-catalog* answer is the right one and the
  catalog's `emcNames` alias is the known-bad one (PLAN 4.4).
