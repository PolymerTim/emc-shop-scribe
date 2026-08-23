# Overview

## About this file
**Purpose:** what this project is and why, for a reader with no context. Rarely edited.

## What

A **client-side Fabric mod** for Empire Minecraft (EMC) that captures the owner's shop data out of the game: it reads EMC shop signs (owner, lot size, buy/sell prices, item) and — when the player opens one of their own shop containers — records the stock inside. Captures append to a local log and export to CSV, including the exact CSV format the modernized **EMC Shopkeeper** desktop app imports (its task 3.9), closing the loop: sales history from the website (Shopkeeper) + offerings and stock from in-game (this mod), with zero hand-typing.

## Why

Getting inventory and price lists out of Minecraft has always been manual pain for EMC shopkeepers; rupee-history scraping sees *transactions* but never *offerings* (new stock and price changes are invisible until someone buys). Sign text is already sent to every client that can see the sign; this mod just writes down what the player's own client already knows — the same category as the community-accepted Chester mod (the original Shopkeeper author's companion) and far less than the conditionally-approved World Downloader.

## Non-negotiables

1. **No use on EMC before staff approval.** EMC's mod policy is default-deny (an unlisted mod is disallowed). All development and testing happens offline in single-player. See `research/mod-policy-findings.md` and DECISIONS D-02.
   > *Updated 2026-08-10 (**D-28**): staff permitted **testing** of container-open capture on EMC, and the mod has run there. The principle stands and the scope is narrow — the area scan is still not approved, nothing is distributed until a separate approval, and this is a testing window rather than a standing licence. The gate section of `CLAUDE.md` is the current statement.*
2. **Passive only:** the mod never sends packets, commands, clicks, or movement. It reads what the server already sent and writes local files.
3. **Privacy tiers:** the baseline mode only captures shops whose container the player can open (i.e. their own). Area scanning of others' signs ships disabled until staff bless it, with restriction options (line-of-sight, own-residence-only) built in.
   > *Corrected 2026-08-12 (**D-36**) — the parenthetical was an assumption, and it was wrong. "A container the player can open" is **not** the same as "their own": an EMC residence can set a preview flag that lets any visitor open every container on it, and the mod recorded another player's shop through one before this was found. Capture is now restricted to signs owned by the player's own accounts, hard-enabled in the build (`Config.FOREIGN_CAPTURE_AVAILABLE = false`). The principle was right; the mechanism it named did not deliver it.*
4. **Local data only:** nothing is transmitted anywhere. Community data sharing is a future staff conversation, not a v1 feature.

## Relationship to EMC Shopkeeper (the sibling project)

Independent project, separate repo/toolchain (Gradle+Fabric vs Maven+Swing), same owner, same doc conventions. Coordinates on exactly one contract: the Shopkeeper 3.9 inventory CSV (`emc-shopkeeper-update/docs/specs/inventory-import.md`). This mod reads Shopkeeper's `items.xml` catalog *if locally present* for name resolution but never bundles it (mangstadt-lineage data; see mod DECISIONS D-06 vs Shopkeeper D-06). Concept history lives in `emc-shopkeeper-update/docs/specs/shop-sign-mod.md`.

## EMC glossary (minimum needed here)

- **Rupees (r):** EMC's currency. **Town/residence (res):** player-owned plots where shops exist; identified by name and numeric address. **Shop sign:** EMC-server-managed sign (owner/qty/prices/item) linked to a container; created by typing a skeleton and finalizing with the item in hand. **CHOOSE sign:** multi-item shop variant (out of scope). **smp1…smp9, utopia:** EMC's servers.
