# Changelog

## Unreleased
- Guild chat (`/gc`, `/guild chat`) now respects EssentialsX mutes and is refused when the mute cannot be checked.
- A malformed `config.yml` is reported and left unchanged instead of being replaced with defaults.
- Foreman credit now comes from the donation report sent by the updated Foreman script, with a unique ID per donation. The plugin no longer reads Foreman totals, so resets and wrong totals cannot create credit. **The updated script is required for guild donation credit.**
- Guild data stays at schema 3 with one added key, `donations.recent`, which 0.6.2 ignores. New hidden permission `eloadoa.guilds.donation-report`. EssentialsX is a new optional dependency, needed for guild chat.

## 0.6.2
- Accept default Floodgate dot-prefixed member names on create, accept, rename and reload without changing guild data schema.
- Refuse invalid names before saving and ambiguous member-name lookups; use UUID for ambiguous names.
- Keep the existing skin fallback for missing textures.

## 0.6.1
- Show actual member skins in the roster for online and offline players, plus the personal contribution head.
- Resolve missing textures asynchronously by UUID, with limited caching, retries and safe live menu updates. Default heads remain if a skin is unavailable.
- No persistence or permission changes.

## 0.6.0
- Added persistent daily/weekly cooperative guild challenges with Eastern resets, cross-guild credit caps and lifetime completion achievements.
- Added level-15 tag colors, level-25 guild emblems and automatic level-50 prestige.
- Added optional PlaceholderAPI expansion and Paper public chat tag renderer integration.
- Added read-only Eloadoa Foreman /donate verification and contribution milestones. No project phase or economy changes.
- Added schema 3 migration preserving schema 1/2 data; backup before updating.
- Compiled for Java 21 and passed 255 standalone checks. Live Paper/TAB/Skript testing remains pending.

## 0.2.0
- Added 50 guild levels, active survival XP, persistent per-player daily XP cap in Eastern time, member XP contributions and paginated guild rankings.
- Added an experience progress bar, guild milestones, capacity unlocks, and level-5 custom tag unlock. Existing tags remain in place.
- Guild membership, names, tags and roles migrate from v0.1 data without losing information. Save format advances to schema 2 on first mutation; backup is required before upgrade.
- Activity sampling excludes hub, creative/flying, idle and offline players; not a full anti-cheat.
- Preserved prior guild-management and chat features. No economy rewards or Foreman changes.
- Verified Java 21 compilation against Paper 1.21.11, 219 standalone checks. Live server testing pending.

## 0.1.0
- Initial guild dashboard, membership, invitations, roles, private chat, persistence, staff moderation and GUI protections.
