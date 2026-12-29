# Capture, linking & export spec

## About this file
**Purpose:** the implementable specification for everything around the parser — capture modes and their privacy tiers, sign↔container linking, hopper/stock flags, residence tagging, the JSONL record format, and the CSV exports (including the EMC Shopkeeper contract). Companion to `sign-grammar.md`. A working document.

## 1. Capture modes (the two-tier privacy design — owner's decision, 2026-07-19)

### Mode 1 — "My shops" (baseline; the primary staff ask)
**Trigger:** the player opens a container **while recording is switched on**. By construction this requires container access — owner or owner-granted — so the mod can only ever capture shops the player has rights over. No scanning, no per-capture keypress: within a recording session, capture is a side effect of normal restocking.

> **Dated note, 2026-08-11 (checklist #3 F1) — "a side effect of normal restocking" was wrong about how a real shop is run.** The owner does not restock by opening containers at all; **hoppers do the restocking**, and opening containers is a deliberate **stocktaking lap** — about monthly, 224 shops in twelve minutes. Nothing in the design has to change (D-14's explicit on/off session is exactly the shape a stocktaking lap wants) but the framing does, and it has consequences elsewhere: it is why the export's unit became a session rather than a window of days (**D-32**, task 4.8), and why an age filter defaulting to 30 days was quietly wrong for this user.

> **Dated note, 2026-08-11 (D-29) — what a capture's numbers mean.** An EMC shop sign carries a configured item of its own and **will only sell that item** out of the linked container; contents that do not match are not stock, they are an out-of-stock shop. So counting the *resolved item* rather than the container's total (D-19) is EMC's own rule and not a conservative choice, "no matching item ⇒ 0 in stock" is the truth rather than a gap, and the **sign is authoritative for identity** — the container may confirm or disambiguate what the sign could name, never replace it (`sign-grammar.md` §4's dated note; PLAN 4.4).

