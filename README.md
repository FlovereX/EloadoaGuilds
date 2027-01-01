# EloadoaGuilds 0.6.2

For Eloadoa Paper 1.21.11 / Java 21.

**Download:** [EloadoaGuilds-0.6.2.jar](dist/EloadoaGuilds-0.6.2.jar) (latest compiled version). Install on the Eloadoa backend only, not Velocity or Seven Crowns. Core features require no database or additional plugins. PlaceholderAPI and Skript are optional integrations.

## Install
1. Schedule a restart, stop the Eloadoa Paper backend and back up its plugin data.
2. Remove the old EloadoaGuilds JAR from plugins/ and upload EloadoaGuilds-0.6.2.jar. Keep plugins/EloadoaGuilds/ intact. Never run two versions together.
3. Start Paper. Look for "EloadoaGuilds enabled: 0 guilds loaded." (or existing count).
4. Verify /plugins and /guild on a regular, non-OP account.
5. If the server already has a plugin claiming /guild or /gc, use /eloadoaguilds:guild or /eloadoaguilds:gc and resolve the conflict before launch.

## Commands
- /guild — dashboard; /guild help — contextual help
- /guild create <name> — a unique 3-24 character name; no cost in this release
- /guild invites — left-click to accept, right-click to decline; or /guild accept <name> and /guild decline <name>
- /guild invite <online player> — leader/officer only
- /guild members, /guild info [name], /guild list, /guild settings
- /guild progress (aliases /guild xp, /guild level) — XP, personal contribution, daily cap, unlocks
- /guild challenges — daily and weekly cooperative objectives, progress and lifetime completions
- /guild cosmetics — guild tag colors, emblems, prestige and achievement status
- /guild foreman — verified guild material contributions and donation milestones
- /guild color <color> — leader, level 15+
- /guild emblem <emblem> — leader, level 25+
- /guild top — paginated guild leaderboard, sorted by total XP then name
- /gc <message>, /guild chat <message> — private messages to online guild members
- /guild tag <tag|clear>, /guild description <text|clear> — leader only; new tag changes unlock at level 5
- /guild promote <member>, /guild demote <member> — leader only
- /guild kick <member> — leader or officer, subject to role hierarchy
- /guild transfer <member> confirm — leader only, old leader becomes officer
- /guild leave confirm — non-leader; leader must transfer or disband
- /guild disband confirm — leader only, permanently disbands the guild

Guild starting capacity: 10 members by default, increases with guild level. Invites expire after 600 seconds, are held in memory, and do not survive a restart.
Guilds are invite-only, with no claim or PvP overrides. Guild tags are visible in the dashboard and optionally in public chat and TAB. Progression, challenges, and achievement rewards are non-economic; no guild land claims, combat boosts, or money rewards are added.
Guild chat uses a private command, not the global chat channel. It is not automatically governed by other chat mute or filtering plugins; staff can disable sending with the independent permission below. No Discord relay is included.

## Member skins (0.6.1)
- The member roster displays each member’s player head, including offline members. Names, roles, online status at menu open, XP and donations remain in the lore.
- Online profiles use the authenticated skin; absent profiles resolve asynchronously by UUID, with a bounded in-memory cache and failed-lookup cooldown. Open menus refresh when skins arrive. If a skin cannot be fetched, the default head is shown. The contribution screen also uses your head.
- No guild data or config migration is needed from 0.6.0.

## Progression (0.2.0)
- Each eligible member earns 25 guild XP after five consecutive sampled active minutes by default. Each one-minute interval must include movement between blocks or an allowed block interaction, break or placement. This is an activity heuristic, not perfect bot detection.
- The exact allowed world names default to world, world_nether and world_the_end. Only survival players with guild and XP permissions qualify, and hub, creative, flying and offline players do not earn XP. Missed or overlong scheduler intervals are not backpaid. Changing world, game mode or guild, disconnecting or inactivity resets the in-memory streak. First sample establishes a baseline, so the first grant may take about six minutes.
- The 600 XP per-player daily cap is global across all guilds and survives restart; it resets at midnight America/New_York. Each grant and daily ledger change commits together. XP stays with the guild when a member leaves; their displayed contribution resets on a future new membership.
- No commands let players or regular staff mint XP. There is no XP for individual blocks, kills, or economy transactions.
- The total XP required to reach level L is 250 × (L-1) × L. Maximum level 50 (612,500 XP). Unlocks are cosmetic/social only.

| Level | Total XP | Benefit |
| --- | ---: | --- |
| 1 | 0 | Starting capacity (10 by default) |
| 5 | 5,000 | Custom guild tag |
| 10 | 22,500 | +10 slots |
| 15 | 52,500 | Custom tag color |
| 20 | 95,000 | +20 slots total |
| 25 | 150,000 | Guild emblem |
| 30 | 217,500 | +30 slots total |
| 50 | 612,500 | Automatic prestige star on guild tag, maximum-level status |

