# EloadoaGuilds 0.2.0

For Eloadoa Paper 1.21.11 / Java 21.

**Download:** [EloadoaGuilds-0.2.0.jar](dist/EloadoaGuilds-0.2.0.jar) (latest compiled version). Install on the Eloadoa backend only, not Velocity or Seven Crowns. No additional plugins or database service required.

## Install
1. Back up Eloadoa and schedule a restart. Stop the Paper server.
2. Stop and back up the server. Move the old EloadoaGuilds-0.1.0.jar out of plugins/ and upload EloadoaGuilds-0.2.0.jar. Keep plugins/EloadoaGuilds/ intact. Do not run both JARs.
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
- /guild top — paginated guild leaderboard, sorted by total XP then name
- /gc <message>, /guild chat <message> — private messages to online guild members
- /guild tag <tag|clear>, /guild description <text|clear> — leader only; new tag changes unlock at level 5
- /guild promote <member>, /guild demote <member> — leader only
- /guild kick <member> — leader or officer, subject to role hierarchy
- /guild transfer <member> confirm — leader only, old leader becomes officer
- /guild leave confirm — non-leader; leader must transfer or disband
- /guild disband confirm — leader only, permanently disbands the guild

Guild starting capacity: 10 members by default, increases with guild level. Invites expire after 600 seconds, are held in memory, and do not survive a restart.
Guilds are invite-only, with no claim or PvP overrides. Guild tags are visible inside the guild plugin; TAB and public chat integration is a later checkpoint. Guild progression is non-economic. Colored public tags, challenges, currency rewards and Foreman integration are not included yet.
Guild chat uses a private command, not the global chat channel. It is not automatically governed by other chat mute or filtering plugins; staff can disable sending with the independent permission below. No Discord relay is included.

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
| 20 | 95,000 | +20 slots total |
| 30 | 217,500 | +30 slots total |
| 50 | 612,500 | Prestige level shown in progress menu |

Capacity is capped at 40. An existing larger guild is not kicked or reduced to fewer actual members when upgrading or changing capacity settings; new invites and accepts are limited until there is room. Existing v0.1 tags are kept; tag changes other than clearing or retaining an identical tag stay locked until level 5.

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
plugins/EloadoaGuilds/guilds.properties: persistent memberships, roles, names, tags, descriptions, guild XP, current-membership contributions and the current Eastern-day XP ledger. Created on first mutation. Back up this directory while the server is stopped. Do not edit the properties manually while running. The plugin refuses to load invalid data rather than erasing it. Mutations are atomic file replacements on filesystems that support them; write failures reject the change.

### Migration and rollback
Version 0.2.0 reads existing schema-1 data, retaining guild IDs, members, roles, names, tags and descriptions, and starts each guild at 0 XP. The first successful mutation writes schema 2. Back up the entire plugin directory before upgrading. To roll back to 0.1.0, stop the server, remove the new JAR, restore your pre-upgrade data/config backup and install the old JAR. Version 0.1.0 will reject schema 2 rather than load it.

## Verify on staging / non-OP accounts
- Regular players can open /guild and create distinct guilds; duplicate names and multiple memberships are denied.
- Invite, accept/decline, verify role hierarchy, and confirm only members receive /gc.
- Try shift-click, drag, number key, double-click in each GUI; no items should enter/leave the GUI.
- Verify guild leader can promote/demote, transfer and kick, but members cannot.
- Staff commands denied to regular players; admin can list and moderate only when authorized.
- Restart, verify memberships/roles/tags persist. Invitations intentionally expire on restart.
- Delete test guilds only with explicit confirmation; do not disband real player guilds.
- Check /guild progress and /guild top. Play actively in survival for at least six minutes, and verify the award, then verify no award for equivalent time in the hub, creative mode or AFK.
- For quicker testing on an isolated staging server only, set progression.active-minutes-per-award to 1 and progression.xp-per-award to 1000; restart and use test guilds. Keep defaults on production.
- Restart after earning XP, verify balances and daily limits persist. Check that leaving one guild and joining another does not reset the daily cap.

## Build
Source requires a Java 21 JDK and Maven. Run mvn clean package. The test phase runs the standalone GuildServiceTest harness; artifact at target/EloadoaGuilds-0.2.0.jar. Paper API is a provided dependency, not bundled.
The delivered artifact was compiled against the Paper 1.21.11 API snapshot build 92 with ECJ targeting Java 21 and passed 219 standalone checks (61 service, 158 progression and migration). Live Paper server loading and GUI interactions are not tested here; Maven build instructions are provided for future development.

## Next checkpoint
13C/follow-up: cooperative challenges, colored tags in TAB/chat and Foreman integration. Guild XP and capacity progression are implemented in 0.2.0; validate the live Paper GUI and activity scheduler first.
