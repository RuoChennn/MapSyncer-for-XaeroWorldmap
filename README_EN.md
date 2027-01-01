# MapSyncer for Xaero's World Map

A multi-platform Minecraft mod that converts server-side explored / pre-generated MCA regions into Xaero's World Map format and syncs them to clients (network or offline pack).

> **Use case**: Players joining an established server, or servers using Chunky for pre-generation — sync the map and cut redundant exploration.

[简体中文](README.md) · [Download on Modrinth](https://modrinth.com/project/AW5A8Q2T) · [Changelog](CHANGELOG.md)

## Quick start

1. Install MapSyncer on the server and on clients that need to sync. Match the Minecraft version and loader. Fabric requires Fabric API on both sides. Install a compatible Xaero's World Map on clients. Dedicated servers can run without Xaero.
2. As an administrator, run `/mapsyncerserver generate` on Fabric or `/mapsyncer generate` on Forge and NeoForge to convert existing chunks. Use the same prefix with `status` to check progress.
3. As a guest, run `/mapsyncer sync` for the current dimension or `/mapsyncer sync all` for all permitted dimensions. Incremental updates are disabled by default.

## Build targets

These are the targets in the [version matrix](gradle/versions.toml). JAR filenames use `1.20` for 1.20.1 and `1.21` for 1.21.1. For 26.4.1, use the `26.4` JAR for your loader.

| MC Version | Java | Forge | NeoForge | Fabric |
|------------|:----:|:-----:|:--------:|:------:|
| 1.20.1 | 17 | ✅ | — | ✅ |
| 1.21.1 | 21 | ✅ | ✅ | ✅ |
| 1.21.11 | 21 | ✅ | ✅ | ✅ |
| 26.1 | 25 | — | ✅ | ✅ |
| 26.2 | 25 | — | ✅ | ✅ |
| 26.3 | 25 | — | ✅ | ✅ |
| 26.4 / 26.4.1 | 25 | — | ✅ | ✅ |

### Paper dedicated servers

The plugin targets Paper 1.21.1 (build 133), 1.21.11 (132), 26.1.2 (74), 26.2 (135) and 26.3 (273). Put `mapsyncer-<mod version>-paper-<target>.jar` in `plugins/`. The suffix is `1.21.1` for 1.21.1 and `26.1` for 26.1.2. Clients use Fabric MapSyncer, Fabric API and Xaero's World Map for the same Minecraft version.

- Operators and users with `mapsyncer.admin` can run `/mapsyncerpaper generate all`, check progress with `status`, inspect the cache with `selftest` or notify online clients with `syncnow`. To rebuild one dimension, use `/mapsyncerpaper generate minecraft:the_nether --force`.
- Paper defaults in `plugins/MapSyncerPaper/config.yml` are an 8-region radius and incremental checks every 6000 ticks. Use `/mapsyncerpaper radius 0` for unlimited range and `/mapsyncerpaper incremental off` to disable updates. Run `/mapsyncerpaper reloadconfig` after editing YAML. Set a nonzero `world-id` only to override the Xaero world ID.
- Run `cmd /c scripts\fastbuild\build-target.bat paper` on Windows or `bash scripts/fastbuild/build-paper.sh all` on Linux. Use Windows target `paper` for all plugins or `paper-26.1` for 26.1.2. The first build downloads and unpacks Paper. Subsequent builds can run offline.

### Single-player and LAN

Integrated servers reuse the host's Xaero map without a duplicate cache. Hosts can use MapSyncer generation and configuration commands or Xaero Convert All Regions. Manual and automatic host self-sync remain blocked. LAN guests can sync the host's current map.

Hosts also have independent local silent map updates, enabled by default. Saved-file events are coalesced, regions within Xaero's writing range are left alone, and distant regions are discovered or reloaded through Xaero's native queue. The default view reads MCA files; converted and custom maps read their selected ZIPs. Set the client option `integratedHostSilentUpdates=false` to stop the watcher and clear its pending queue, or use the Fabric client settings toggle. Guest periodic sync is unaffected. This feature does not force world saves or generate extra ZIPs; unsaved chunks wait for Minecraft's normal save cycle.

You can pre-generate chunks with tools such as Chunky before running the generation command.

## Features

| Feature | Description |
|---------|-------------|
| **Incremental sync** | CRC32 + timestamp; keeps newer client exploration |
| **Streaming load** | Write to Xaero as data arrives. Regions within view distance refresh immediately. Loaded regions outside view distance refresh according to client settings. Xaero loads the rest on demand. |
| **Bandwidth control** | Configurable packet size & KB/s limit; auto fragment large payloads |
| **Resumable sync** | Client hash cache; resume after disconnect |
| **Map reuse** | When connecting to the same server through another address, the client looks for existing maps to reuse. |
| **View-distance priority** | In-view first; out-of-view drain rate configurable |
| **Dimensions / caves** | Vanilla + mod dims; `dimension = layerPlan` (SURFACE / ALL / Y / combos) |
| **Incremental update** | Server DISABLED / TICK / SCHEDULED cache refresh |
| **Auto sync** | Join / online pull by server mode (toggleable); guests can sync manually |
| **Concurrent conversion** | `maxConcurrentRegions`: **0 = auto** (`logical CPUs − 2`, capped at 16) |
| **Config reload** | `/mapsyncer reloadconfig` (Fabric: `/mapsyncerserver reloadconfig`) |
| **Integrated server** | Hosts can generate maps, configure settings and enable incremental updates. Manual and automatic host self-sync are blocked. Guests sync the host's current map. |
| **MapPackager** | Offline zip from `server_map_cache` |
| **Handshake guard** | No custom packets to clients without this mod |

---

## Commands

### Client (`/mapsyncer`)

| Command | Description |
|---------|-------------|
| `/mapsyncer` | Help |
| `/mapsyncer sync` | Sync current dimension |
| `/mapsyncer sync <dim>` | Sync one dimension |
| `/mapsyncer sync all` | Sync all permitted dimensions |
| `/mapsyncer autosync` | Show auto-sync toggle |
| `/mapsyncer autosync on\|off` | Enable/disable auto-sync (saved to config) |

**Dimensions**: `overworld`, `the_nether`, `the_end`, or mod IDs such as `twilightforest:twilight_forest`

### Server commands (administrator)

> Forge/NeoForge: `/mapsyncer` · Fabric: `/mapsyncerserver`

| Command | Description |
|---------|-------------|
| `generate` / `generate <dim>` / `generate <dim> <x> <z>` | All dimensions / one dimension / one region (region coordinates) |
| `generate <dim> --force` | Rebuild the specified dimension |
| `radius [regions]` | Show the current radius or save a nonnegative radius. Use 0 to remove the limit. |
| `status` | Progress + cache stats |
| `incremental off` | Disable incremental updates |
| `incremental` | Show current incremental update mode |
| `incremental tick [interval]` | Periodic (2400–72000 ticks, default 6000 = 5 min) |
| `incremental scheduled [h] [m]` | Daily schedule (default 04:00, server local TZ) |
| `reloadconfig` | Reload server config from disk |
| `help` | Server help |

---

## Configuration

### Client

| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `hashThreads` | max(1, CPUs ÷ 2) | 1–cores | Parallel CRC32 scan threads |
| `mapRegionLoadIntervalTicks` | 1 | -1–100 | Out-of-view drain into Xaero: -1=all at once, 0=view only, N=one every N ticks |
| `integratedHostSilentUpdates` | true | — | Silently refresh the local host map in single-player and LAN worlds |
| `autoSyncEnabled` | true | — | Join auto-sync (TICK/SCHEDULED); TICK also online periodic; guests can sync manually |

Fabric uses `config/mapsyncer-client.properties`. Mod Menu and Cloth Config provide the client settings screen. Forge and NeoForge use the `[client]` section in `config/mapsyncer-client.toml`.

### Server

- Fabric uses `config/mapsyncer-server.properties` and accepts keys such as `defaultScanMode` and `default_scan_mode`.
- Forge uses `<world>/serverconfig/mapsyncer-server.toml`. On NeoForge, look in `config/` for the generated MapSyncer server TOML. Targets from 26.3 use the `SYNCED` config type.
- Run the server's `reloadconfig` command after editing the file. Use `incremental` and `radius` to change the update policy and sync range in game.

**General**

| Option | Default | Range | Description |
|--------|---------|-------|-------------|
| `enableDebugLogging` | false | — | Generation debug logs |
| `maxConcurrentRegions` | **0 (auto)** | 0–16 | Concurrent conversions; 0 = `max(1, min(16, logical CPUs − 2))` |
| `maxSyncPacketSize` | 262144 (256 KiB) | 64 KiB–1 MiB | Max sync packet bytes |
| `syncSpeedLimitKBps` | 1024 (1MiB/s) | 0–10240 | Rate limit (0 = unlimited) |
| `syncRadiusRegions` | 0 | ≥ 0 | Square radius centered on the player's region at request time |

Each region covers 512×512 blocks. A radius of 0 is unlimited. A radius of 1 covers 3×3 regions. With a positive radius, even `sync all` only downloads surface and cave maps in range in the current dimension. Existing client maps and the server generation area are unaffected.

**Incremental update**

| Option | Default | Description |
|--------|---------|-------------|
| `incrementalUpdateMode` | DISABLED | DISABLED / TICK / SCHEDULED |
| `incrementalUpdateIntervalTicks` | 6000 | TICK interval (min 2400 = 2 min) |
| `scheduledUpdateHour` / `scheduledUpdateMinute` | 4 / 0 | Daily schedule |

**Dimension scan**

| Option | Default | Description |
|--------|---------|-------------|
| `default_scan_mode` | SURFACE | Fallback for dims not in the list (SURFACE / CAVE) |
| `default_cave_start` | 63 | Cave start Y when fallback is CAVE |
| `dimension_configs` | Three vanilla presets | One string per dimension |

**Preferred entry format** (list style on all loaders):

```toml
dimension_configs = [
    "minecraft:overworld = SURFACE",
    "minecraft:the_nether = SURFACE,63",
    "minecraft:the_end = SURFACE"
]
```

| layerPlan | Description |
|-----------|-------------|
| `SURFACE` | Surface only; ceiling dims scan above logical top (Nether Y≥128) |
| `ALL` | All cave layers in height range |
| `63` / `63,127` | Explicit cave layers only |
| `SURFACE,63` / … | Combinations; layer index = `caveStart >> 4` → `caves/<n>/` |

Compatible: `dimension|layerPlan`, legacy multi-field pipes, Fabric legacy keys. Dimension type info comes from the server API at runtime (not stored in config).

---

## Incremental Update & Client Auto-Sync

Server mode controls **when MCA is rescanned** into the cache. With `autoSyncEnabled=true`, the client may **auto-sync** using the same hash/timestamp rules as manual sync.

| Mode | Server | Client (autosync on) |
|------|--------|----------------------|
| **DISABLED** | No incremental scan | No new automatic sync. Interrupted transfers can resume. |
| **TICK** | Scan every N ticks | Join: timestamp + cooldown; **online** periodic sync (Action Bar) |
| **SCHEDULED** | Once daily in a 1-minute window | Join: timestamp only (no cooldown); no online timer |

With auto-sync enabled, unfinished sync (`needsResume`) is preferred on join; skip auto join sync if server has no generation timestamp or client is already up to date.

---

## MapPackager

Build the packager as described below and extract `output/mapsyncer-packager-<version>.zip`. Run this example from the extracted directory, adjusting the JAR name and cache path as needed.

```bash
java -jar mapsyncer-packager-1.0.6.jar -c ./server_map_cache -o map.zip -a play.example.com -w 42
```

Both `-c` (existing cache) and `-o` (output ZIP) are required. Supply the server address with `-a` or a folder name with `-s` (default `Server`). Use `--help` for all options.

An explicit `-w` sets the World ID. Otherwise, if the world supplied with `-d` contains `xaeromap.txt`, the tool reads its `id` and uses 0 if the file is unreadable or lacks a valid `id`. The tool checks cached `mw$` directories only when you omit `-d` or the file is absent. If detection fails, it uses 0.

The tool packages surface and cave maps under `Multiplayer_<server>/<dimension>/mw$<worldId>/` and converts generation timestamps and hashes into `sync_timestamps.cache`.

## Storage and dimensions

- Dedicated servers use `server_map_cache/` under the server working directory. Surface ZIPs live in each dimension directory, with caves under `caves/<layer>/` inside it.
- Clients prefer `xaero/world-map/` and fall back to `XaeroWorldMap/`. Multiplayer maps reuse existing `mw$` directories per dimension under `Multiplayer_<server>/`. LAN hosts share the selected Xaero map, using `cm$converted` for conversions in the default world view.
- The Overworld, Nether and End use `null`, `DIM-1` and `DIM1`. Custom dimension IDs are encoded, so `example:sky/island` becomes `example$sky%island`.

## Build

On Windows, run `cmd /c scripts\fastbuild\build-target.bat fabric-1.21.1`. Use target `all` for the full release matrix or `packager` for the offline packager.

On Linux or WSL, run `bash scripts/fastbuild/build-all.sh` or `bash scripts/fastbuild/build-packager.sh`.

Find the collected artifacts in `output/`.

---

## Known Issues

| Issue | Notes |
|-------|--------|
| Mod-dimension cave layers | Some mods may need manual layerPlan tuning for ALL / explicit Y |

---

**License**: GPL-3.0

**Acknowledgements**: Xaero's World Map & Minimap
