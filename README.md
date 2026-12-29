# EMC Shop Scribe

A client-side [Fabric](https://fabricmc.net/) mod for [Empire Minecraft](https://empireminecraft.com/) that writes down your own shop: what each sign offers, what it charges, and how much is left in the container behind it. It keeps a local log and exports it as CSV files, which open in Excel, Google Sheets or any other spreadsheet program.

*Not an official Empire Minecraft product, and not affiliated with the Empire Minecraft staff.*

---

## Status: approved for use on EMC

**EMC staff have approved this mod.** It is on EMC's [approved mods list](https://empireminecraft.com/wiki/approved-mods/) as of 2026-12-27. That means players are permitted to use it; it is not an endorsement by EMC or its staff.

**Download it from this repository's [Releases page](https://github.com/PolymerTim/emc-shop-scribe/releases)**, where each jar is built by GitHub from the source beside it. Please don't trust a copy from anywhere else.

What the approval rests on is in decision D-55 ([`docs/DECISIONS.md`](docs/DECISIONS.md)), and the reading of EMC's mod policy behind it is in [`research/mod-policy-findings.md`](research/mod-policy-findings.md).

## What it does

While you have recording switched on, **opening one of your own shop containers** records the shop:

- the **sign** — owner, lot size, buy and sell price, item — read exactly as EMC's server rendered it, including the shorthand EMC squeezes onto line 4 (`Dpslt Lapis Ore`);
- the **stock** inside the container you just opened;
- which **residence** and which **sub-server** (smp1…smp9, utopia) it was on;
- whether a hopper feeds or drains the container, so a stock count that understates the truth says so.

Each capture appends a line to a local log. `/scribe export` turns that log into three files: an inventory of your shop (item, quantity, lot size and price), a full spreadsheet of everything ever captured, and a short list of anything it could not identify.

**The area scan** (`/scribe scan on`) is the other way in. It opens nothing: you go to a residence, switch it on and walk around, and it records the shop signs near you, with no stock, into a file of their own. It reads only inside a 13x13x13 cube centred on you (6 blocks each way, up to 10.4 at the corners), and only on the plot you are standing on, so it stops at the street even when a neighbour's sign is in reach. Those limits are fixed in the build. Other players' signs are recorded too, sign only, and a sign within reach is read even if a wall is in the way.

## What it never does

This list is the design, not a disclaimer — the mod is built so that these are not choices it can make:

- **It sends nothing.** No packets, no commands, no clicks, no movement, no automation. To the server it is a vanilla client. Its own `/scribe` command is handled inside your own game and never leaves it.
- **It only records stock from shops signed with your own account.** Open somebody else's shop and it is skipped entirely — no record, and it says so on screen. This matters because of one real case: an EMC residence can set a flag that lets visitors open every container on it, and without this the mod would write down that player's stock. The restriction is compiled in, not a setting.
- **It cannot read anyone else's container in the first place.** Not by policy — by physics. A Minecraft server only sends you the contents of a container you opened, so there is normally nothing to read; the flag above is the exception, and the line above closes it.
- **It records nothing when recording is off**, which is how it starts every time you launch the game. Off means it does not even create its folder.
- **It records nothing for a container with no shop sign on it.** Your storage room, your vault and your wild base are not shop data and never enter the log. There is deliberately no setting to widen this.
- **Nothing is transmitted anywhere.** Every file it writes stays on your computer.
- **The area scan never runs by itself and never reaches further than its limits.** It is off at every launch and ends when you leave a server. Signs that are not shops are counted and forgotten, never recorded.

## Installing

Take the jar made for your Minecraft version from the [Releases page](https://github.com/PolymerTim/emc-shop-scribe/releases). The name says which that is: `emc-shop-scribe-1.0.0+mc26.3.jar` is version 1.0.0 of the mod, for Minecraft 26.3. Two jars with the same mod version have the same features and fixes. The current one needs:

| | |
|---|---|
| Minecraft | **26.3**, exactly — this build refuses to load on any other version |
| Java | **25** (Minecraft 26.3 needs it) |
| [Fabric Loader](https://fabricmc.net/use/installer/) | 0.20.1 or newer |
| [Fabric API](https://modrinth.com/mod/fabric-api) | required, installed alongside |

Playing on an older client? Empire Minecraft runs ViaBackwards, so an older client may still connect,
but this mod is compiled per Minecraft version, and only the newest one is maintained; older releases stay available as they are. Be aware that an
old client is shown *substituted* items for anything added since its version, so a stocktaking mod
running there can record the wrong item without saying so.

Then the mod's `.jar` goes in your `mods` folder, beside Fabric API's. It is client-side only: nothing is installed on any server.

## Using it

| Command | What it does |
|---|---|
| `/scribe on` | Start recording. Now walk your shop opening containers — every shop container you open is captured, and each one says so in chat. |
| `/scribe off` | Stop, including any area scan. Nothing further is written. |
| `/scribe scan on` | Start an area scan, then walk the residence. Run `/res info` once on each plot, at any point, to tag all its signs with the residence. The running count shows above your hotbar. |
| `/scribe scan off` | Stop the scan and say how many shop signs it recorded. `/scribe export` then writes `scanned-signs.csv`. |
| `/scribe status` | Is it recording, how much has it captured, where are the files, which residence and server would a capture be tagged with, and is the item catalog loaded. |
| `/scribe export` | Write the three export files from **this stocktaking session** — everything captured since you started Minecraft — and say what came out. If nothing was captured this session it covers your most recent walk instead, and says so. |
| `/scribe export all` | The same, over every capture in the log. |
| `/scribe export days 90` | The same, over the last 90 days. With no number it uses `export.stalenessDays` from the settings. |
| `/scribe reload` | Re-read the settings file after editing it, without restarting the game. |

Recording is **off every time Minecraft starts** and there is no setting to change that — a switch left on last night can never quietly record today. It does survive hopping between EMC's sub-servers, because a stocktaking trip crosses them. The mod tells you which state it is in each time you join a world or change server.

The intended loop is: `/scribe on` → walk your shop opening containers → `/scribe export` → open `shop-inventory.csv` in your spreadsheet program. The export is a **stocktake**: it describes the containers you just checked, and the next export replaces it, so save a copy of any you want to keep.

**Using EMC Shopkeeper?** The original EMC Shopkeeper can't import this file: it has no CSV import. The file's layout was designed for a personal tool of mine that isn't released.

## The files it writes

All in `<your Minecraft folder>/emcshopscribe/`:

| File | What it is |
|---|---|
| `captures.jsonl` | The log — one line per captured shop, in the order it happened. This is the real record; everything else is derived from it and can be regenerated. Plain text; you can open it. |
| `config.properties` | Your settings, with an explanation attached to every line. Created the first time you run `/scribe on` or `/scribe status`. |
| `learned-names.properties` | Sign shorthand the mod has worked out from your own containers (`Dpslt Lapis Ore` → `Deepslate Lapis Lazuli Ore`), so it recognises the same sign next time without the container open. |
| `shop-inventory.csv` | Your shop's inventory: one row per item, with its quantity, lot size and prices, and how sure the mod is of each row. Written by `/scribe export`. |
| `all-captures.csv` | Every capture ever, flattened into a spreadsheet — the file to look at when a number seems wrong. Each item is named by Minecraft's name and id, and by EMC Shopkeeper's name if you use its catalog (see below), beside the sign's own text. |
| `unresolved.txt` | Shops the mod could not identify, and what to do about each (usually: open that container while recording, which teaches it). |
| `scanned-signs.csv` | What area scans found: one row per shop sign, no stock, CHOOSE signs included. Never part of `shop-inventory.csv`. Names each item the same four ways and gives the price of one item, so shops can be compared. A name the mod cannot work out is left blank. |

The export files are overwritten each time rather than dated, so there is only ever one of each to pick in an import dialog.

## Settings

| Key | Default | Meaning |
|---|---|---|
| `myAccounts` | your login | Your other Minecraft accounts, comma-separated. A shop signed by any of them counts as yours — which decides both what is recorded at all (see `capture.onlyMyShops`) and what `shop-inventory.csv` counts as your inventory. |
| `catalog.path` | blank | Optional. An item catalog whose names the exports should use — see below. |
| `export.includeInferred` | `true` | Keep rows whose item name the mod worked out rather than matched exactly. |
| `capture.onlyMyShops` | `true` | Only record shops whose sign carries one of your accounts. **On, and it cannot be switched off in this build** — see "what it never does". |
| `export.stalenessDays` | `30` | How far back `/scribe export days` reaches when you do not give it a number. It no longer drops anything from an ordinary export. |

## Item names

EMC abbreviates item names to fit a sign: `Lime Gl Tcotta`, `Cr Deepslt Tiles`, `Dpslt Lapis Ore`. The mod expands these four ways — an exact match, a name it has learned from one of your own containers, **a dictionary of 236 abbreviations it ships with**, or by working out which item name the shorthand could be an abbreviation of. The names it works from are Minecraft's own, read from your copy of the game, so every update brings its new items. When it cannot tell, it says so rather than guessing.

The built-in dictionary was built by walking a real residence of about 240 shops and reading each sign against the container it sells from, so every pair in it was confirmed by what was actually in the barrel — none is a guess. Anything you confirm yourself takes precedence over it, and your own file only ever holds what you found.

The exports use Minecraft's own item names. **Optionally**, if you have an `items.xml` item catalog from EMC Shopkeeper, point `catalog.path` at it and they use that program's names instead. Most players can ignore this. The file is deliberately **not** bundled with this mod, because the original EMC Shopkeeper project it comes from has no licence that would allow it.

## Building from source

Needs a **JDK 25** — Minecraft 26.3 targets it. From the repository root:

```bash
./gradlew build
```

That compiles the mod, runs the test suite and puts the jar in `build/libs/`. `./gradlew runClient` launches a development client for offline testing, and `./gradlew runCaptureProbe` drives the whole capture-and-export path through a real client automatically and prints `PASS` or `FAIL`.

Three of the test classes check the export against the desktop tool its layout was designed for. That tool isn't public, so expect those tests to be reported as skipped.

## How the project is organised

Everything that decides anything — reading a sign, working out which container it belongs to, counting stock, writing the CSV — lives in a package with no Minecraft code in it at all, so it can be tested without launching a game. The part that touches Minecraft is a thin shell that converts what the game knows into what that code expects.

If you want the reasoning rather than the code, the documents are the point of this repository:

- [`docs/OVERVIEW.md`](docs/OVERVIEW.md) — what this is and why
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) — the code map and what was measured in game rather than assumed
- [`docs/DECISIONS.md`](docs/DECISIONS.md) — every design decision, dated, with its reason
- [`docs/specs/`](docs/specs/) — the sign grammar and the capture/export rules, each with its test table
- [`research/sign-ground-truth.md`](research/sign-ground-truth.md) — the in-game evidence all of the above rests on, including how EMC actually decides which container a shop sign belongs to

This repository is a curated publication: the mod's complete source, plus the documents worth reading. The working notes it was built from — the plan, the session journal, the in-game checklists, the raw capture logs and the correspondence with EMC staff — stay in a private repository. Two consequences are worth knowing. The **documents** cite numbered plan tasks (`PLAN 4.3` and the like) from that working repo; every entry stands on its own, so those are provenance rather than links you are missing — and the **source code** deliberately cites none, its comments pointing only at decisions and specs that are here. And a few documents are lightly redacted: other players' names are replaced with placeholders (`AnotherPlayer`, `anotherplayer2`, and so on), and EMC staff correspondence is summarised rather than quoted, because those were private messages. Where the sign grammar labels a row `[real]`, the sign really was observed in game — only its owner's name is substituted.

## Licence

MIT — see [`LICENSE`](LICENSE). Copyright © 2026 PolymerTim.

EMC Shopkeeper's `items.xml` is not included here and is not covered by that licence.
