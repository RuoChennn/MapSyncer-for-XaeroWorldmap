# MapSyncer for Xaero's World Map

MapSyncer 将服务端已探索或预生成的区块转换为地表和洞穴地图，同步到客户端的 Xaero's World Map。

> **适用场景**：玩家首次进入已开放服务器，或服务器已用 Chunky 预生成地图，需要将地图同步给玩家，减少重复跑图时间成本。

[English](README_EN.md) · [Modrinth 下载](https://modrinth.com/project/AW5A8Q2T) · [更新日志](CHANGELOG.md)

## 快速开始

1. 服务端和需要同步的客户端都安装匹配 MC 版本与加载器的 MapSyncer。Fabric 两端还需 Fabric API。客户端安装对应版本的 Xaero's World Map，专用服务端无需安装 Xaero。
2. 管理员运行 `/mapsyncerserver generate`（Fabric）或 `/mapsyncer generate`（Forge、NeoForge），转换已有区块。用同一前缀执行 `status` 查看进度。
3. 访客运行 `/mapsyncer sync` 同步当前维度，或用 `/mapsyncer sync all` 请求所有允许的维度。服务器默认关闭增量更新，首次同步可手动发起。

## 运行环境

### 构建目标

下表列出 [版本矩阵](gradle/versions.toml) 中的构建目标。1.20.1 和 1.21.1 的 JAR 文件名分别使用 `1.20` 和 `1.21` 后缀。26.4.1 使用对应加载器的 `26.4` 版 JAR。

| MC 版本 | Java | Forge | NeoForge | Fabric |
|---------|:----:|:-----:|:--------:|:------:|
| 1.20.1 | 17 | ✅ | — | ✅ |
| 1.21.1 | 21 | ✅ | ✅ | ✅ |
| 1.21.11 | 21 | ✅ | ✅ | ✅ |
| 26.1 | 25 | — | ✅ | ✅ |
| 26.2 | 25 | — | ✅ | ✅ |
| 26.3 | 25 | — | ✅ | ✅ |
| 26.4 / 26.4.1 | 25 | — | ✅ | ✅ |

### Paper 专用服务端

Paper 插件按服务端版本单独打包，目标为 1.21.1（构建 133）、1.21.11（132）、26.1.2（74）、26.2（135）、26.3（273）。将 `mapsyncer-<模组版本>-paper-<目标>.jar` 放入 `plugins/`。1.21.1 使用完整后缀 `1.21.1`，26.1.2 使用 `26.1`。客户端使用同版本 Minecraft 的 Fabric 版 MapSyncer、Fabric API 和 Xaero's World Map。

- OP 或拥有 `mapsyncer.admin` 的管理员可用 `/mapsyncerpaper generate all` 生成地图，`status` 查看进度，`selftest` 检查缓存，`syncnow` 通知在线客户端。单维度示例为 `/mapsyncerpaper generate minecraft:the_nether --force`。
- `plugins/MapSyncerPaper/config.yml` 默认半径 8 个 region，按 tick 每 6000 tick 检查增量。使用 `/mapsyncerpaper radius 0` 取消范围限制，`/mapsyncerpaper incremental off` 关闭增量。修改 YAML 后执行 `/mapsyncerpaper reloadconfig`。仅需指定 Xaero 世界 ID 时设置非零 `world-id`。
- Windows 使用 `cmd /c scripts\fastbuild\build-target.bat paper`，Linux 使用 `bash scripts/fastbuild/build-paper.sh all`。Windows 目标 `paper` 构建全部插件，`paper-26.1` 仅构建 26.1.2。首次构建需联网下载并解包 Paper，后续可离线构建。

### 单人游戏和局域网

支持独立服务器和内置服务器（单人游戏及局域网共享）。作为本地世界房主时，直接复用 Xaero 实际地图目录及所选多世界地图作为同步数据源，地表与洞穴无需再保存一份 MapSyncer 地图缓存。房主可使用 MapSyncer 生成和配置调整命令，也可使用 Xaero 的“Convert All Regions（转换所有区域）”；房主不能手动或自动同步自己的地图，LAN 访客正常同步房主当前地图。

房主另有独立的本地静默更新功能，默认开启：监听当前地图的数据落盘，合并重复区域事件，避开 Xaero 正在自行绘制的范围；远处新区域自动登记，已加载的远处区域通过 Xaero 原生队列限速重载。默认存档视图读取 MCA，转换地图及自定义地图读取所选 ZIP。客户端配置 `integratedHostSilentUpdates=false` 可完全停用监听和待处理刷新队列；Fabric 的客户端设置界面也提供“房主地图静默更新”开关。该功能不改变访客的定期同步策略，也不主动保存世界或额外生成 ZIP，未落盘的区块需等待游戏正常保存。

可先用 Chunky 等工具预生成区块，再运行生成命令。

## 功能特性

| 特性 | 说明 |
|------|------|
| **增量同步** | CRC32 + 时间戳比对，仅传输有变化的区域；保留客户端更新探索 |
| **流式加载** | 边接收边写入 Xaero 目录。视距内立即刷新，视距外已加载的区域按配置刷新，其余区域由 Xaero 按需加载 |
| **带宽控制** | 可配置单包大小与 KB/s 限速；大包自动分片组装 |
| **断点续传** | 基于客户端哈希缓存，中断后可恢复 |
| **跨地址缓存复用** | 从不同地址连接同一服务器时，尝试匹配并复用已有地图 |
| **视距优先** | 视距内区域优先传输；视距外可限速喂给 Xaero |
| **维度 / 洞穴** | 原版与 Mod 维度；`dimension = layerPlan`（SURFACE / ALL / 显式 Y / 组合） |
| **增量更新** | 可关闭自动更新（DISABLED），或按周期（TICK）、每日定时（SCHEDULED）更新缓存 |
| **自动同步** | 按服务端模式进服或在线自动拉取（可关）；访客可手动同步 |
| **并发转换** | `maxConcurrentRegions`：0=自动（逻辑核−2，上限 16） |
| **配置热重载** | `/mapsyncer reloadconfig`（Fabric 为 `/mapsyncerserver reloadconfig`） |
| **内置服务器** | 直接复用房主 Xaero 地图目录；房主可生成地图、调整配置及启用增量更新，禁止手动和自动自同步 |
| **MapPackager** | 离线将 `server_map_cache` 打成客户端可用 zip |
| **握手保护** | 未安装本模组的客户端不发送自定义包 |

---

## 命令清单

### 客户端命令

| 命令 | 说明 |
|------|------|
| `/mapsyncer` | 显示帮助 |
| `/mapsyncer sync` | 同步当前维度 |
| `/mapsyncer sync <维度>` | 同步指定维度 |
| `/mapsyncer sync all` | 同步所有允许的维度 |
| `/mapsyncer autosync` | 查看客户端自动同步开关状态 |
| `/mapsyncer autosync on\|off` | 开启/关闭客户端自动同步（写入配置文件） |

**维度参数支持**：
- 原版：`overworld`、`the_nether`、`the_end`
- Mod 维度：完整 ID，如 `twilightforest:twilight_forest`

### 服务端命令（需 OP 权限）

> Forge/NeoForge 服务端命令前缀为 `/mapsyncer`，Fabric 为 `/mapsyncerserver`（避免与客户端 `/mapsyncer` 冲突）

| 命令 | 说明 |
|------|------|
| `/mapsyncer generate` | 生成所有维度缓存 |
| `/mapsyncer generate <维度>` | 生成指定维度（增量模式） |
| `/mapsyncer generate <维度> <x> <z>` | 生成单个区域，x 和 z 为 region 坐标 |
| `/mapsyncer generate <维度> --force` | 强制重建指定维度的地图 |
| `/mapsyncer radius [区域数]` | 省略参数查看半径，指定非负整数立即保存。0 解除限制 |
| `/mapsyncer help` | 查看服务端帮助 |
| `/mapsyncer status` | 查看生成进度和缓存统计 |
| `/mapsyncer incremental` | 查看当前增量更新模式 |
| `/mapsyncer incremental off` | 禁用增量更新 |
| `/mapsyncer incremental tick [间隔]` | 启用周期更新（2400–72000 ticks，默认 6000 = 5 分钟） |
| `/mapsyncer incremental scheduled [时] [分]` | 启用定时更新（默认 04:00） |
| `/mapsyncer reloadconfig` | 从磁盘重新加载服务端配置（含维度列表与增量更新模式） |

---

## 配置文档

### 客户端配置

| 配置项 | 默认值 | 范围 | 说明 |
|--------|--------|------|------|
| `hashThreads` | max(1, 逻辑处理器数 ÷ 2) | 1~核心数 | CRC32 哈希计算并行线程数 |
| `mapRegionLoadIntervalTicks` | 1 | -1~100 | 视距外 region 传入 Xaero 的 tick 间隔：-1=一次排空，0=仅视距内，N=每 N tick 加载 1 个 |
| `integratedHostSilentUpdates` | true | — | 单人和 LAN 房主静默刷新地图 |
| `autoSyncEnabled` | true | - | 进服自动同步（TICK/SCHEDULED）；TICK 模式另启在线周期同步；关闭后仍可手动 `/mapsyncer sync` |

Fabric 使用 `config/mapsyncer-client.properties`，可通过 Mod Menu 和 Cloth Config 编辑客户端设置。Forge 和 NeoForge 使用 `config/mapsyncer-client.toml` 的 `[client]` 段。

### 服务端配置

- Fabric 使用 `config/mapsyncer-server.properties`，支持 `defaultScanMode` 和 `default_scan_mode` 等写法。
- Forge 使用 `<存档>/serverconfig/mapsyncer-server.toml`。NeoForge 在 `config/` 中查找加载器生成的 MapSyncer 服务端 TOML，26.3 起使用 `SYNCED` 类型。
- 修改文件后执行对应加载器的 `reloadconfig` 命令。也可直接用 `incremental` 和 `radius` 调整更新策略和同步范围。

**通用设置 `[general]`**

| 配置项 | 默认值 | 范围 | 说明 |
|--------|--------|------|------|
| `enableDebugLogging` | false | - | 启用调试日志 |
| `maxConcurrentRegions` | 0（自动） | 0-16 | 并发转换区域数；0 = `max(1, min(16, 逻辑处理器数 − 2))` |
| `maxSyncPacketSize` | 262144 (256 KiB) | 64 KiB–1 MiB | 单包最大大小 |
| `syncSpeedLimitKBps` | 1024 (1MiB/s) | 0-10240 | 同步速率限制（0=不限） |
| `syncRadiusRegions` | 0 | ≥ 0 | 以请求时玩家所在 region 为中心的方形同步半径 |

每个 region 为 512×512 方块。半径 0 表示不限，1 表示 3×3 个 region。启用限制后，`sync all` 也只同步当前维度范围内的地表和洞穴。调整半径不会删除客户端地图或缩小服务端生成范围。

**增量更新 `[incremental_update]`**

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `incrementalUpdateMode` | DISABLED | DISABLED / TICK / SCHEDULED |
| `incrementalUpdateIntervalTicks` | 6000 | TICK 模式间隔（20 ticks = 1 秒，默认 5 分钟，最小 2 分钟） |
| `scheduledUpdateHour` | 4 | 定时更新小时（0-23） |
| `scheduledUpdateMinute` | 0 | 定时更新分钟（0-59） |

**维度扫描 `[dimension_scan]`**

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `default_scan_mode` | SURFACE | 未配置维度的默认层计划回退（SURFACE=仅地表；CAVE=单层洞穴，见 `default_cave_start`） |
| `default_cave_start` | 63 | `default_scan_mode=CAVE` 时未配置维度的 caveStart Y |

**维度配置**（推荐 `维度 = layerPlan`，Fabric / Forge / NeoForge 均为列表）：

```toml
dimension_configs = [
    "minecraft:overworld = SURFACE",
    "minecraft:the_nether = SURFACE,63",
    "minecraft:the_end = SURFACE"
]
```

**layerPlan**（逗号分隔，可组合）：

| 值 | 说明 |
|----|------|
| `SURFACE` | 仅地表。无顶盖为全列扫描；有顶盖（地狱）为逻辑顶以上（Y≥128） |
| `ALL` | 维度高度范围内全部洞穴层 |
| `63` / `63,127` | 仅指定洞穴层（caveStart Y），不含地表 |
| `SURFACE,63` / `SURFACE,ALL` / `ALL,63` | 组合；`ALL` 与显式 Y 按层号去重 |

- 仅写 `SURFACE` **不会**自动生成洞穴；需洞穴须写 Y 或 `ALL`
- 地狱默认 `SURFACE,63`：逻辑顶以上地表 + 洞穴 Y=63（Xaero 层号 3 → `caves/3/`）
- 兼容：`维度|layerPlan`、旧多字段管道、Fabric 旧键；维度类型信息运行时从 API 获取，不写进配置

**洞穴层号**：`caveStart >> 4`（Y=63 → 层 3 → `caves/3/`）。

---

## 增量更新模式与客户端自动同步

服务端通过 `incrementalUpdateMode` 控制**地图缓存**何时重新扫描 MCA 并生成；客户端在收到 `ServerInstalledPayload` 后，根据同一模式且 **`autoSyncEnabled` 为 true** 时决定是否**自动发起 sync**（与手动 `/mapsyncer sync` 共用同一套 hash/时间戳比对，无需传输的区域会被跳过）。可通过 `/mapsyncer autosync off` 或配置文件关闭客户端自动同步。

### DISABLED（禁用）

| 端 | 行为 |
|----|------|
| **服务端** | 不运行增量扫描处理器 |
| **客户端** | 不自动发起新同步；开启自动同步时仍可续传未完成的任务 |

### TICK（周期模式）

| 端 | 行为 |
|----|------|
| **服务端** | 每 `incrementalUpdateIntervalTicks` tick 扫描一次有变化的 MCA 并更新缓存（默认 **6000 tick = 5 分钟**，最小 **2400 tick = 2 分钟**） |
| **客户端 · 进服** | 若服务端生成时间较新且自动同步冷却已结束，客户端会在检查可复用的地图缓存后发起 `sync all` |
| **客户端 · 在线** | 启动与生成周期一致的计时器，每周期自动 `sync all`；进度与结果仅显示在 **Action Bar**（周期同步文案），不发聊天消息 |
| **客户端 · 手动** | `/mapsyncer sync` 不受冷却限制 |

### SCHEDULED（日程表模式）

| 端 | 行为 |
|----|------|
| **服务端** | 每天在 `scheduledUpdateHour:scheduledUpdateMinute`（默认 **04:00**，服务器**本地时区**）的 1 分钟窗口内执行一次增量扫描；同一天只执行一次 |
| **客户端 · 进服** | 仅比对时间戳：若 `clientMaxTimestamp < serverLastGenerationTimestamp` 则自动 `sync all`；**无冷却**，每次进服只要本地落后就会 sync |
| **客户端 · 在线** | **无**在线周期计时器；服务端更新后需进服触发或手动 sync |
| **客户端 · 手动** | 同 TICK |

### 共用规则

- **断点续传**：开启客户端自动同步后，任意模式下若存在未完成同步（`needsResume`），进服优先自动续传，且启用自动 sync 时不再弹出断点续传聊天提示。
- **比对逻辑**：客户端缺少有效哈希时传输该区域。有有效哈希时，内容一致或客户端时间戳不早于服务端就跳过该区域。
- **状态提示**：进服时显示「自动同步：已关闭 / 每 X 分钟 / 每天」（SCHEDULED 的「每天」指服务端生成 schedule，客户端进服只看时间戳）。

---

## MapPackager 离线打包

按下方构建说明生成并解压 `output/mapsyncer-packager-<版本>.zip`。在解压目录中运行，示例使用当前版本号，请按实际 JAR 文件名和缓存路径调整。

```bash
java -jar mapsyncer-packager-1.0.6.jar -c ./server_map_cache -o map.zip -a play.example.com -w 42
```

`-c` 指定已有缓存目录，`-o` 指定输出 ZIP，两项必填。`-a` 指定服务器地址，省略时使用 `-s` 提供的名称（默认 `Server`）。用 `--help` 查看参数。

World ID 优先使用 `-w` 指定的值。省略 `-w` 时，如果 `-d` 指定的存档中有 `xaeromap.txt`，工具会读取其中的 `id`。文件无法读取或缺少有效的 `id` 时直接使用 0。只有未指定 `-d` 或文件不存在时，工具才会从缓存的 `mw$` 目录检测 World ID，检测失败则使用 0。

工具将地表与洞穴地图打包到 `Multiplayer_<服务器>/<维度>/mw$<World ID>/`，并将生成缓存中的时间戳和哈希转换为 `sync_timestamps.cache`。

## 文件存储

- 专用服在服务端工作目录下使用 `server_map_cache/`。地表 ZIP 位于维度目录，洞穴 ZIP 位于该维度的 `caves/<层号>/`。
- 客户端优先使用 `xaero/world-map/`，兼容旧目录 `XaeroWorldMap/`。多人地图位于 `Multiplayer_<服务器>/` 下，按维度复用已有的 `mw$` 地图目录。LAN 房主直接使用 Xaero 选中的地图，默认存档视图使用 `cm$converted` 分享转换结果。
- 主世界、下界、末地分别对应 `null`、`DIM-1`、`DIM1`。自定义维度按完整 ID 编码，例如 `example:sky/island` 对应 `example$sky%island`。

## 构建

Windows：`cmd /c scripts\fastbuild\build-target.bat fabric-1.21.1`。目标 `all` 构建完整发布矩阵，`packager` 构建离线打包工具。

Linux 或 WSL：`bash scripts/fastbuild/build-all.sh` 或 `bash scripts/fastbuild/build-packager.sh`。

产物收集到 `output/`。

---

## 已知问题

| 问题 | 说明 | 影响 |
|------|------|------|
| 非原版维度洞穴层 | 部分 Mod 维度的多层洞穴配置需自行验证 layerPlan | 仅在使用 ALL/显式 Y 的 Mod 维度时可能需调参 |

---

**许可证**：GPL-3.0

**致谢**：Xaero's World Map & Minimap
