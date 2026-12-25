# OSS Link

Helpers around [OSS Phone](https://github.com/ltxq/OSS-Phone), the smartphone mod for Minecraft. **Early version.**

## Server

With OSS Link on a server, the phones of its players reach each other **through the server** instead of peer to peer:

- messages, pictures and voice messages in chats
- adding friends, Air's list of who is close by, and the phone others see in your hand
- games with friends

Players need not see each other's IP address for these, and no outside signaling server is needed. The phones encrypt
messages, pictures and games for each other: the server hands them on and can't read them (Air's short notes are only
signed; see [PROTOCOL.md](PROTOCOL.md)).

**Not yet through the server:** the voice and picture of calls, and files sent with Air. They still go peer to peer.
So does everything between players who are not on the same server, or on a server without OSS Link.

### Two files

| File | For | Versions |
|---|---|---|
| `OSSLink-<version>-plugin.jar` → `plugins/` | Spigot, Paper | made for 1.8 and newer |
| `OSSLink-<version>-fabric.jar` → `mods/` | Fabric servers (with Fabric API), or your own game when you open your world to friends | made for 1.16.5 and newer |

Players need an OSS Phone that knows OSS Link, and the game version OSS Phone runs on. **No released OSS Phone knows it
yet** (0.7.4 doesn't); the one on its [`beta` branch](https://github.com/ltxq/OSS-Phone/tree/beta) (0.7.5) does.

Settings: how much each player may send, 256 KB a second unless changed (`plugins/OSSLink/config.yml` or
`config/osslink.properties`). The plugin has the permission `osslink.use`, which everybody has unless you take it away.
Vanished players are not found.

### Is it working?

`/osslink`, in the console or in the game, says so:

    OSS Link 0.1.0: working (running for 2 h 5 min)
    Phones: 4 connected. 6 of 12 players have a phone that knows OSS Link
      not connected: 1 without the permission osslink.use
      not connected: 1 asleep until it is needed, or switched off
    Can be used now: yes, by 4 phones
    Passed on: 230 messages, 1200 KB, the last one 5 s ago. Dropped for sending too much: 0
    Errors: 0

It is for operators (plugin: permission `osslink.status`); in a world opened to friends everybody may use it. It shows
numbers only, no names and nothing of what is written. A phone too old for OSS Link can't be told from none.

### What was tested

- **Two games of Minecraft 26.3**, one of them open to others with OSS Link, and no signaling server at all: finding each
  other in Air, becoming friends, messages, a picture, six shots of pool with the same table on both phones, tennis, and
  leaving. All of it went through the game's server.
- The mod starts on Fabric servers 1.20.1, 1.21.11, 26.2 and 26.3 and picks the right part (up to the question about
  Minecraft's licence; no world was opened there).
- `/osslink`: in those two games (one phone, two, one again), and on the server files of 1.20.1 and 1.21.11 without a world.
- The relay alone, with lost, changed, repeated and nonsense messages, and with a server that puts itself in between.

**Not tested:** the plugin on a real Spigot or Paper server, every other version in the table, and more than two players.
A message waits for the server's next tick, so a fast game like tennis answers up to about a twentieth of a second later
on each way than over a good direct link.

## Remote

Planned: an app for a real phone that shows and controls the phone in the game. Nothing is here yet.

## Building

`sh build.sh` makes the plugin with nothing but a JDK (21 or newer) and tests the relay. `sh build.sh all` makes the mod
too; its Gradle fetches Minecraft and Fabric, and needs JDK 25. `server/plugin/api` and `server/mod/mc1_16/api` hold the
few classes of Bukkit, Minecraft and Fabric that are used, without content: for compiling only, never in the files.

## Licence

[MPL-2.0](LICENSE), as OSS Phone.
