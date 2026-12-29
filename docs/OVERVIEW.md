# Overview

## About this file
**Purpose:** what this project is and why, for a reader with no context. Rarely edited.

## What

A **client-side Fabric mod** for Empire Minecraft (EMC) that captures the owner's shop data out of the game: it reads EMC shop signs (owner, lot size, buy/sell prices, item) and — when the player opens one of their own shop containers — records the stock inside. Captures append to a local log and export to CSV, including an inventory CSV that opens in any spreadsheet program. Its layout was designed for the owner's own desktop tool (below), closing the loop: sales history from the website + offerings and stock from in-game, with zero hand-typing.

## Why

Getting inventory and price lists out of Minecraft has always been manual pain for EMC shopkeepers; rupee-history scraping sees *transactions* but never *offerings* (new stock and price changes are invisible until someone buys). Sign text is already sent to every client that can see the sign; this mod just writes down what the player's own client already knows — the same category as the community-accepted Chester mod (the original Shopkeeper author's companion) and far less than the conditionally-approved World Downloader.

## Non-negotiables

1. **Nothing on EMC beyond what staff have permitted.** EMC's mod policy is default-deny (an unlisted mod is disallowed; `research/mod-policy-findings.md`). Staff set the terms for the area scan (D-47) and approved the mod for use and release on 2026-12-27 (D-55). The approval covers the mod as described to them, so loosening a limit means asking again.
2. **Passive only:** the mod never sends packets, commands, clicks, or movement. It reads what the server already sent and writes local files (D-07, D-26).
3. **Privacy tiers:** stock is recorded only from shops signed by the player's own accounts — not from every container the player can open, because a residence's preview flag lets visitors open other players' containers (D-36, hard-enabled in the build). The area scan records other players' signs, never their stock, and only within a small cube on the plot the player is standing on (D-47).
4. **Local data only:** nothing is transmitted anywhere. Community data sharing is a future staff conversation, not a v1 feature.

## Relationship to EMC Shopkeeper (the sibling project)

**In these documents, "Shopkeeper" and "the sibling" mean the owner's personal, unreleased desktop tool, not the original EMC Shopkeeper by mangstadt.** The original cannot import this mod's files: it has no CSV import, and its one inventory import read files written by the Chester mod, which is no longer available (D-57).

Independent project, separate repo/toolchain (Gradle+Fabric vs Maven+Swing), same owner, same doc conventions. Coordinates on exactly one contract: the Shopkeeper 3.9 inventory CSV (`emc-shopkeeper-update/docs/specs/inventory-import.md`). This mod reads Shopkeeper's `items.xml` catalog *if locally present* for name resolution but never bundles it (mangstadt-lineage data; see mod DECISIONS D-06 vs Shopkeeper D-06). Concept history lives in `emc-shopkeeper-update/docs/specs/shop-sign-mod.md`.

## EMC glossary (minimum needed here)

- **Rupees (r):** EMC's currency. **Town/residence (res):** player-owned plots where shops exist; identified by name and numeric address. **Shop sign:** EMC-server-managed sign (owner/qty/prices/item) linked to a container; created by typing a skeleton and finalizing with the item in hand. **CHOOSE sign:** multi-item shop variant; an area scan records its price and existence, with no item (D-52). **smp1…smp9, utopia:** EMC's servers.
