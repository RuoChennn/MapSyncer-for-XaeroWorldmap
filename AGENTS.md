# MapSyncer for Xaero's World Map

MapSyncer 将服务端已生成区块的 MCA 数据转换为 Xaero 地图，按玩家请求同步地表和洞穴地图。单人和 LAN 房主复用本机 Xaero 地图，访客通过网络同步。

用中文说明改动、验证结果和未验证的范围。先确认任务涉及的 MC 版本、加载器和运行端，再选择源码目录和测试实例。

版本适配的详细步骤见 [Agent 适配指南](docs/agent-version-porting.md)。

## 文件结构

以下路径相对仓库根目录。用目标模块的 `build.gradle` 确认它实际编译了哪些共享源码和资源。

```text
.
├── README.md / README_EN.md          中英文使用说明
├── CHANGELOG.md                      版本变更记录
├── docs/                             需要长期维护的专题文档
├── .github/workflows/                CI 和发布流程
├── settings.gradle                   默认构建包含的模块
├── build.gradle / gradle.properties   根构建配置与模组版本
├── gradle/                           versions.toml、LZ4 重定位和 Mod Menu 构建脚本
├── libs/
│   ├── core/                         纯 Java 的 MCA、NBT、哈希和 MapPackager
│   ├── platform-api/                 平台接口、配置模型、网络消息定义
│   ├── common/                       全版本共享的同步逻辑、编解码和语言资源
│   ├── mc-1.20/                      1.20.1 的 MC API 适配
│   ├── mc-1.21/                      以 1.21.1 为基准的 MC API 适配
│   ├── mc-1.21.11/                   1.21.11 独立适配
│   ├── mc-26/                        26.x 共享的 MC API 适配
│   ├── loader-{fabric,neoforge}-26/    26.x 各加载器共享源码
│   └── lz4-relocated/                重定位后的 LZ4 依赖
├── mc-<版本>/<加载器>/                例如 mc-1.21.1/fabric/
│   ├── build.gradle                  目标依赖、源码引用和打包规则
│   └── src/main/
│       ├── java/com/mapsyncer/       1.x 加载器源码，26.x 入口见 libs/loader-*-26
│       └── resources/                加载器元数据
├── scripts/
│   ├── fastbuild/                    版本矩阵、目标创建工具和构建调度
│   └── testing/                      回归运行器、工程布局和发行包检查
├── tests/regression/                 Java 和 Python 回归用例
├── cache/tmp/<任务名>/                本次任务的临时文件
└── output/                           交付用的单文件 JAR
```

### 按任务定位文件

26.x 的入口、配置、网络和平台实现位于 `libs/loader-<加载器>-26`。版本标识、命令参数及 NeoForge 配置类型由版本矩阵与 `gradle/LoaderVersion.java.template` 决定。

Java 包路径相对各模块的 `src/main/java/com/mapsyncer/`，资源路径相对 `src/main/resources/`。

- **启动和事件注册**：从目标加载器的 `MapSyncer.java` 开始。Fabric 的客户端入口另见 `MapSyncerClient.java`。平台接口在 `libs/platform-api` 的 `platform/Platform.java`，对应实现在加载器的 `platform/impl/`。
- **网络协议**：先查 `libs/platform-api` 的 `network/payload/` 消息定义，再查 `libs/common` 同包下的 `*WireCodec.java`，最后核对加载器的 `network/*PayloadAdapters.java` 和 `network/impl/`。
- **配置与命令**：加载器的 `config/ModConfig.java` 和 `client/MapSyncerCommand.java` 负责接入。客户端命令逻辑见版本共享模块的 `client/MapSyncerCommandLogic.java`，服务端缓存命令见 `libs/common` 的 `server/CacheCommandHandler.java`。
- **加载器元数据**：Fabric 查 `fabric.mod.json`，Forge 查 `META-INF/mods.toml`，NeoForge 查 `META-INF/neoforge.mods.toml`。

## 源码与版本

先查 [版本矩阵](gradle/versions.toml)。`glue` 列出实际构建模块，`path` 指向共享源码，`jdk` 和 `jar_suffix` 分别指定 Java 版本和产物后缀。模组版本取自 [gradle.properties](gradle.properties) 的 `mod_version`。

保持 `libs/core/` 独立于游戏和加载器 API。跨版本通用逻辑优先放在 `libs/common/`，MC API 差异放在 `libs/mc-*/`，加载器差异留在对应的 `mc-<版本>/<加载器>/`。新增平台接口时检查各加载器实现，修改版本共享类时查找其他版本的同名实现。

例如，26.1 至 26.4 都引用 `libs/mc-26/`，各自使用独立的 Fabric 和 NeoForge 模块。改共享源码时检查所有引用它的目标。新增目标时更新版本矩阵和加载器元数据，检查 Gradle、cmd 和 bash 入口是否能识别该目标。

需要核对 Xaero 或 MC API 时，按目标实例的版本选取 JAR。可在仓库的 `.reference/tools/` 下查找 `cfr-*.jar`，反编译结果放在 `cache/tmp/<任务名>/`。

## 修改地图同步