Capacity is capped at 40. An existing larger guild is not kicked or reduced to fewer actual members when upgrading or changing capacity settings; new invites and accepts are limited until there is room. Existing v0.1 tags are kept; tag changes other than clearing or retaining an identical tag stay locked until level 5.

## Challenges and achievements

Every completed active-play award interval counts as one cooperative challenge credit, including at level 50. Default goals are 10 daily credits and 60 weekly credits (50 and 300 combined active member-minutes with the default five-minute interval). Each member has a separate, cross-guild daily credit cap of ceil(daily-xp-cap / xp-per-award), 24 by default. The cap persists and cannot be reset by switching guilds. Daily goals roll over at Eastern midnight, weekly goals at Monday Eastern midnight. Completions count once per period, notify online members, and remain visible as lifetime achievements. No bonus XP, currency or items are awarded. Progress is updated on award intervals, not in real time.

Cosmetic unlocks are automatic. Leaders can select one of gold, aqua, green, purple, blue, red, white at level 15 and shield, star, crown, crystal, flame, compass at level 25. The emblem is a GUI icon, not a physical item. Prestige is automatic at level 50, with a star on an existing tag, no XP reset. No paid perks or combat benefits.

## Public chat and TAB

Paper public chat appends the guild tag to the display name passed into the existing chat renderer. This does not modify LuckPerms prefixes, permissions, private guild chat or message contents. If an existing formatter ignores the display name or replaces the renderer, configure that formatter's PlaceholderAPI tag instead; set `chat.append-guild-tag: false` to prevent duplicates.

If PlaceholderAPI is installed on Eloadoa, the plugin registers an internal expansion automatically. No eCloud download is needed. Add the placeholders to your existing TAB groups.yml on the Eloadoa backend, preserving rank prefixes/suffixes and other groups. See [integration/tab-groups-example.yml](integration/tab-groups-example.yml).

Placeholders (empty for players without a guild):
- `%eloadoaguilds_tag%` (e.g. [VLR])
- `%eloadoaguilds_tag_colored%` (legacy color codes, reset after tag)
- `%eloadoaguilds_name%`, `%eloadoaguilds_level%`, `%eloadoaguilds_xp%`, `%eloadoaguilds_prestige%`
- `%eloadoaguilds_emblem%`, `%eloadoaguilds_foreman%`, `%eloadoaguilds_daily_wins%`, `%eloadoaguilds_weekly_wins%`

Test with `/papi parse me %eloadoaguilds_tag_colored%`, then `/tab reload`. This is local to Eloadoa; do not configure the same expansion on Velocity or Seven Crowns. No cross-server synchronization is included.

## Community Foreman (Skript)

The optional read-only hook uses Eloadoa's existing `/donate` and global Skript variable `eloadoa::foreman-v2::players::<UUID>::total`. It captures the total immediately before the normal player command and reads the actual positive delta on the next server tick. It never changes Skript variables, donations, unlock permissions, project phases, inventory, money or guild XP. Commands that donate zero items earn zero credit. Repeated commands in a tick are coalesced. If the total is briefly unreadable after a donation, the plugin keeps the original baseline and checks again for about ten seconds, then drops that donation. A total below the highest one known is not trusted until it has stayed consistent for one minute, which is how a real Foreman reset is recognised; donations in that minute get no guild credit. Credit is never more than one held stack (64) per `/donate` command. A larger rise means a reading was wrong, so it is logged and nothing is credited. Historical donations are intentionally not attributed; only new successful donations by a current guild member are tracked. If a player changes guild/world/mode or disconnects before verification, or a server shuts down before the scheduled check, the guild gets no credit for that unverified delta (Foreman itself is unaffected). Direct admin edits, aliases, other donation commands, or an entirely different Foreman script are not supported. Existing Skript data remains the authority.

Open /guild foreman to view your current membership contribution, guild lifetime total and cosmetic achievement milestones at 64, 512 and 4096 materials. If Skript or its variable API is unavailable, the rest of the guild plugin still works.

## Moderation and configuration safety

- `/gc` and `/guild chat` respect EssentialsX mutes. Guild chat needs EssentialsX: if it is missing, disabled or cannot be read, the message is refused and the player is told why. Everything else in the plugin works without it.
- If `config.yml` has a YAML mistake, the plugin logs the problem, leaves the file exactly as it is and does not start. Guild data is not touched. Fix the file and restart. The file is only rewritten when an update adds settings, and then in a single step.
- A setting with the wrong type (for example text where a number belongs) is named in the log and its default is used. The file is not changed.

## Permissions
- eloadoa.guilds.use (default true): guild menus and commands
- eloadoa.guilds.chat (default true): send guild chat
- eloadoa.guilds.earn-xp (default true): earn guild XP through eligible active play
- eloadoa.guilds.admin (default op): guild moderation

