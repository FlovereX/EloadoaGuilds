# EloadoaGuilds 0.1.0
Checkpoint 13A — Guilds foundation

For Eloadoa Paper 1.21.11 / Java 21.

**Download:** [EloadoaGuilds-0.1.0.jar](dist/EloadoaGuilds-0.1.0.jar) (initial compiled version). Install on the Eloadoa backend only, not Velocity or Seven Crowns. No additional plugins or database service required.

## Install
1. Back up Eloadoa and schedule a restart. Stop the Paper server.
2. Put EloadoaGuilds-0.1.0.jar in its plugins/ folder. Do not upload the source ZIP.
3. Start Paper. Look for "EloadoaGuilds enabled: 0 guilds loaded." (or existing count).
4. Verify /plugins and /guild on a regular, non-OP account.
5. If the server already has a plugin claiming /guild or /gc, use /eloadoaguilds:guild or /eloadoaguilds:gc and resolve the conflict before launch.

## Commands
- /guild — dashboard; /guild help — contextual help
- /guild create <name> — a unique 3-24 character name; no cost in this release
- /guild invites — left-click to accept, right-click to decline; or /guild accept <name> and /guild decline <name>
- /guild invite <online player> — leader/officer only
- /guild members, /guild info [name], /guild list, /guild settings
- /gc <message>, /guild chat <message> — private messages to online guild members
- /guild tag <tag|clear>, /guild description <text|clear> — leader only
- /guild promote <member>, /guild demote <member> — leader only
- /guild kick <member> — leader or officer, subject to role hierarchy
- /guild transfer <member> confirm — leader only, old leader becomes officer
- /guild leave confirm — non-leader; leader must transfer or disband
- /guild disband confirm — leader only, permanently disbands the guild

Guild capacity: 10 members by default. Invites expire after 600 seconds, are held in memory, and do not survive a restart.
Guilds are invite-only, with no claim or PvP overrides. Guild tags are visible inside the guild plugin; TAB and public chat integration is a later checkpoint. No XP, levels, currency, rewards or Foreman modifications are included yet.
Guild chat uses a private command, not the global chat channel. It is not automatically governed by other chat mute or filtering plugins; staff can disable sending with the independent permission below. No Discord relay is included.

## Permissions
- eloadoa.guilds.use (default true): guild menus and commands
- eloadoa.guilds.chat (default true): send guild chat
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
plugins/EloadoaGuilds/config.yml: max-members, max-guilds and invite-expiry-seconds.
plugins/EloadoaGuilds/guilds.properties: persistent memberships, roles, names, tags and descriptions. Created on first mutation. Back up this directory while the server is stopped. Do not edit the properties manually while running. The plugin refuses to load invalid data rather than erasing it. Mutations are atomic file replacements on filesystems that support them; write failures reject the change.

## Verify on staging / non-OP accounts
- Regular players can open /guild and create distinct guilds; duplicate names and multiple memberships are denied.
- Invite, accept/decline, verify role hierarchy, and confirm only members receive /gc.
- Try shift-click, drag, number key, double-click in each GUI; no items should enter/leave the GUI.
- Verify guild leader can promote/demote, transfer and kick, but members cannot.
- Staff commands denied to regular players; admin can list and moderate only when authorized.
- Restart, verify memberships/roles/tags persist. Invitations intentionally expire on restart.
- Delete test guilds only with explicit confirmation; do not disband real player guilds.

## Build
Source requires a Java 21 JDK and Maven. Run mvn clean package. The test phase runs the standalone GuildServiceTest harness; artifact at target/EloadoaGuilds-0.1.0.jar. Paper API is a provided dependency, not bundled.
The delivered artifact was compiled against the Paper 1.21.11 API snapshot build 92 with ECJ targeting Java 21 and passed 60 standalone service checks. Live Paper server loading and GUI interactions are not tested here; Maven build instructions are provided for future development.

## Next checkpoint
13B: XP and level-based capacity, anti-farm limits, achievements/challenges, tags in TAB/chat, and Foreman integration.
