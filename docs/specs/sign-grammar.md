# Sign grammar & parser spec

## About this file
**Purpose:** the implementable specification for `ShopSignParser` and the name-resolution pipeline — grammar, classification rules, algorithm, and the unit-test table. Evidence base: `../../research/sign-ground-truth.md` (2026-07-19 in-game captures); when in doubt, the observation wins. A working document: implementation may refine details, but every refinement that contradicts a test row needs a dated note here.

## 1. Input

The parser is **pure Java, zero Minecraft imports** (see ARCHITECTURE). Input per sign:

```
SignInput {
  frontLines[4]   // plain text after flattening text components and stripping § codes
  frontStyles[4]  // per-line list of (text-run, color) — kept because green/red mark buy/sell
  backLines[4]    // same treatment; recorded, not parsed for shop data
}
```

The capture layer produces this from the sign block entity's NBT (1.20+ signs store front/back text separately, each line a text component). The parser must work from `frontLines` alone; `frontStyles` only *raises confidence* (see §3.4) so that captures from sources without style info still parse.

## 2. Output

```
ParsedSign {
  kind        // SHOP | PENDING | CHOOSE | NOT_SHOP
  owner       // line 1, when kind != NOT_SHOP
  lotQty      // line 2 integer
  buy, sell   // each: null | FREE | integer rupees (metric-expanded)
  itemText    // line 4 verbatim (SHOP only)
  confidenceNotes // e.g. "price line had buy-green/sell-red styling"
}
```

Item RESOLUTION (itemText → catalog item) is a separate stage (§4) so the parser stays total and dumb.

## 3. Classification & line grammars

Evaluate in order; first match wins.

### 3.1 Line 1 — owner
Minecraft username: 1–16 chars of `[A-Za-z0-9_]` after trimming. Anything else ⇒ `NOT_SHOP`. (Observed: plain black `FierendenMDS`.)

### 3.2 Line 2 — lot quantity
Integer ≥ 1, plain digits (observed `1`, `64`). Tolerate leading/trailing spaces. Non-integer ⇒ `NOT_SHOP`. (Unknown: whether the server ever metric-abbreviates huge lots — accept `<int><K|M>` too, expand, and log a `confidenceNote`; no example seen.)

### 3.3 Line 3 — prices (finalized forms; the server REWRITES this line)
```
priceLine := buyPart | sellPart | buyPart ' : ' sellPart
buyPart   := 'B ' amount
sellPart  := ': ' amount ' S'  |  amount ' S'    // leading colon observed on sell-only signs;
                                                  // in the dual form the middle ' : ' separator
                                                  // may own the colon — accept both shapes
amount    := int | dec 'K' | int 'K' | dec 'M' | int 'M' | 'FREE'   (case-insensitive K/M/FREE)
```
Metric expansion: `1K`=1000, `10K`=10000, `1M`=1000000; decimals like `1.5K` are UNVERIFIED but accepted (`confidenceNote`). Strip an optional trailing `r` on amounts (wiki-era examples show `100r`; not observed on finalized signs). Whitespace between tokens is flexible.
A line 3 matching none of these ⇒ `NOT_SHOP` (this correctly rejects typed-but-unfinalized skeletons like `1000` or `100:40` — a raw number with no `B`/`S`/colon marker is not a finalized shop).

### 3.4 Style check (confidence, not gate)
When `frontStyles` shows the buy part green and/or sell part red (observed on every real shop), note it. A sign that parses but has NO styling is still accepted (styles may be lost by some capture path) with a lower-confidence note.

*2026-07-26 (PLAN 0.7, owner observation — this is now a load-bearing rule, not a defensive one):* **EMC's colour formatting is not retro-fitted to old signs.** It was added a few years ago; shop signs created before it render entirely in plain black and **still work as shops** — observed on smp5: `anotherplayer2` / `4` / `B 28 : 16 S` / `Blaze Rod`, no green, no red (`research/screenshots/in-game-check-2/sign-pre-format.png`). Uncoloured shop signs are therefore a permanent population on EMC, not a capture-path artefact. Colour must never become a gate, in this parser or in any confidence filter downstream, and the test table carries explicit rows for it (T31/T32). The dual price form renders identically apart from colour.

