# Residence boundaries from EMC's live map — research, 2026-08-18

## About this file

**Purpose:** what EMC's public Dynmap exposes about residences, what of it is worth using, and the
shape of a design that uses it **without the mod ever touching the network**. Prompted by the owner's
question: could the map tell the mod which residence a shop is on, instead of relying on `/res info`
— especially for Mode 2, which can scan across a street.

**Status: research, not a decision and not a task.** Nothing here has been built. It exists so the
Mode 2 conversation (PLAN 5.1/5.2) can start from measurements instead of from guesses. The
wish-list entry in `../docs/PLAN.md` is the schedulable form.

**Companion files:** `emc-map-residence-data/town-grids.json` (the derived geometry, ~10 KB) and
`emc-map-residence-data/derive-town-grids.js` (the script that produces it, so a future session can
re-derive rather than trust). **The raw marker files are deliberately not committed** — see §5.

*Dated note, 2026-11-02: the design in §4 has since been built, as the area scan's plot check (D-47, D-51). The mod ships the derived geometry as `src/main/resources/emcshopscribe/town-grids.json`, identical to the companion file here. The research below is kept as written.*

## 1. What the map is

Each server publishes a Dynmap 3.9 instance at `https://<server>map.emc.gs/`, world `town`. All
residences live in one public JSON, no authentication:

```
https://<server>map.emc.gs/tiles/_markers_/marker_town.json
```

~670–870 KB per server, ~7.9 MB for all ten. Each area carries exactly the three fields a capture
record stores:

```
label: "FierendenMDS-2"                                    -> res.name
desc:  "<h3>FierendenMDS's Residence</h3> Address: 5496"   -> res.owner, res.address
x: [1286,1286,1406,1406]   z: [1156,1276,1276,1156]        -> a 120x120 rectangle
```

**Every area is an axis-aligned rectangle** — 4 corners, no exceptions across ~19,000 residences. So
containment is a point-in-rectangle test, never polygon maths.

**Rectangles overlap only as parent/subzone.** A subzone's label is `<residence>.<zone>`
(`example-3.sheep`). Measured: 3,319 overlapping pairs on utopia, 98 on smp4, and
**0 cross-residence overlaps on either**. Disambiguation is one rule — ignore labels containing a dot.

## 2. Measured facts

| Question | Answer |
|---|---|
| Main residences, all 10 servers | **19,077** (129 have no address) |
| Distinct addresses | **18,948** |
| Addresses reused between servers | **0** — an address identifies a residence Empire-wide |
| Does `/res info` give boundaries? | **No.** Residence, Owner, Address, derelict status, flags — no coordinates |
| Is the address derivable from position? | **No.** Assigned in a **spiral** inward from the town edge, not row-major |

**Validated against real data**, which is the only reason to believe any of it: all **226** sign
positions from the 2026-08-16 walk (`captures/2026-08-16-upgrade-walks/`), looked up by rectangle
against the utopia marker file, returned **226/226 exact matches on name, owner *and* address** —
zero wrong, zero missed, zero ambiguous. It reproduces `/res info` from coordinates alone.

## 3. The finding that changes the design — towns are grids

Utopia is not 960 arbitrary rectangles. It is a **31x31 grid** of 120x120 plots. The smp towns are
**45x45** grids of 60x60 plots. Street widths alternate (gaps of 124/133 on utopia, 64/73 on smp),
but the offsets repeat exactly.

So a server's entire town geometry is **~45 x-offsets + ~45 z-offsets + one plot size** — and all ten
together are about **5 KB**. That is `town-grids.json`.

**Validated the same way:** using grid offsets alone — no per-residence records, no owner names, no
addresses — all **226 real signs land in a cell, and all 226 land in the correct one**.

Exceptions to be honest about:
- **0.2–0.8% of plots are odd-sized** (4–16 per smp server: staff areas, arenas, `The_Pit`).
  **Utopia has zero.** A position that does not fall cleanly in a cell should be declined, not guessed.
- **Not every cell is a residence** — 958 of 961 on utopia. Harmless when paired with `/res info`.
- **A town expansion would change the grid.** Rare, and self-detecting: a sign outside every cell.

## 4. The design this suggests (not built)

Split *geometry* from *ownership*, so each half comes from the source that suits it:

- **Geometry — shipped, ~5 KB, static.** Street-grid offsets. Never stale, because roads do not move.
- **Identity — from `/res info`, live and passive.** Owner, address, name. Always current however
  often a residence changes hands. This is what the mod already does.

Why this beats the obvious alternative of reading the marker file at runtime:

1. **The mod never touches the network.** D-07/D-26 stay exactly as they are — provably zero outbound
   calls, which is the sentence the staff permission rests on.
2. **Nothing meaningful is redistributed.** 19,000 player names paired with their coordinates is a
   real privacy artifact; ~90 numbers describing a street layout is not the same kind of thing.
3. **Nothing to refresh**, no config key, no download step for the player.

**The Mode 2 payoff, which is the point.** Mode 2's central objection is that a radius scan reads
other people's property — the "View Not Intended Areas" question staff never answered. Grid geometry
turns the answer from a promise into arithmetic: the scan volume *is* the residence rectangle, and no
code path extends past it. That is the same shape as `MODE_2_AVAILABLE` and
`FOREIGN_CAPTURE_AVAILABLE` — a property of the build (D-26), which is the argument that got Mode 1
approved.

## 5. Caveats that must not be dropped

- **`robots.txt` disallows `/tiles/`** — the exact path the marker files sit on:
  `User-agent: * / Disallow: /tiles/`. Aimed at search engines indexing map tiles, and a person
  opening the map in a browser is unaffected; but a program fetching that path automatically is
  squarely what it addresses. **This is the reason the design above puts no fetching in the mod**,
  and the reason obtaining the offsets should stay a deliberate human act.
- **The raw marker files are not committed here** — ~8 MB carrying 19,000 players' names and
  coordinates. The derived geometry is committed instead, with the script, so the finding is
  reproducible without the repo becoming a copy of EMC's residence database. Re-fetch by hand if the
  grid ever needs re-deriving.
- **Dated note, 2026-11-01 — the description of the exceptions in §3 was incomplete.** Re-derived from fresh marker files: the 73 odd-sized residences are 35 of 124x124 spanning a street (EMC's attractions), 37 one block off the usual size, most of them ordinary players' plots, and 1 fragment. Street lines are unchanged since August. §1's "0 cross-residence overlaps" was measured on two servers; smp3 has one pair that overlaps. D-51 has the rule this led to. `oddSized` in the derived file is replaced by `oddAreas`.
- **Still worth raising with staff** (PLAN 5.2), but the ask is small: not "may the mod use your map
  data?" but "Mode 2 will confine itself to your own residence using the town grid, and here is how."