| 任务 | 从这些类开始查 | 验证重点 |
| --- | --- | --- |
| 生成与增量转换 | `RegionScanner`、`ConversionOrchestrator`、`XaeroWriter` | 同步等待转换时仍有进度反馈，增量写入与同步读取不会竞争同一文件。 |
| 范围与维度 | `SyncRadiusPolicy`、`DimensionPathMapping` | 使用完整维度 ID，检查不同命名空间的同名维度、嵌套路径和负坐标。 |
| 请求与传输 | `ServerSyncHandlerLogic`、`ServerSyncSession`、`SyncRequestWireCodec`、`SyncResponseWireCodec` | 改字段时同时检查收发两端和加载器适配。验证超时重试、重复分包、断线重连。 |
| 接收与落盘 | `ClientSyncSession`、`RegionPartAssembler`、`ClientSyncWriteQueue` | 文件写入失败后仍可重试，旧会话的数据不会写入新连接的地图。 |
| 单人和 LAN | `XaeroPathResolver`、`ClientMapTargets`、`IntegratedHostMapUpdates` | 房主可生成地图，禁止向自己同步。访客只接收房主当前选中的地图，切换存档后目录正确。 |

- 同步半径按请求时玩家所在的 region 计算。每个 region 为 512×512 方块，半径 0 表示不限，1 表示 3×3。启用限制后，`sync all` 也受当前维度和范围约束。地表和洞穴共用边界，保留客户端已有地图和服务端生成范围。
- 专用服务端启动时避免加载客户端类。LAN 的客户端和内置服共用 JVM，检查两端注册是否互相覆盖。
- 修改玩家可见消息时，同步检查 `libs/common/src/main/resources/assets/mapsyncer/lang/` 下的 `zh_cn.json` 和 `en_us.json`。

## 构建与回归

从仓库根目录运行 [fastbuild](scripts/fastbuild/)。Windows 用 cmd 调用 `build-target.bat`，Linux 或 WSL 用 bash 运行对应脚本。缺少目标时补齐 cmd 和 bash 入口，构建失败时修复原入口。

| 用途 | Windows | Linux / WSL |
| --- | --- | --- |
| 单目标示例 | `cmd /c scripts\fastbuild\build-target.bat fabric-1.21.1` | `bash scripts/fastbuild/build-target.sh fabric-1.21.1` |
| 26.4 双加载器 | `cmd /c scripts\fastbuild\build-target.bat fabric-26.4` 和 `cmd /c scripts\fastbuild\build-target.bat neoforge-26.4` | `bash scripts/fastbuild/build-26.4.sh` |
| 全量构建 | `cmd /c scripts\fastbuild\build-target.bat all` | `bash scripts/fastbuild/build-all.sh` |
| 回归测试 | `cmd /c scripts\fastbuild\build-target.bat regression` | `bash scripts/fastbuild/build-regression.sh` |

- fastbuild 按工具链分组，通过 Gradle 项目属性选择本次目标。同一工作区串行运行构建。两套入口均遇错即停，并保留 `output/` 中旧包。结束后按本次日志逐项核对产物。
- 常规构建会跳过测试。运行回归前先构建 Fabric 1.21.1，确认当前版本的 `output/mapsyncer-<模组版本>-fabric-1.21.jar` 已生成。
- 用 Python 3.11+ 执行检查。改版本或模块布局后运行 `python scripts/testing/verify-project-layout.py`。全量构建后运行 `python scripts/testing/verify-release-jars.py`，仅核验 26.4 两个加载器的产物时加 `--minecraft 26.4`。

## 游戏内验证与交付

- 按加载器和 MC 版本选择固定测试实例。服务端以启动脚本使用的工作目录为根目录，客户端以启动器配置的游戏目录为根目录。PCL 启用版本隔离时通常使用 `.minecraft/versions/<实例名>/`，未启用时使用 `.minecraft/`。
- 相对各自的实例根目录，在 `mods/` 查找模组 JAR，在 `config/` 查找配置，从 `logs/latest.log` 读取本次运行日志。
- 固定实例可直接用于游戏测试，只写测试所需的模组、配置和日志。其他临时文件放 `cache/tmp/<任务名>/`，只清理对应子目录。向其他仓库外路径写入前先征得同意。
- 测试同步时，核对两端本次连接的日志、客户端实际落盘目录和 Xaero 地图显示。涉及 LAN 时分别记录房主和访客的结果。
- 每个目标交付 `output/` 中可独立加载的单文件 JAR。核对共享类、重定位后的 LZ4 和中英文资源均已打包，排除 `slim`、`sources`、`javadoc` 产物。
- 交付时列出本次实际构建的目标、JAR 路径、回归结果和游戏内验证范围。

## 文档规范

- `README.md` 和 `README_EN.md` 介绍当前版本的安装、使用和构建方法。支持范围、依赖、命令、配置或用户可见行为变化时，同步更新中英文说明，并对照版本矩阵和源码核实示例与默认值。
- 版本变更按版本归入 [CHANGELOG.md](CHANGELOG.md)。两份 README 顶部保留更新日志链接，不重复收录版本记录。
- `docs/` 用于长期维护的专题说明。仓库内链接使用相对路径，示例以仓库、游戏实例或存档目录为起点。移动或删除文档时检查引用。
- 测试日志和单次回归报告无需提交到仓库。需要临时整理时使用 `cache/tmp/<任务名>/`。PR 正文按模板概述验证结果，详细日志、截图或测试矩阵可附在对应 PR 的评论中，分享前隐去敏感信息。

## Pull Request

- 所有 PR 创建时必须选择 **Draft（草稿）**。使用 GitHub CLI 时执行 `gh pr create --draft`。
- 修复 Bug 的 PR 必须在创建草稿时关联对应的 Issue。先查找已有报告，若没有，先建立配套 Issue。可在 PR 正文填写 `Fixes #123`（替换为实际编号），或通过侧栏的 **Development** 关联。
- 按 PR 模板说明改动和影响范围，填写实测状态。已实测时列出环境、场景和结果，未实测时说明原因。
- 在草稿中持续更新进度。只有本次 PR 范围内的全部功能和修复都已完成，才可切换为 **Ready for review（可评审）**。