### 3.5 Line 4 — the fork
1. `## PENDING ##` (any spacing/case) ⇒ kind `PENDING` (mid-creation, no item — owner+prices are already server-written; record, don't resolve).
2. `choose` optionally followed by `N` or `N-M` (case per wiki examples; accept any case) ⇒ kind `CHOOSE` (multi-item shop; item data lives in the dialog, out of scope by owner decision — record its existence).
   *2026-07-26 (PLAN 0.7 — closes OQ4):* the **finalized** rendering is `[CHOOSE]`, in square brackets, uppercase, with an ordinary price line (observed: `AnotherPlayer3` / `1` / `B 500`(g) / `[CHOOSE]`). Accept optional surrounding `[`…`]` around the whole token — the un-bracketed forms in this table are the wiki's typed spelling and stay accepted.
3. Otherwise ⇒ kind `SHOP`, `itemText` = the line verbatim. This includes `#`-prefixed custom text (see Open questions — finalized custom-sign rendering unverified; a leading `#` in itemText should mark resolution status CUSTOM immediately).

## 4. Item resolution (itemText → catalog item + confidence)

Runs against the item catalog: Shopkeeper's `items.xml` (1,878 names + aliases) when available locally — **never bundled** (mod D-06) — plus the mod's own **learned dictionary**. No catalog ⇒ everything UNRESOLVED-with-rawtext, which is still useful output.

Pipeline (first hit wins):
1. **Exact** (case-insensitive, after trimming + collapsing internal whitespace) against display names and aliases ⇒ `EXACT`. (Real hits: `Deepslate`, `Deepslate Tiles`, `Deepslate Bricks`.)
2. **Learned dictionary** — persisted map of sign-text → item, seeded by container-confirmed captures (§5 of capture spec) and shippable as a starter file ⇒ `LEARNED`.
3. **Word-alignment inference** ⇒ `INFERRED` / `AMBIGUOUS`:
   - Tokenize itemText and each candidate item name into words.
   - A sign token **matches** an item word iff same first letter (case-insensitive) AND the token is a **subsequence** of the word (`Tcotta` ⊆ `Terracotta`, `Dpslt` ⊆ `Deepslate`, `Cr` ⊆ `Cracked`).
   - The token sequence must align to the item's word sequence **in order, allowing item words to be skipped** (EMC drops whole words: `Stained`, `Lazuli`).
   - Score alignments: prefer (a) consuming the item's LAST word (`Lime Glass` → prefers `Lime Stained Glass`, which ends in Glass, over `Lime Stained Glass Pane`, which leaves `Pane` dangling), then (b) fewer skipped words, then (c) fewer candidates tied.
   - One best candidate ⇒ `INFERRED`. Ties ⇒ `AMBIGUOUS` with the candidate list. None ⇒ `UNRESOLVED`.
4. **Container confirmation** (only in container-linked captures): the item actually in the linked container ⇒ `CONFIRMED`, and the (itemText → item) pair is written to the learned dictionary. This is the self-improving loop — and the only resolver for identity-lossy signs (`Splash Potion`).

**Never silently guess:** anything below `INFERRED` must surface in exports as unresolved/ambiguous rather than picking a candidate.

**Dated note, 2026-08-11 (PLAN 4.4, D-29) — step 4 may confirm the sign, never overrule it.** Container confirmation runs *first* in the implementation and that does not change; what changed is what it is allowed to conclude. EMC's own rule, established in game on 2026-08-11: **a shop sign carries a configured item and sells only that item; contents that do not match are an out-of-stock shop, not stock.** So:

- When the sign text is itself an **exact** catalog hit (or a learned pair) and the container's match to a **different** item came from **step 3's inference**, the container loses. The record keeps the sign's item, states that the container holds something else, and **teaches the dictionary nothing**. Real case: `Honey Block` over a barrel of Honeycomb Blocks — `honey` is a subsequence of `honeycomb`, so inference "matched", and the shop was filed as CONFIRMED Honeycomb Block when in truth it was a Honey Block shop with nothing sellable in it.
- An **exact** container hit still confirms, whatever the sign resolved to on its own. Two independent sources naming the same item is the opposite case.
- **Exception, and it is the one that keeps this from crying wolf:** a sign text that is a **prefix of the container's item name** is EMC's ordinary trailing-word shorthand, not a contradiction — `Red Nether Brick` over a barrel of `Red Nether Bricks` is a working shop. Found by replaying 229 real captures against the new rule; without the exception it produced a false out-of-stock warning on a shop that sells fine. Abbreviation *inside* a word (the Honey/Honeycomb shape) is not covered by the exception, which is the point.

**Dated note, 2026-08-13 (PLAN 4.3, D-38/D-39) — the mod now ships a dictionary, and the no-catalog path finally uses one.**
- **A built-in dictionary** (`emcshopscribe/seed-names.properties`, 223 names) sits at the LEARNED tier: consulted after an exact catalog hit, before inference, and upgraded through the catalog when one is loaded, so it costs a catalog user nothing and gives a catalog-less one real item names. It is **generated** from a real capture log by `gradlew seedDictionary` with the catalog switched off (D-27), holds only container-confirmed pairs, and is kept separate from the player's own file — theirs wins any disagreement.
- **The dictionary is now reachable without a catalog (D-39).** The "no catalog ⇒ UNRESOLVED" check used to sit above the dictionary lookup, so a name the player had already confirmed from their own barrel was forgotten on the next sign. It now sits after the dictionary and before inference: inference needs a vocabulary to search, remembering does not.
- **New ground truth, and it bounds what inference can ever do: EMC's shorthand sometimes reverses Minecraft's word order.** Five of the owner's shops are signed `Gold Block`, `Iron Block`, `Quartz Block`, `Bamboo Block`, `Resin Block` over containers of **`Block of Gold`**, `Block of Iron`, and so on. Word-alignment matches dropped and abbreviated words, **never reordered ones**, so no amount of tuning the scorer reaches them; they were the only shops the first seeding pass refused.

  > **Superseded the same day, 2026-08-13 (PLAN 4.9, D-40) — they are confirmable after all, through a name inference never had.** The owner pointed out that an item carries a **second name**: `Block of Gold` has the id `minecraft:gold_block`, which is EMC's word order exactly. That form is now attached to each container item as an **alias**, so these five confirm from their own containers and the seed holds them. The finding above stands — inference still cannot reorder words — but the conclusion drawn from it was wrong: the answer was not a cleverer scorer or a manual teach command, it was **using evidence the record already carried**. Measured over 224 real shops before building it: sign text matched both name forms 131 times, the id form alone 5 times, the display name alone 0 times.

**Dated note, 2026-11-02 (D-52) — two tie-breaks and one limit, from a 1,214-text scan.** None contradicts a test row.
- **Ties:** of names that fit equally (same last-word and skipped-word score), more sign words equal to their word wins, then more sign words that start their word. `Flow Pattern` is Flow, not Flower; `Smth Stone Slab` is Smooth Stone, not Smooth Sandstone; `We Copper Grate` is Weathered, not Waxed. `W Chisel Copper` still ties, and is settled by a name checked by hand.
- **A one-word sign must be the name's last word.** `Membrane` is still Phantom Membrane, while `Cold` no longer becomes Cobbled Deepslate.
- **The game's names are tried first for every export but the Shopkeeper file**, and items sharing a display name are named by their id (`Creeper Banner Pattern`), so `Creeper Pattern` resolves.

**Known limitation, same note — a wrong catalog alias can still move an item.** Shopkeeper's `items.xml` lists `Melon` as EMC's name for **Melon Slice**; the owner disproved it in game (a slice sign renders `Melon Slice`), so a barrel of melon *blocks* — Minecraft's `Melon` — exports as slices. A guard refusing the rename for "generic" names was written and **reverted**: it broke `Clay`, where the identical-looking alias is correct, and no name-based rule separates the two. Half-fixing it gains nothing either, since Shopkeeper's importer applies the same alias to whatever name the CSV carries. The fix belongs in the catalog.

## 5. Test table

Format: four front lines → expected. (g)/(r) mark styling where it matters. Rows marked **[real]** are verbatim 2026-07-19 observations; **[syn]** are synthesized; **[unv]** encode accepted-but-unverified behavior.

| # | L1 / L2 / L3 / L4 | Expect |
|---|---|---|
| T01 [real] | `FierendenMDS` / `64` / `B 128`(g) / `Lime Gl Tcotta` | SHOP buy=128 sell=∅ qty=64; resolve INFERRED → Lime Glazed Terracotta |
| T02 [real] | … / `Lt Blue Gl Tcotta` | INFERRED → Light Blue Glazed Terracotta |
| T03 [real] | … / `Lime Glass` | INFERRED → Lime **Stained** Glass (NOT …Glass Pane — last-word rule) |
| T04 [real] | … / `Light Blue Glass` | INFERRED → Light Blue Stained Glass (unabbreviated first words) |
| T05 [real] | … / `B 96`(g) / `Lime Con Pwdr` | buy=96; INFERRED → Lime Concrete Powder |
| T06 [real] | … / `B 112`(g) / `Polishd Deepslate` | INFERRED → Polished Deepslate |
| T07 [real] | … / `B 176`(g) / `Cr Deepslt Tiles` | INFERRED → Cracked Deepslate Tiles |
| T08 [real] | … / `B 112`(g) / `Chiseld Deepslate` | INFERRED → Chiseled Deepslate |
| T09 [real] | … / `B 144`(g) / `Deepslate Tiles` | EXACT → Deepslate Tiles |
| T10 [real] | … / `B 96`(g) / `Cobbld Deepslate` | INFERRED → Cobbled Deepslate |
| T11 [real] | `FierendenMDS` / `1` / `B 1K`(g) / `Dpslt Lapis Ore` | buy=1000; INFERRED → Deepslate Lapis Lazuli Ore (skip `Lazuli`) |
| T12 [real] | `FierendenMDS` / `1` / `B 1K`(g) / `## PENDING ##`(r) | PENDING (owner+buy parsed; no item) |
| T13 [real] | `FierendenMDS` / `1` / `B 10K : 1K S`(g,r) / `Dpslt Lapis Ore` | SHOP buy=10000 sell=1000 |
| T14 [real] | `FierendenMDS` / `1` / `: 1K S`(r) / `Dpslt Lapis Ore` | SHOP buy=∅ sell=1000 (leading colon kept) |
| T15 [real] | `FierendenMDS` / `1` / `B FREE`(g) / `Spruce Sign` | SHOP buy=FREE; EXACT → Spruce Sign |
| T16 [syn] | `FierendenMDS` / `64` / `: FREE S` / `Cobblestone` | SHOP sell=FREE (FREE legal on either side per wiki) |
| T17 [syn] | *(blank)* / `1` / `1000` / `#` | NOT_SHOP (typed skeleton — no owner, bare number) |
| T18 [syn] | `FierendenMDS` / `64` / `100:40` / `Stone` | NOT_SHOP (typed price form, not finalized `B/S` grammar) |
| T19 [syn] | `Alice` / `64` / `B 128` / `choose 1-4` | CHOOSE |
| T20 [syn] | `Alice` / `64` / `B 128` / `choose` | CHOOSE |
| T21 [syn] | `Welcome to` / `my shop!` / `Great deals` / `every day` | NOT_SHOP (owner line invalid) |
| T22 [syn] | `Alice` / `64` / `B 1.5K` / `Stone` | SHOP buy=1500 + confidenceNote [unv decimals] |
| T23 [syn] | `Alice` / `64` / `B 2M` / `Diamond Block` | SHOP buy=2,000,000 |
| T24 [syn] | `Alice` / `64` / `B 100r` / `Stone` | SHOP buy=100 (tolerated legacy `r`) [unv] |
| T25 [real] | any real row above, styles absent | same result + lower-confidence note (styles optional) |
| T26 [syn] | `Alice` / `64` / `B 128` / `#Best Deals Here` | SHOP, itemText `#Best Deals Here`, resolution CUSTOM [unv — see OQ1] |
| T27 [syn] | `Alice` / `64` / `B 128` / `Splash Potion` | SHOP; resolution AMBIGUOUS (many splash potions) — exports as unresolved |
| T28 [syn] | back face holds `mind the` / `gap` / … | ignored for parsing; recorded raw |
| T29 [syn] | `Alice` / `sixty` / `B 128` / `Stone` | NOT_SHOP (qty not a number) |
| T30 [syn] | `Alice` / `64` / `B  128` (double space) / ` Stone ` | SHOP (whitespace-tolerant); itemText trimmed `Stone` |
| T31 [real] | `anotherplayer2` / `4` / `B 28 : 16 S` *(no colour at all)* / `Blaze Rod` | SHOP buy=28 sell=16; EXACT → Blaze Rod. **A legacy uncoloured sign is a valid shop** (§3.4, 2026-07-26) |
| T32 [real] | `FierendenMDS` / `64` / `B 128` *(no colour)* / `Lime Glass` | SHOP; resolves as normal — styling absent must cost nothing but a confidence note |
| T33 [real] | `AnotherPlayer3` / `1` / `B 500`(g) / `[CHOOSE]` | CHOOSE (finalized bracketed form — OQ4) |

*Rows T31–T33 added 2026-07-26 from PLAN 0.7's evidence.*

Resolution rows assume the full Shopkeeper catalog is loaded; add a fixture asserting graceful UNRESOLVED-everything without a catalog.

**2026-07-19 implementation note (core built and green, 95 checks):** against the REAL catalog, the `<Color> Glass` rows (T03/T04) resolve as **EXACT**, not INFERRED — the catalog's *canonical* stained-glass names are EMC's own short forms (`Lime Glass`, with `Lime Stained Glass` as an alias), because mangstadt named items after EMC's rupee-history spellings, which come from the same EMC naming table the signs draw on. Two consequences: (1) sign shorthand will often exact-match catalog names/aliases directly — inference is the fallback, not the norm; (2) the word-drop inference path (the T03 Pane-vs-Glass trap) stays covered by the synthetic fixture catalog in the test harness. Also discovered: the catalog contains a *generic* `Splash Potion` item, so T27 is refined — a naive exact hit would silently mislabel typed-potion shops; the resolver demotes known identity-lossy sign names (seeded with `Splash Potion`) to AMBIGUOUS over the whole family (§4 pipeline step 1).

## 6. Open questions (carry to implementation; test rows marked [unv] hinge on these)

- **OQ1:** ~~what does a finalized `#Custom Text` sign literally render?~~ **Closed 2026-07-26 (PLAN 0.7, B2):** the `#` is **stripped** on finalization. A custom-text sign is therefore textually indistinguishable from an unrecognised abbreviation and lands as unresolved — the safe fallback the parser already takes. Consequence: the CUSTOM resolution status can only ever be reached by a `#` that survives (it does not), so T26 stands as an [unv] guard rather than a live path.
- **OQ2:** ~~old-method signs (typed item name, no `#`) — does the server rewrite/normalize?~~ **Closed 2026-07-26 (PLAN 0.7, A5):** the old method still works and produces a sign **identical** to the new method — same server-written owner line, same price rendering, same shorthand. There is no distinguishable "old-method sign" for the parser to handle. An invalid item id erases the sign and chats an error, so no half-formed signs survive to be read.
- **OQ3:** decimals in metric amounts (`1.5K`), and the threshold where the server switches to K/M display.
- **OQ4:** ~~CHOOSE sign finalized rendering~~ **Closed 2026-07-26 (PLAN 0.7, E4):** `[CHOOSE]`, bracketed and uppercase, with an ordinary buy line — see §3.5.
- **OQ5:** the precise stored NBT text vs rendered text (assumed identical; confirm at first NBT read — A3 showed the edit-GUI route is closed, so the mod itself is the instrument).
  *2026-07-25 (PLAN 0.6 probe, dev client 1.21.11): **client half closed.** For a fabricated sign, the block entity's NBT is identical on the integrated server and on the client, and the rendering matches those components run-for-run — so on the client side stored = held = rendered, and per-run colours survive intact (green buy / red sell read back as `green`/`red`). Vanilla mechanics therefore lose nothing; what remains open is purely whether EMC's plugin sends the client the same text it renders, which only Phase 4 can answer. NBT shape and the fabrication recipe are recorded in `ARCHITECTURE.md`.*
- **OQ6:** whether qty line ever exceeds 64 / gets metric-abbreviated.
