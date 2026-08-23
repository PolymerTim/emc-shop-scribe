# EMC mod-policy research findings

## About this file
**Purpose:** point-in-time record (2026-07-19) of EMC's mod policy as it applies to the shop-sign capture mod — sources, precedents, sensitivities, predicted approval outcome, and the scope matrix keyed to possible staff answers. Input to the project's DECISIONS and the staff inquiry. Historical once the staff reply arrives; fold the reply in as a dated addendum, don't rewrite.

## Sources (empireminecraft.com wiki, read 2026-07-19 via in-app browser)
- `wiki/using-mods-on-the-empire/` — classification system (last modified 2021-03-03)
- `wiki/request-a-mod/` — the request route (last modified 2018-07-11)
- `wiki/conditionally-approved-mods/` — conditions per mod (last modified **2026-01-24** — actively maintained)
- `wiki/approved-mods/` — approved list incl. "Private mod approval" section (last modified **2026-01-24**)
- `wiki/disallowed-mods/` — banned list + catch-all (last modified **2026-01-24**)

## The rules that matter

1. **Default-deny.** Mods fall into four classes (Approved / Conditionally Allowed / Disallowed / Incompatible). The disallowed page's catch-all: "Any mod that is not approved, conditionally approved, or deemed incompatible." — i.e. an unlisted mod is disallowed, and using one is a Rule #4 (hack/cheat/exploit) offense. **Consequence: approval is required before ANY use of our mod on EMC — not just before distribution.** (This corrects the concept doc's earlier "personal use is defensible meanwhile" assumption.)
2. **The request route.** Mod approval requests go by forum private message to **chickeneer** (named on both the Request-a-Mod page and the current Approved page), including a link to the mod. The process expects a finished, linkable mod — so our ask is a two-step: concept inquiry first (before building), formal listing request later with source/link.
3. **"Private mod approval" exists.** The Approved page has a section documenting players' own private custom mods, with a precedent entry (player WitherDoggie, an interface tweak mod). Our request lands in an established category — we are not asking for something without precedent.
4. **The governing principle** is "no unfair advantage," elaborated as: no impossible-for-vanilla actions, no viewing/saving areas you're not intended to access, no see-through-walls ("directly or indirectly"), no event cheating, and (for macros/automation) no world *interaction* beyond human-plausible rates or while away.

## Precedents relevant to us (all currently listed)

- **World Downloader — conditionally approved.** Saves entire loaded areas (necessarily including every sign) with conditions, paraphrased: don't save areas you're not intended to access (e.g. other players' builds without permission), don't use it to locate spawners/ores, don't cheat in events. Our mod records strictly less (shop-sign text only).
- **Minimap/HUD mods (JourneyMap, VoxelMap, Xaero's, MiniHUD) — approved/conditional.** Passive reading + local persistence of loaded-chunk data is accepted; the restrictions target revealing hidden things (full cave maps, through-wall mob radars).
- **Client-side data readers on the plain-approved list:** NBT Tooltip, ShulkerBoxTooltip, Inspecio, WTHIT/Jade, EasierChests. Reading data the server already sent to the client is an accepted mod category.
- **Empire Minecraft Utilities (Fabric)** — an EMC-specific community mod, plain-approved. EMC-targeted client mods are a known category.
- **Replay Mod — conditionally approved.** Records everything around the player; conditions are about camera abuse, not the recording.
- **Macros section** shows the philosophy: what's regulated is world *interaction* (clicks, placements, rates, away-from-keyboard). Our mod interacts with nothing — it sends no packets, clicks nothing, places nothing; to the server it is indistinguishable from a vanilla client.

## Sensitivities to design around

1. **"See through walls … directly or indirectly."** A loaded-chunk scan reads sign data through walls — including signs in enclosed rooms the player can't enter. Even though shop signs are public-facing commerce data, an unfiltered chunk scan could pattern-match to the x-ray category. **Design consequence: the capture predicate must be pluggable** so any staff-preferred restriction is a config change, not a redesign — candidate filters: only signs that parse as valid EMC shop signs (baseline, always on), line-of-sight/raycast check, only signs actually rendered on screen, own-residence only.
2. **"Save or view areas/aspects you are not intended to have access to normally."** Shop signs exist to be read by visitors, which is our core argument — but the letter should state the mod's honest boundary: it records only what the server already sends every visitor, and container contents only for containers the player themselves opens (others' containers are not readable client-side at all — the server never sends them).
3. **Events:** trivially satisfiable (Town-only tool; no event function). State it anyway.

## Predicted outcome + scope matrix

Most likely: **Conditionally Allowed for personal use** under Private mod approval, with WD-style conditions (own-residence or shop-sign-only limits possible). The letter asks capabilities as separate questions so a partial yes still resolves scope.

| Staff answer | Effect on plan |
|---|---|
| **A. Personal use OK (± conditions)** — most likely | v1 ships as planned; conditions become config defaults/hard limits |
| **B. Own-residence-only restriction** | Scanner gains a hard own-res filter (needs residence detection — see in-game checklist D); Shopkeeper CSV goal unaffected (own shop is the point) |
| **C. Sharing/aggregation also blessed** | Community exporter unlocked as a later feature flag (post-1.0) |
| **D. Sign-scanning denied, container-capture OK** | Chester-equivalent salvage: own-stock capture only, prices typed by hand |
| **E. Everything denied** | No on-EMC use; project shelved; Shopkeeper 3.9 CSV still usable via hand-built spreadsheets |

## Design consequences (feed into DECISIONS)

1. **No on-EMC use before approval — hard gate.** All development and testing happens offline: a single-player test world with EMC-format shop signs replicated from the 2026-07-19 in-game ground-truth research. The mod first runs on EMC only after staff say yes.
2. **Two capture modules, cleanly separable** (sign scanner; own-container recorder) sharing one export pipeline — so outcome D amputates a module without surgery.
3. **Capture predicate pluggable** (sensitivity 1 above).
4. **Don't bundle Shopkeeper's `items.xml`.** Its data lineage traces to mangstadt's project (D-06 permission still pending there). The mod reads a locally-installed Shopkeeper's items.xml for name-resolution enrichment if present, and works without it (raw sign text only). Keeps the mod's own repo free of any license gate.
5. **The mod is original code** — no D-06-style gate of its own; its repo can go public whenever useful, and the formal listing request will need a public link anyway.
6. **Timeline:** concept inquiry PM now → build offline meanwhile → formal listing request with link when working.

<!-- Staff reply: append below as a dated addendum when received. -->