For LuckPerms admins (console):
```text
lp group admin permission set eloadoa.guilds.admin true
```
For a player who must not send guild chat:
```text
lp user PLAYER permission set eloadoa.guilds.chat false
```
To remove that explicit restriction: lp user PLAYER permission unset eloadoa.guilds.chat

Staff commands (console or permitted admin):
- /guild admin list [page] — shows guild UUIDs
- /guild admin rename <guild UUID> <new name>
- /guild admin clear <guild UUID> tag
- /guild admin clear <guild UUID> description
- /guild admin disband <guild UUID> confirm — irreversible
Staff mutations are logged; moderation permission does not let staff automatically read guild chat.

## Data
plugins/EloadoaGuilds/config.yml: starting max-members, max-guilds, invite-expiry-seconds and progression settings. New default keys are merged on upgrade.
plugins/EloadoaGuilds/guilds.properties: persistent memberships, roles, names, tags, descriptions, XP, contributions, cosmetic selections, challenge periods/wins, and Eastern-day XP and challenge credit ledgers. Created on first mutation. Back up this directory while the server is stopped. Do not edit the properties manually while running. The plugin refuses to load invalid data rather than erasing it. Mutations are atomic file replacements on filesystems that support them; write failures reject the change.

### Migration and rollback
Version 0.6.0 accepts schema 1 and 2, retaining prior guild IDs, members, roles, names, tags, descriptions and existing XP/daily XP ledger. New challenge and donation totals begin at zero; previous daily XP consumption is carried over into the challenge credit cap. First successful mutation writes schema 3. Back up the entire plugin directory before upgrading. To roll back, stop Paper, restore the matching pre-upgrade plugin data/config backup, and replace the JAR; older versions reject schema 3. Rolling back loses changes made after the backup.

## Verify on staging / non-OP accounts
- Regular players can open /guild and create distinct guilds; duplicate names and multiple memberships are denied.
- Open /guild members with a custom-skinned online member and another offline member; wait for their heads to resolve. Close the menu or switch screens during a lookup and check that the new screen is unaffected. Verify the contribution head in /guild progress.
- Invite, accept/decline, verify role hierarchy, and confirm only members receive /gc.
- Try shift-click, drag, number key, double-click in each GUI; no items should enter/leave the GUI.
- Verify guild leader can promote/demote, transfer and kick, but members cannot.
- Staff commands denied to regular players; admin can list and moderate only when authorized.
- Restart, verify memberships/roles/tags persist. Invitations intentionally expire on restart.
- Delete test guilds only with explicit confirmation; do not disband real player guilds.
- Check /guild progress and /guild top. Play actively in survival for at least six minutes, and verify the award, then verify no award for equivalent time in the hub, creative mode or AFK.
- For quicker testing on an isolated staging server only, set progression.active-minutes-per-award to 1 and progression.xp-per-award to 1000; restart and use test guilds. Keep defaults on production.
- Restart after earning XP, verify balances and daily limits persist. Check that leaving one guild and joining another does not reset the daily cap.

- Open /guild challenges; validate active credits and completion, and verify no credit in hub or creative. Check /guild cosmetics and /guild foreman.
- On a staging server with an eligible member holding required materials, run /donate and confirm the resulting actual material delta appears once in /guild foreman; try an empty hand and restart.
- With TAB and PlaceholderAPI installed, validate the placeholder and rank formatting on a tagged guild. Test public chat and /gc separately.

## Build
Source requires a Java 21 JDK and Maven. Run mvn clean package. The test phase runs the standalone GuildServiceTest harness; artifact at target/EloadoaGuilds-0.6.2.jar. Paper API and PlaceholderAPI are provided dependencies, not bundled.
The delivered artifact was compiled with ECJ against the Paper 1.21.11 API snapshot and PlaceholderAPI 2.11.6, targeting Java 21, and passed 269 standalone checks (61 service, 158 progression/migration, 36 challenge/cosmetic/Foreman, 14 skin-cache checks). Maven build instructions are provided for future development. Live Paper startup, actual GUIs, and installed TAB/Skript hook behavior still require on-server verification.

## Bedrock / Floodgate compatibility

Keep the default Floodgate username-prefix of "." and replace-spaces: true. The plugins accept the original Java name format plus dot-prefixed labels (letters, numbers, combining marks, underscores and an optional numeric suffix; maximum 33 UTF-16 units). UUIDs remain the identity; the prefix is not used for authorization. Linked accounts keep the identity supplied by Floodgate. No data schema changes. Back up all plugin data before upgrading: older releases cannot load newly saved dot-prefixed names. Test on the actual Paper/Velocity network before opening Bedrock access publicly. Bedrock skin textures may be unavailable; default heads are the fallback.