**Recording is OFF by default (D-14, 2026-07-25 — owner's design).** The mod idles and writes nothing until the player switches it on for a shop-keeping session, then off again when done. While on it must be *visibly* on — per-capture chat feedback and a state that is easy to check (PLAN 2.4) — because the failure mode of an explicit switch is forgetting to flip it. Nothing is buffered while off: an opened container is not remembered and cannot be captured retroactively.

**How long "on" lasts (D-15, 2026-07-25 — owner's call):** one client session. Recording state is held in memory and never written to disk, so it **survives EMC server hops** (smp1…smp9/utopia — the player changes sub-server by an in-game command, the client process keeps running, and a restock trip crosses servers) and **resets to off when Minecraft is closed and relaunched**. Note this covers plain disconnect/reconnect too: anything short of quitting the client keeps the state. To make the state impossible to lose track of across a hop, the mod prints its recording state on every world/server join.

Flow on container-open:
1. Note the opened container's block position (from the interaction), type, and whether it's half of a double chest.
2. Snapshot the contents when the screen is populated (contents arrive by packet after open; snapshot on screen close for the settled state).
3. Find the shop signs that link to the container by EMC's rule (§2) and parse them (sign-grammar.md).
4. **If no linked sign parses as a shop sign, discard everything and write nothing** (see below). Otherwise emit **one record per linked shop sign** (§4) — each carrying the same container snapshot, sign + container + hopper flags (§3).
5. Resolve each sign's item against **the item types actually in the container** first; a unique match ⇒ resolution `CONFIRMED`, and the (sign text → item) pair is taught to the learned dictionary. This works for the several-signs-one-container case too: two signs selling two different items out of one barrel each confirm against their own item. No unique match ⇒ fall back to the ordinary catalog pipeline (sign-grammar.md §4) and note that the container did not confirm it.

**No shop sign ⇒ no record** *(added 2026-07-25 — the flow implied it, the Phase-2 task didn't say it)*. Opening a container that has no shop sign on it must leave no trace: no record, no counts, no contents in memory beyond the moment. Reasons, in order of weight: (1) it is what the staff letter describes — "when I open one of my own shop containers, the mod writes down the shop sign and the stock inside"; recording every chest the player opens would exceed the description staff approve against; (2) the owner's storage system, vault and wild bases are not shop data and do not belong in an export; (3) the log stays small and reviewable. There is deliberately **no config option** to widen this.
Also never captured, for the same reason: shulker boxes opened from the inventory (no block position, so no sign and no shop), ender chests, and any container screen the player did not open by clicking a block (villager/merchant screens, crafting UIs).

**2026-07-26 implementation notes (PLAN 2.1 — the flow above is built and running; `ContainerWatcher` / `SignReader` / `ContainerCapture` / `CaptureService`):**
- Steps 1–2 above are joined by a **noted position with a 2-second, single-use lifetime**: the use-block interaction notes the block, the screen that follows within the window claims it. Contents are snapshotted on every screen tick and the **last one wins** — same "settled state" the step-2 wording asks for, without depending on event ordering at close.
- **Nothing is remembered while off** is literal: the interaction is not even noted when recording is off, and the state is re-checked at close in case the player switched off with the screen still open.
- **Zero file writes while off is now a checked fact, not an intention** — the mod's directory does not exist after a shop container is opened with recording off (`gradlew runCaptureProbe`, case 1).
- Step 4's "no shop sign ⇒ nothing" lives in `ContainerCapture`, a pure function with unit tests, rather than inside the event handler. A `## PENDING ##` sign counts as no shop sign (D-16b).
- Step 5 (CONFIRMED resolution + dictionary teaching) is **not** in yet — `resolve` is written as null until PLAN 2.2.

**2026-07-26 implementation notes (PLAN 2.4 — the recording session is visible; `…core.CaptureSummary`, `…mod.ScribeFeedback`, `ScribeCommand`):**
- **One chat line per captured shop**, composed in the core tree so its wording is under test: item · price the way EMC states it (amount per lot) · stock · and a short warning **only** when there is one — an item name that was guessed rather than confirmed, or a link the priority rule had to break a tie for (D-17). Those two are exactly the cases that would put a wrong row in an export.
- **Stock counts the item this sign sells**, not the container's total (D-19). When the resolved name is not among the contents — EMC's short names and Minecraft's display names are not always the same word — the line says "N items in the container" instead of passing the total off as this shop's stock. *(2026-07-26, PLAN 3.1: that fallback now fires far less often. The container's name is put **through the catalog** before comparing, so "Lime Stained Glass" in the barrel matches "Lime Glass" on the record — the mismatch was systematic for exactly the items EMC abbreviates, and it had the same effect on the export's stock count. See §6 and D-23.)*
- **The announcement on join** waits 60 ticks: EMC greets an arriving player with a screenful of its own messages, and landing on top of that is how a notice gets missed. It fires on every connection, so each server hop re-announces the state that survived it (D-15).
- **`/scribe status`** now answers everything the owner might ask: recording or not, captures this session, both tags, the log's path and size, whether the catalog is loaded and how many names the dictionary has learned, and where the settings file is.
- **Verified by `gradlew runCaptureProbe`**, which redirects the mod's chat into itself: one line for each single-shop capture, **two** for the shared barrel, **none** for a container that recorded nothing — and **case 9** switches recording off mid-session, re-opens a shop that had just captured, and checks the log did not grow by a single byte and nothing was said. That is the Done-when's "zero file writes, not merely no chat output", measured.

### Mode 2 — "Area scan" (built on the terms staff suggested — D-47, D-49)
> **Dated note, 2026-11-01 — the terms are now set (D-47) and replace the trigger and restriction options below.** `/scribe scan on|off`, enabled and then walked, off at every launch. Only signs inside a 13x13x13 cube centred on the player's block **and** in the plot the player is standing in (town grid, `research/emc-map-residence-data.md`); a position outside every known cell records nothing. Range is fixed in the build. The line-of-sight and own-residence settings are removed. Each sign is recorded once per scan. Other players' signs may be scanned, sign only; D-36 still governs containers. Scan records export to their own CSV, never to §6.2. Not built yet.
> **Dated note, 2026-11-01, later — built (D-49).** Awaiting its on-EMC test. A scan looks every 10 ticks, ends on leaving a server (D-50: a hop fires a join, not a disconnect), is also stopped by `/scribe off`, and applies the grid only in `minecraft:town`. A `/res info` tags a scan only on the plot where it was read. The file is `scanned-signs.csv`, one row per sign, newest reading wins, with columns `Scanned At, Server, Residence, Residence Owner, Residence Address, Sign X, Sign Y, Sign Z, Shop Owner, Item, Sign Text, Resolution, Lot Size, Buy, Sell, Scan Id`. §6.1's full CSV carries scan records too, since it is every record. The `mode2.*` keys in §7 no longer exist.
>
> **Dated note, 2026-11-01, evening (D-51).** A `/res info` now tags its whole plot, before and after, so the D-49 rule above no longer holds. A cell that does not hold exactly one residence living inside it is no plot. The running count goes above the hotbar, and chat carries only changes of place and tag. Names resolve through Shopkeeper's catalog if present, then the game's own.

**Trigger:** explicit keybind/client command. Iterates loaded chunks' sign block entities, parses each, emits sign-only records. **Compile-time/config-gated OFF until EMC staff approve**, then defaults follow whatever conditions they set. Supported restriction options, all cheap:
- **Line-of-sight filter:** one raycast from the player's eye to the sign face; obstructed ⇒ skipped. (This is the same block-raycast the game does constantly; NOT technically complicated — sub-millisecond per sign.)
- **Own-residence-only:** only capture when the current residence (§5) owner ∈ `myAccounts`.
- **Range limit:** max distance from player.

Both modes append to the same log; records carry their `mode`.

### Never, in any mode
- No packets, commands, clicks, or movement sent by the mod — passive reads of client-received data plus local file writes only.
- No reading container contents the player didn't open themselves (the server never sends those anyway).
- No capture outside Town/shop context by design intent (signs that don't parse as shops are counted, not recorded — see §4 privacy note).

## 2. Sign↔container linking

**Rewritten 2026-07-26 from measured ground truth (PLAN 0.7 — `research/sign-ground-truth.md`, 2026-07-26 addendum; decision D-17). The rule below replaces the "search generously and flag ambiguity" design that stood here while EMC's semantics were unknown; that design is preserved at the end of this section for the record.**

**The sign chooses its container, and it always chooses exactly one.** EMC evaluates, for a given sign:

1. Only the **6 cardinally adjacent blocks** of the sign block. No diagonals, no air gaps, no range — measured, not assumed.
2. Among those that hold a container, a **fixed priority order**, relative to the sign:
   **Below > Attached > Above > East > North > West > South**
3. **The winner is final.** A lower-priority container is never consulted, even when the winner is empty.

"Attached" is the block a wall sign hangs on (a position tier, not an orientation); apart from Attached, sign facing is irrelevant — only compass direction matters.

**Therefore the mod must resolve the link from the sign's side, not the container's.** A shop sign next to the opened container is *not* evidence that it belongs to it: signs finalize wherever they are placed (EMC only checks the geometry when a customer buys), so a nearby sign may well belong to the barrel below it. The capture path gathers the signs cardinally adjacent to the opened container, then for **each** of them re-runs the rule above over that sign's own 6 neighbours, and keeps only the signs whose winner is this container.

**Double chests** are one container occupying two blocks: a sign links if its winning position is either half (D-16a files the record under the lower half).
**Barrels and shulker boxes** behave exactly like chests (C8) — and the owner's real shop is entirely barrels (C10), so barrels are the case to keep working, not an afterthought.

> **Dated note, 2026-08-11 (D-30) — the eligible container list is longer than EMC's own wiki says, and the mod's is too short.** The wiki names barrels, chests, trapped chests and shulker boxes. The owner tested on 2026-08-11: **a furnace, a dropper, a dispenser and a hopper all work as shop containers**, and the reasonable reading is any inventory-holding block, under this same priority order. `…mod.Containers` counts only chest/barrel/shulker, so a hopper in one of a sign's six neighbours is invisible to the search — and since **Below beats Attached**, a hopper under a sign wins in EMC's search while the mod reports the barrel the sign hangs on. Not hypothetical: 224 of 225 containers captured on the owner's res are hopper-fed. Task **4.5**; the open assumption noted below is now answered.
>
> **Dated note, 2026-08-11 (PLAN 4.5, D-34) — done, and the eligible set is now stated as a rule rather than a list.** A shop container is **a block the player opens as a container screen**: chests and trapped chests, barrels, shulker boxes, hoppers, dispensers and droppers, furnaces/blast furnaces/smokers, brewing stands and crafters. That is one step wider than what was measured (siblings of the measured blocks) and one step narrower than "any block that holds items" — lecterns, jukeboxes, decorated pots and chiseled bookshelves stay out, because a false candidate **steals the link** from the real container and the shop then records nothing at all, which is the same silent failure 0.9 fixed. **Which slots count as stock: all of them**, including a furnace's fuel and input — Bukkit exposes the three as one inventory, and D-29 already narrows the count to the item the sign sells, so the only way fuel inflates a total is a shop selling the very item in its fuel slot, which EMC would sell from too. Capture-probe **case 12** is the regression case (a hopper under a sign beats the barrel the sign hangs on) and it fails without the fix: the diamond shop comes back as a barrel of 64 dirt.
**Hanging signs cannot be shop signs at all** (C9, confirmed in game and on the forums); they are not searched.

> **Dated note, 2026-08-12 (D-36, PLAN 4.6) — the sign's owner now decides whether there is a record at all.** A residence with EMC's advanced **preview flag** set lets a visitor open other people's shop containers, and it was measured doing exactly that: the mod recorded another player's barrel — item, price, 255 in stock, `CONFIRMED` — with nothing in the record looking unusual except a note saying the sign was not the player's. So the paragraph below, and the sentence in it about a foreign-owned sign being "worth a parse note", is **superseded for capture**: a shop sign owned by someone outside `myAccounts` is now **skipped, not annotated** — no record, no count, not one byte — and the mod says whose shop it declined to record. The rule is keyed on the sign's owner line rather than on the residence, because the residence tag is only as good as the last `/res info` the player ran and that capture carried `res: null`. Forced on in the build (`Config.FOREIGN_CAPTURE_AVAILABLE = false`), the same shape as Mode 2's gate. Unchanged: the parse note itself, which still describes a foreign sign in any log written before this.

**Several shop signs may link to one container, and that is normal** — one barrel can carry two signs selling different items out of its shared inventory (owner-observed; the differing-items combination is expected-but-untested). This is not ambiguity: emit **one record per linked sign**, each carrying the same container snapshot, and let each sign's own resolution decide which of the container's items it sells. The `myAccounts` preference no longer filters anything away — a sign linked by the rule is linked, whoever owns it — but a foreign-owned sign on the player's own container is worth a parse note.

**What `linkAmbiguous` means now** *(narrowed, same field)*: set it when the **priority rule had to break a tie** — i.e. this sign had two or more qualifying containers and one was chosen by the order above. The link is still recorded (the mod follows the rule; it does not refuse to answer), but since the order is derived from in-game testing rather than from EMC's source, the flag plus a parse note listing the runners-up makes a wrong order visible in an export instead of silently mislinking. A single qualifying container ⇒ flag stays false.

**Remote Shop Signs** (premium item; sign physically distant from its chest on the same residence): offerings capture works (Mode 2 sees the sign); container linkage is invisible client-side — such signs simply never link. Accepted v1 limitation (concept doc §3).

<details><summary>Superseded pre-0.7 linking design (kept for the record)</summary>

> Given a container position (Mode 1), candidate signs, in priority order: (1) wall sign attached to any face of the container block(s) — observed working; (2) standing sign directly on top; (3) wall/standing sign on an orthogonally adjacent block (exact EMC semantics untested); (4) hanging sign below/beside (speculative). Double chests: treat both halves as one container. Multiple candidate signs: prefer parse-valid shop signs whose owner ∈ `myAccounts`; if still >1, record all candidates and flag `linkAmbiguous` rather than guessing.

</details>

*2026-07-28 (project review): the "Remote Shop Signs" paragraph appeared twice in this section, identically — a copy-paste survivor of the 0.7 rewrite. The duplicate below the collapsed block has been deleted; the one above it stands.*

**Open questions closed by 0.7:** which adjacencies EMC accepts (the C matrix — answered, above) and which container a sign between several binds to (answered: the priority order). What is *not* closed: whether the derived order is exactly EMC's, which only a wrong link in a real export would reveal — hence the tie flag.

**2026-07-26 implementation notes (PLAN 2.1, superseded in part by 0.7):** 2.1 shipped the container-side search over the two *observed-working* arrangements (attached wall sign, sign on top) with the pre-0.7 ambiguity model. PLAN 2.2 replaces that with the sign-side priority rule above. Unchanged from 2.1 and still correct: **double chests are one container**, filed under the lower half so the record does not depend on which half was clicked (D-16a).

**2026-07-26 implementation notes (PLAN 2.2 — the rule above is built and running):** the arithmetic is `…core.ShopLink` (tier enum declared *in* priority order, so the order is the enum and cannot drift from the spec); the game facts come from `…mod.SignReader#linkOf` and `…mod.Containers`. Verified in a real client by `gradlew runCaptureProbe`, which now drives seven cases — the two that matter here are **6a**: a sign with a chest below it and a barrel attached to it, where opening the *barrel* records nothing (the pre-0.7 code would have recorded the barrel's stock under that sign), and **7**: two signs on one barrel writing two records, each resolved to its own item. One open assumption, deliberately not guessed at: **whether EMC counts non-shop inventories (hoppers, furnaces, droppers) as containers for its priority search.** The mod counts only chest/barrel/shulker, so a hopper between a sign and its chest could in principle shift the winner; nothing in 0.7 tested it, and it is on the Phase-4 list.

## 3. Hopper & stock flags (owner's request, 2026-07-19)

Shop owners commonly hopper-feed (or hopper-drain) shop containers, so a snapshot understates true stock. Full hopper-network tracing is out of scope; cheap adjacency flags are in:

- `feeder` — a hopper adjacent to the container whose facing points into it (includes a hopper above pointing down).
- `drain` — a hopper directly below the container (hoppers pull from the block above).
- `full` — no empty slot in the snapshot.

Export interpretation: `feeder && full` ⇒ visible stock is a **lower bound** ("more behind the wall"); `drain` on a sell-shop container ⇒ buying capacity is effectively larger than free slots suggest. Exports carry the raw flags; consumers decide.

*2026-07-26 (PLAN 2.2): implemented in `…mod.Containers` and covered by capture-probe case 5 — a barrel with a hopper above pointing down (`feeder`) and one below (`drain`), both flags true on the record. A hopper's own contents are never read: the flags are adjacency only, exactly as scoped.*

> **Dated note, 2026-08-11 (PLAN 4.5) — a hopper can now be a shop container as well as a flag, and the two roles do not collide.** The flags are computed from the container outwards and the link from the sign outwards, so neither answer depends on the other; a hopper that feeds a barrel sets `feeder` whether or not some other sign sells out of it. Two things fall out of the geometry and are worth having written down. **(a)** A hopper adjacent to a *single-block* container can never also be one of the sign's six neighbours — three mutually adjacent unit-distance positions do not exist — so **a shop's own feeder hopper never competes with it**. The exception is a **double chest**, where a hopper on the far half can be adjacent to the sign. **(b)** When the shop container *is* a hopper, its own `feeder`/`drain` flags mean exactly what they say (a hopper feeding the hopper, a hopper below it), and the `full` flag is over five slots rather than twenty-seven. Probe case 12 asserts both flags false on a lone hopper shop, so a container type that is also a flag source cannot quietly set its own flags.

## 4. The capture log (JSONL, schema v1)

Append-only JSON Lines file, one record per captured shop/sign, at `<minecraft game dir>/<modid>/captures.jsonl` (size-rotated). This log is the source of truth; exports are derived views. Every record:

```jsonc
{
  "v": 1,                    // record schema version — bump on breaking change
  "ts": "2026-07-19T22:14:57Z",
  "mode": "container|scan",
  "account": "FierendenMDS", // logged-in player
  "dim": "minecraft:overworld",
  "server": null,            // smp1…smp9/utopia when detectable — open question
  "res": {"name": "FierendenMDS-2", "owner": "FierendenMDS", "address": 5496},  // last-known, may be null
  "sign": {
    "pos": [x, y, z], "block": "minecraft:spruce_wall_sign", "facing": "north",
    "front": {"plain": ["FierendenMDS","1","B 1K","Dpslt Lapis Ore"],
              "runs":  [[{"text":"FierendenMDS","color":null}], …]},   // per line; null when styles weren't captured
    "back":  {"plain": ["","","",""]}
  },
  "parse": {"kind": "SHOP", "owner": "FierendenMDS", "qty": 1, "buy": 1000, "sell": null,
            "itemText": "Dpslt Lapis Ore", "notes": ["price line had buy-green styling"]},   // FREE encoded as "FREE"
  "resolve": {"status": "CONFIRMED", "item": "Deepslate Lapis Lazuli Ore", "candidates": [], "note": null},
  "container": {                        // Mode 1 only; null in scan records
    "pos": [x, y, z], "type": "minecraft:chest", "double": false,
    "contents": [{"id": "minecraft:deepslate_lapis_ore", "name": "Deepslate Lapis Lazuli Ore", "count": 17}],
    "slots": 27, "full": false, "feeder": true, "drain": false
  },
  "linkAmbiguous": false,
  "scanId": "2026-07-19T22:14:00Z-a3f2"  // groups records from one scan/session
}
```

Alongside: `learned-names.properties` — the dictionary of `signText → item` taught by CONFIRMED captures (shippable seed file later; user-editable). *2026-07-26: named `.json` here originally; `LearnedDictionary` persists as a Java properties file (one `sign text=Item Name` line each, which is about as user-editable as it gets), so the extension now matches the content. The format stays an implementation detail.*

**2026-07-25 implementation notes (PLAN 1.3 — the log is built and round-tripping, `CaptureLog` / `CaptureRecord` / `CaptureRecordCodec` / `Json`):**
- `sign.front.raw` is now **`sign.front.runs`** — a per-line list of `{text, color}` runs, null when the capture path had no style information. The old name assumed sign NBT stored a JSON string per line, which 1.21.x no longer does (PLAN 0.6 — see ARCHITECTURE); runs are what the reader actually has, and they are what the parser consumes.
- Three fields added, all things a re-run of the resolver would otherwise lose: `parse.itemText` (line 4 verbatim), `parse.notes` (the parser's confidence notes) and `resolve.note`.
- **Unknown fields are ignored on read**, so a log written by a newer build stays readable by an older one; an unknown `v`, by contrast, is refused outright rather than half-read.
- **Rotation** renames the current file to `captures-<yyyyMMdd-HHmmss>.jsonl` (UTC, `-2`, `-3`… if two rotations land in one second) and starts a fresh `captures.jsonl`; reading the whole history means rotated files oldest-first then the current one. Default limit 8 MB.
- **A corrupt line costs only itself.** A game killed mid-write leaves a truncated last line; the reader collects such lines separately and returns them with the records, so the mod can say "3 lines were unreadable" instead of losing the history behind them.
- Each append opens, writes one line, closes — no long-lived handle, nothing buffered to lose on a crash.

**Privacy note:** records are local files, never transmitted. In Mode 2, signs that do NOT parse as shop signs are never recorded (only counted in the scan summary) — the mod deliberately has no memory of non-shop text. This line item goes in the staff letter and stays true forever.

## 5. Residence & server tagging

> **Dated note, 2026-08-18 — a measured alternative exists for Mode 2, and it needs no network.** `/res info` gives residence, owner and address but **no coordinates**, so it identifies only the residence the player is standing on. That is sufficient for Mode 1 (the player is on the shop) and **not** sufficient for Mode 2, where a radius scan can cross a street. EMC's public Dynmap publishes every residence as an axis-aligned rectangle, and — the useful part — **towns are regular grids** (utopia 31x31 plots of 120x120; smp 45x45 of 60x60), so all ten servers' geometry is ~5 KB. Measured against real captures: rectangle lookup reproduced this section's three fields on **226 of 226** signs, and grid offsets alone placed all 226 in the correct cell. The design this suggests keeps §5 exactly as it is for *identity* and adds shipped *geometry* for bounds, so the mod still never touches the network. **Nothing is built** — research in `research/emc-map-residence-data.md`, scheduled as a wish-list entry gated on 5.1.

- **Residence:** passively parse chat for the `~~ Residence Info ~~` block (format captured in `research/sign-ground-truth.md` D3 — labels `Residence:`, `Owner:`, `Address:`). Cache the last seen block; attach to subsequent records; invalidate on dimension change/disconnect. The owner runs `/res info` by hand when they want precise tagging — **the mod never issues commands.** Optional nicety: also parse the residence-entry message when crossing boundaries (format unverified — checklist D4 not captured; probe during Phase 4).
- **Server (smp1…):** **solved 2026-07-26 by observation (D-18).** EMC writes the current server into the **tab-list header**: `Empire Minecraft » UTOPIA` and `Empire Minecraft » SMP5` (two samples, `research/screenshots/in-game-check-2/D1-tab.png` and `tab-menu-smp5.png`). The client already holds that text (`PlayerListHud`'s header), so reading it is passive and free — no command, no packet. Parse the last `»`-separated segment, trim, lowercase for storage (`smp5`, `utopia`); re-read on world/server join, and leave `server` null when the header does not match the pattern (single-player, a future EMC redesign, any other server). The sidebar shows nothing usable (D2), and the bracketed prefix on each *player* row is that player's server, not ours.
- **`myAccounts`:** config list of the owner's account names; defaults to the logged-in account, extendable (the household plays several accounts — e.g. AltAccount, AltAccount2 hold flags on the res).

**2026-07-26 implementation notes (PLAN 2.3 — both tags are built and running; `…core.ResidenceChat` / `…core.ServerTag`, `…mod.ResidenceWatcher` / `…mod.ServerWatcher`):**
- **Residence.** The reader is a **line-at-a-time state machine**, because chat arrives one message at a time: nothing is read until a header line appears, then `Label: value` lines are collected until the block completes (name + owner + address) or ends. The header is matched **on its words alone** — every character that is not a letter is treated as decoration — since the transcribed ground truth shows `~~  Residence Info  ~~` and the owner's own notes `---  Residence Info  ---`; EMC may restyle it again. Labels other than those three (`Derelict Status`, `Area Flags`, `Your Flags`, `Player Flags`) are read past and **kept nowhere** — the mod has no memory of who holds flags on the residence. Requiring the header also means a player typing `Owner: someone` in chat cannot invent a residence.
- **CHOOSE signs and sub-zones (D-52):** a scan records a CHOOSE sign with its price and no item. A `/res info` read in a sub-zone (`Example-2.Storage`) tags the plot with the residence before the dot, for Mode 1 too.
- **A scan's tags (D-51):** every `/res info` block is kept with where the player stood, for as long as they stay on that server, so a plot keeps its tag when they run it on another. A sign read before its plot's block is written to the log again with the tag and its original timestamp, so `all-captures.csv`, which is every record, shows it twice and `scanned-signs.csv` once.
- **Residence cache lifetime:** dropped on every join and disconnect (an EMC server hop fires only the join, D-50) and ignored outside the dimension it was read in, so a capture in the Nether cannot inherit the town's address. An interrupted block still yields what it had (name, possibly no address) rather than nothing.
- **Server.** Read **at the moment it is used, never cached**: a shop-keeping trip crosses sub-servers (D-15) and a cached tag would outlive the hop that made it wrong, while the live field cannot. The match is deliberately strict — the header must carry `Empire Minecraft` and a `»`, and the last segment must be a single word of letters and digits (`smp5`, `utopia`) — because a *wrong* server tag is worse than none: it would file a shop under a residence address belonging to another town. Everything else leaves `server` null, which is the truth in single-player.
- Getting at the header needed the mod's **one access-widener line** (D-20); `PlayerListHud` keeps it private with a setter and no getter.
- Verified in a real client by `gradlew runCaptureProbe` **case 8**: the tab header arrives as EMC sends it (a real `PlayerListHeaderS2CPacket`, not a client-side fake) and the `/res info` block as six `tellraw` lines; the next capture carries `server=smp5` and `res={FierendenMDS-2, FierendenMDS, 5496}`, while all six records captured before them carry null for both.

## 6. Exports

Triggered by client command/keybind; written next to the log. Two formats:

### 6.1 Full CSV
Every record field flattened, one row per record — the analyst's view (timestamps, positions, raw lines, flags, confidence). Column set = stable superset; document in a header comment line? No — CSV stays pure data; document columns here instead when implemented.

*2026-07-26, implemented (`…core.FullCsv`).* Nothing is filtered, aggregated or hidden: every record in the log gets a row, in capture order, stale or not, resolved or not, whoever owns the sign — this is the file that lets §6.2's decisions be checked against what was actually seen. The 40 columns, in order:

> `Captured At, Mode, Account, Dimension, Server, Residence, Residence Owner, Residence Address, Sign X, Sign Y, Sign Z, Sign Block, Sign Facing, Sign Line 1…4, Sign Kind, Sign Owner, Lot Size, Buy, Sell, Item Text, Parse Notes, Resolution, Item, Candidates, Resolve Note, Container X, Container Y, Container Z, Container Type, Double Chest, Slots, Full, Feeder, Drain, Contents, Link Ambiguous, Scan Id`

> **Dated note, 2026-11-02 (D-52) — names four ways, and two sets of them.** After `Item Text` come `Minecraft Name, Minecraft ID, Shopkeeper Name, Resolution, Candidates`, worked out when the file is written (`…core.ItemNames`): Minecraft's name first, from the container's own stack when it confirmed the item, and Shopkeeper's name for the same item when its catalog is loaded. The four columns the record stored at capture keep their place, renamed `Resolution At Capture, Item At Capture, Candidates At Capture, Resolve Note At Capture`. 45 columns now.
>
> `scanned-signs.csv` (D-47) has the same five name columns after `Sign Kind, Sign Text`, and `Buy Each, Sell Each` after the prices: the price over the lot to four places, FREE as 0, blank with no price. Its full header: `Scanned At, Server, Residence, Residence Owner, Residence Address, Sign X, Sign Y, Sign Z, Shop Owner, Sign Kind, Sign Text, Minecraft Name, Minecraft ID, Shopkeeper Name, Resolution, Candidates, Lot Size, Buy, Sell, Buy Each, Sell Each, Scan Id`. A CHOOSE sign is a row with `Sign Kind` CHOOSE and blank names.

Lists (parse notes, candidates, contents) are joined with `; ` inside their cell; `Contents` reads as `17 × Deepslate Lapis Lazuli Ore`; flags read `yes`/`no`; `Buy`/`Sell` carry `FREE` verbatim rather than 0, because this file is evidence rather than an import.

### 6.2 EMC Shopkeeper inventory CSV (the round-trip goal)
Target contract = Shopkeeper task 3.9 (`emc-shopkeeper-update/docs/specs/inventory-import.md` §4), which **shipped and was owner-accepted 2026-07-21** — the format is now fixed and testable, not a moving target. Header-name-matched columns, case-insensitive, order-free, **unknown columns ignored**; UTF-8, comma-delimited (their importer also tolerates a BOM, semicolons and tabs — we always write plain commas):

| Header | This mod writes |
|---|---|
| `Item` | resolved catalog display name — only rows with resolution EXACT/LEARNED/CONFIRMED (INFERRED included behind a config flag, default on, since own-shop inference is verifiable at a glance) |
| `Quantity` | stock count: sum of the sold item across the latest container snapshot per container, summed over containers selling that item. Plain totals — their stack notation (`4/10`, `+1/`) is for humans editing files by hand |
| `Low Threshold` | blank (not the mod's business) |
| `Price per Lot` | the sign's **buy** amount, i.e. what a customer pays (`B 128` ⇒ `128`). `B FREE` ⇒ `0`. Blank when the sign is sell-only (a shop that only buys from players has no asking price) |
| `Lot Size` | the sign's lot quantity (line 2) — with the column above this reproduces EMC's "128r per 64" exactly |

*2026-07-25 header refresh:* this table previously named the columns `Shop Price` and `Price Per`. Shopkeeper renamed them to `Price per Lot` / `Lot Size` at their D-13 (2026-07-21) and kept the old spellings as accepted synonyms (verified in their `InventoryCsv` header-alias map), so files written either way still import — but we write the current canonical names. The mapping itself was and stays correct.
*Blank does not clear:* in their importer a blank price means "keep whatever is stored", not "unset". That is why `B FREE` exports as `0` rather than blank — otherwise a shop that went free would silently keep its old price on import.

Plus extra columns Shopkeeper ignores by contract: `Sell Price`, `Sell Per`, `Stock Lower Bound` (the feeder&&full flag), `Confidence`, `Captured At`, `Container Pos`. Rows that failed resolution (AMBIGUOUS/UNRESOLVED/CUSTOM) are **excluded** from this export and listed in a sidecar `unresolved.txt` for the owner to fix by opening that container (which confirms + teaches). Scope: `myAccounts` shops only — this export answers "what does MY shop stock and charge," which is what Shopkeeper imports.

**Aggregation rule:** latest capture wins per **shop** — keyed by **sign pos + container pos + dimension [+ server]** — and a shop item sold from N containers sums them. Records older than a config staleness window (default 30 days) are excluded and the export summary says how many were dropped.

**2026-07-26 implementation notes (PLAN 3.1 — the exports are built and running; `…core.ShopExport` / `ShopkeeperCsv` / `FullCsv` / `UnresolvedReport` / `Csv`, `…mod.ExportService` + `/scribe export`):**
- **Three files, beside the log, overwritten each time** (D-23): `shop-inventory.csv` (§6.2; called `shopkeeper-inventory.csv` until D-57), `all-captures.csv` (§6.1) and `unresolved.txt`. Export is not gated on recording being on, and writes nothing when nothing has been captured.
- **The `[+ server]` in the aggregation key is now decided** (D-22): the key includes the server, and a capture whose server tag is missing is attributed to the server last seen at those coordinates rather than becoming a second shop — otherwise one shop captured before and after the tab header is read would export twice and double its stock. Two servers at one coordinate stay two shops; untagged captures then go to the most recent, with a warning.
- **Stock is matched through the catalog.** A record's item is the catalog's spelling ("Lime Glass"), the container's is Minecraft's ("Lime Stained Glass"), so the count puts each container name through the same catalog before comparing. Without a catalog it compares plainly, which is right — then both sides are the game's names. The same fix went into the per-capture chat line (§1), which had the same blind spot.
- **The names in the CSV are only as good as the catalog** (D-23): without `catalog.path` the file carries Minecraft's names and Shopkeeper's importer will flag rows as unrecognised, so the export says so in chat when no catalog is loaded. *(2026-12-29, D-57: it now says so only when `catalog.path` is set and did not load. Minecraft's names are the normal case for everyone else.)*
- **A row that could not find its item exports as 0 and says so** in the `Confidence` column ("confirmed, stock not matched") and in the export's warnings — a 0 that might mean "name mismatch" rather than "sold out" is exactly the number worth not stating silently.
- **Two shops, one item, two prices:** ~~the newest capture's price wins~~ **the largest lot wins** (D-31, below) and a warning names every tier; the CSV has one price column per item. A row's `Confidence` is the **weakest** of the shops behind it.

> **Dated note, 2026-08-11 (D-31) — "newest wins" is replaced by "largest lot wins" for price tiers.** A common EMC pattern the owner has seen in other players' shops: two signs on one container selling the same item at different tiers — 1 for 10r, 16 for 120r. Newest is not a rule there at all, because two signs on one container are captured milliseconds apart in arbitrary order, so the same shop could export either tier from one lap to the next. The row's **lot size and price now come from the sign with the largest lot**, and the warning should name both tiers rather than only the price it kept. Unchanged and already correct: the quantity, since one container is counted once however many signs point at it (D-19). Task **4.7**.
>
> **2026-08-11 (PLAN 4.7) — built, and the rule's exact edges:** the row's `Lot Size`, `Price per Lot` **and** sell price all come from one sign, the one with the biggest lot — taking buy from one tier and sell from another would describe a shop that does not exist. A sign with **no stated lot** cannot outrank one that has a lot, and an actual tie falls back to the newest capture, which is the old rule kept for the case it was right for (one shop whose price the owner changed). The `Item`, the quantity and the `Captured` timestamp still come from the newest capture: those answer "how much is there now". The warning now reads *"White Wool is sold at more than one price: 16r per 64, 1r — the file carries the largest lot (16r per 64); every price is in the full CSV and the log"*, and it lands in both the chat summary and `unresolved.txt`.
>
> **What replaying the owner's real 229 captures showed, which is more than the rule promised.** The new export reproduces the old CSV exactly on **221 of 224 rows**; the three that change are **exactly the three rows checklist #3's F-5 named as contaminated** — White Wool, Orange Wool and Cracked Deepslate Tiles, whose prices had been taken over by 1r lot-of-1 test shops built for section D. Under largest-lot the owner's real 64-lot signs win them back (`1r` → `16r per 64`, `1r` → `176r per 64`). That is a side effect, not a fix for F-5: a test shop with a *larger* lot would still win, and the **quantity** still sums both containers, which is correct. But it is worth knowing that the rule chosen for tiered shops also repairs the specific rows the owner was told not to import.

> **Dated note, 2026-08-11 (D-32) — the export's unit is a stocktaking session, not a window of days.** §6's staleness filter, and `export.stalenessDays` below, were built for a mod that maintains an inventory across scattered visits. It does not: it takes a point-in-time inventory of the containers you checked and hands it to EMC Shopkeeper, which is what maintains one over time. The default becomes **this stocktaking session's captures**, with a wider window available explicitly (`--days N`). Task **4.8**; the open detail — what bounds a session — is in D-32.
>
> **2026-08-11 (PLAN 4.8, D-35) — built, and the open detail is settled.** A session is **this client session**: every capture since Minecraft started, which needs no heuristic and matches D-15's scoping of the recording switch. When this session captured nothing — walk the shop, quit, open the game next day to import — the scope falls back to the **most recent lap**: walking back from the newest capture until a gap longer than **six hours** appears (`ExportScope.LAP_GAP`). Six is measured against the real log, where the largest gap inside a session is 6m23s and the gap between sessions 21h18m. The explicit forms are `/scribe export all` and `/scribe export days [N]`; `export.stalenessDays` survives as the N that `days` uses when none is given and drops nothing from an ordinary export. The scope lives in `…core.ExportScope` and reaches `ShopExport` as `Options.scope`, whose `since` is the cutoff — so "everything" is simply a null cutoff and there is one filter in the code rather than two. `Summary.stale` is renamed **`outOfScope`**, which is what it always counted. **The heuristic announces itself**: the export always says what it covered, says outright when it fell back, and says how many captures the log holds that the file does not.
- **The contract is tested against the sibling's source, not against this spec.** `ShopkeeperContractTest` lifts the header-alias map out of their `InventoryCsv.java` and the price pattern out of `ShopPrice.java`; it also checks that none of our extra columns is a name they *do* read (`Price` and `Per` are both live aliases over there). Absent sibling checkout ⇒ the test skips, exactly as `RealCatalogTest` does.
- **Verified in a real client** by `gradlew runCaptureProbe` case 10, and separately by running Shopkeeper's own `InventoryCsv.parse` over an exported file — six rows, no problems (PLAN 3.2's format half).

*2026-07-26 correction (D-19):* the key used to be the container alone, which breaks now that §2 allows several signs on one container: two signs sharing a barrel produce two records with the same container position, and "latest wins per container" would throw one shop away. Keying on the pair keeps both. The stock number stays honest because `Quantity` counts **the resolved item**, not the container's whole contents — two signs selling two items out of one barrel export two rows with their own counts, and no quantity is counted twice. Two signs selling *the same* item from one container would double-count, so the aggregator counts a (container, item) pair once no matter how many signs point at it.

## 7. Config (v1 surface, keep tiny)
`myAccounts` (list, default = login) · `mode2.enabled` (hard-default false until approval) · `mode2.lineOfSight` / `mode2.ownResOnly` / `mode2.range` (defaults per staff conditions) · `export.includeInferred` (true) · `export.stalenessDays` (30).

**Not in the config file:** `recording`. It is runtime state, not a setting — in memory for one client session, always off at launch (D-15). A config key would reintroduce exactly the "on from yesterday" case the owner ruled out.

**2026-07-26 implementation notes (PLAN 2.3 — built; `…core.Config` holds the settings and their file format, `…mod.ConfigService` holds where the file lives and when it is read). Decision: D-21.**
- File: `<game dir>/emcshopscribe/config.properties`, plain `key = value` text with its explanations attached as comments. **Parsed by hand, not by `java.util.Properties`** — Properties would eat the backslashes out of the pasted Windows path this file's one path-shaped setting is for.
- One key added beyond the list above: **`catalog.path`** (where Shopkeeper's `items.xml` lives — D-06 says read it, never bundle it). Blank means "look next to this file"; the `emcscribe.catalog` system property overrides both, which is how the tests and dev probes point at a copy.
- **Reading never writes.** The default file appears when the player runs `/scribe on` or `/scribe status`, never at launch and never on a capture, so §1's "recording off ⇒ no file writes at all" stays checkable as the absence of the mod's directory. `/scribe reload` re-reads an edited file without restarting the game.
- **Mistakes degrade, they don't stop the mod:** unknown keys are ignored (a newer version's file stays readable by an older build), a mistyped value falls back to its default with a warning in the log, and keys match case-insensitively.
- ~~**`myAccounts` never filters** — since D-17 the link rule decides what is captured, not who signed it.~~ *(Superseded 2026-08-12 by **D-36**, noted here 2026-08-13 — the post-Phase-4 review found this bullet had survived both the D-36 change and the 08-13 audit. `myAccounts` is now precisely what capture filters on: a shop sign owned outside it is **skipped, not annotated** — no record at all — hard-enabled in the build. See §2's dated note. Still true: the logged-in account is always included, and the list can only narrow what is recorded, never widen it.)*
- ~~**Mode 2 is hard-disabled in code** (`Config.MODE_2_AVAILABLE`), so setting `mode2.enabled = true` changes nothing until PLAN 4.1; the key and its restriction settings are still read and kept, so the file shows what the mod could do and what conditions it is ready to obey.~~ *(Superseded 2026-11-01 by **D-49**, noted here 2026-11-02: `MODE_2_AVAILABLE` is true and every `mode2.*` key is gone. `/scribe scan on` is the switch, and D-47's limits are constants in the build, not settings.)*
