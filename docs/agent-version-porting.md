# MapSyncer 多版本适配指南

供接手 Minecraft 新版适配、旧版修复及发布验证的 Agent 使用。先阅读 [AGENTS.md](../AGENTS.md)，在仓库根目录工作。先记录目标 MC、加载器、客户端或服务端、Xaero 版本和现有工作区改动。保留其他任务的改动和旧包。

## 1. 确定改动位置

| 情况 | 优先位置 | 验证范围 |
| --- | --- | --- |
| MCA、NBT、存档字段、哈希变化 | `libs/core`，保持 Java 17 和无游戏依赖 | 新旧区块样本、离线打包、全部目标 |
| 转换调度、同步、收包、客户端命令 | `libs/common`，包括 ConversionOrchestrator、MapPacketHandler、MapSyncerCommandLogic | Java 17 兼容，全部目标编译和回归 |
| 消息字段或平台能力 | `libs/platform-api`、common 编解码、各加载器实现 | 旧包缺字段、新旧两端、LAN 共用 JVM |
| MC 符号变化 | 对应 `libs/mc-*` 的适配类 | 该源码目录的全部消费者 |
| 26.x 加载器入口、配置、平台、事件及网络 | `libs/loader-fabric-26` 或 `libs/loader-neoforge-26` | 该加载器全部 26.x |
| 26.x 编译期符号变化 | 矩阵、[适配模板](../gradle/LoaderVersion.java.template) 与 [生成任务](../gradle/target.gradle) | 涉及的每个 API 组合 |
| 独立发行目标 | `mc-<anchor>/<loader>` 的构建脚本与元数据，1.x 还有加载器源码 | 精确目标和相邻兼容版本 |

先对照目标 JAR 或源码验证签名。反编译工具可在 `.tool/` 或 `.reference/tools/` 找到。输出放在 `cache/tmp/<任务名>/`。不要按版本号猜测注册方式。例子包括 26.3 的 NeoForge 配置类型从 SERVER 变为 SYNCED，26.4 的命令参数使用 Minecraft IntegerArgument。两处都要检查注册和消费端。

修复旧版时，在同一主干内优先修复共享模块。若旧版的单个符号不同，参照各组 DimensionApiHelper 处理解析和读取，保留完整命名空间。避免复制整份转换或同步流程。新旧实现无法共同编译时，再拆分兼容组。共享客户端代码不得从专服启动路径直接加载。

## 2. 读懂矩阵和构建

[versions.toml](../gradle/versions.toml) 管理 MC 和加载器依赖。[gradle.properties](../gradle.properties) 的 `mod_version` 属于 MapSyncer。不要因为适配 MC 就自动修改模组版本。

- `anchor` 决定项目目录、目标选择器和校验参数。`minecraft` 是 MC 编译基准，NeoForge 和 Forge 的实际游戏依赖还取决于所选开发包。以 26.4 为例，Fabric 编译基准为 26.4.1，目标仍是 fabric-26.4。
- `includes` 和 `excludes` 表示计划支持范围。检查 Fabric 的字符串或数组、Forge/NeoForge 的 Maven 区间。Fabric 1.21 的两个区间必须保留空隙。不能仅凭编译成功扩大范围。
- `glue` 写全实际项目。`jar_suffix` 用于产物名，1.20.1 和 1.21.1 对应 1.20 和 1.21。`jdk` 是目标 Java 版本，不等同于 Gradle 启动 JDK。
- `path` 选择 MC 源码，`loader_group` 可选。后者为 26 时会加入 `libs/loader-<loader>-26`。源码由 [target.gradle](../gradle/target.gradle) 组合，同一目标不能出现两个相同类。
- `fabric_profile` 隔离不同 Loom 版本。`forge_profile` 对应 Gradle 8.9 的 Java 17 或 21 启动环境。NeoForge 默认使用 neoforge 组。新工具链不兼容时，明确新增 profile，并核对 [build.py](../scripts/fastbuild/build.py) 的启动器选择。
- 检查 Fabric Loader、Fabric API、Cloth Config、NeoForge、FML 和 Forge 版本。26.x 的 `fml_compile_only` 用于控制 FML 依赖作用域。插件仍由目标 build.gradle 声明，26.x 公共构建逻辑见 [Fabric](../gradle/fabric-26.gradle) 和 [NeoForge](../gradle/neoforge-26.gradle)。

安装 Python 3.11+ 和 JDK 17、21、25。Windows 可通过 `JAVA_HOME_17_X64`、`JAVA_HOME_21_X64`、`JAVA_HOME_25_X64` 指定路径。Forge 需要仓库下的 `gradle-8.9/bin/gradle[.bat]`。脚本通过 `-PmapsyncerTargets` 选择项目，按 profile 隔离 Gradle 项目缓存和共享库输出。根 settings 的默认项目列表只用于兼容的 IDE 导入。构建时不替换根文件。

### 26.x 编译期差异

| 基准 | integer_argument | neo_config_type |
| --- | --- | --- |
| 26.1、26.2 | brigadier | SERVER |
| 26.3 | brigadier | SYNCED |
| 26.4 | minecraft | SYNCED |

核对真实依赖后填写两个字段。Fabric 不引入 FML 类。NeoForge 配置注册与事件判断共用同一常量。每次构建时，Gradle 在目标的 `build/generated/sources/loaderVersion/com/mapsyncer/LoaderVersion.java` 生成版本常量、命令注册调用和适用的配置类型。修改矩阵或模板即可，生成文件无需提交。新增符号组合时同步更新 matrix.py 的合法值、模板参数、[矩阵测试](../tests/regression/test_build_matrix.py) 和 [发行检查](../scripts/testing/verify-release-jars.py)。

## 3. 新增兼容版本

1. 仅补丁版本变化且原有发行包可用时，核对兼容范围和真实运行结果，按需更新原行的 `minecraft`、依赖与 `includes`。先判断是否确实需要新 JAR。
2. 需要新目标时，按相近组合新增独立矩阵行。更新上条记录的排除范围、协议说明、依赖、目标目录、后缀和各加载器区间。不要覆盖既有 anchor。
3. 已有共享加载器组时，可以运行以下示例。26.99 仅作示意，先在矩阵中声明真实版本。

```text
python scripts/fastbuild/scaffold.py 26.99 --from 26.4
python scripts/fastbuild/scaffold.py 26.99 --from 26.4 --write
```

第一条只列计划。第二条只创建不存在的目标，复制指定基准的 build.gradle 和 src/main/resources。平台版本来自新行的 anchor。工具拒绝覆盖、跨 JDK、跨 profile 或跨共享源码组。它不检查游戏 API。逐项核对共享的 MapSyncer、ModConfig、Platform、配置事件、注册命令、加载器元数据和 pack.mcmeta。不要复制 Java 目录、build、run、缓存或测试存档。

4. 不能复用已有兼容组时，手动建立最小差异源码与目标目录，更新矩阵。保持两套 fastbuild 入口可用。通常无需手工维护单目标脚本或 CI 列表。安装与使用变化同步维护两份 README，变更记录写入 CHANGELOG。

## 4. 构建与回归

```text
python scripts/testing/verify-project-layout.py
python -B tests/regression/test_build_matrix.py
python scripts/testing/core-regressions.py
cmd /c scripts\fastbuild\build-target.bat 26.4
python scripts/testing/verify-release-jars.py --minecraft 26.4
cmd /c scripts\fastbuild\build-target.bat fabric-1.21.1
cmd /c scripts\fastbuild\build-target.bat regression
cmd /c scripts\fastbuild\build-target.bat all
python scripts/testing/verify-release-jars.py
```

Linux / WSL 使用 `bash scripts/fastbuild/build-target.sh <目标>` 和 Python 3.11+。可选目标包括单个加载器版本、anchor、加载器、profile 和 all。首次缺依赖时联网构建，缓存齐全后可加 `-Offline` 或 Bash 的 `--offline`。同一工作区串行运行。单目标可用 `--targets fabric-26.4` 校验。仅在干净的输出目录使用 `--strict-output`，避免删除其他任务的产物。

PR 根据路径选择构建目标。可将变更路径逐行输入 `python scripts/fastbuild/matrix.py --affected`。仅文档修改允许跳过编译。共享逻辑、未知路径和构建基础设施默认全量。主干、标签发布前核对全部 JAR，不能把目录中已有旧包当作本次成功的依据。

## 5. 实例验收与交付

- 专服启动确认无客户端类加载错误。分别验证地表、洞穴、全量和增量，检查等待进度、半径边界、负坐标、嵌套路径、不同命名空间的同名维度。
- 多人客户端检查重复分包、请求超时重试、写盘失败恢复和切服后旧回调。serverName 默认空，只有同一服务器多个地址才配置相同值，核对旧地图和其他服务器目录没有被覆盖。
- 单人和 LAN 分开记录。房主可生成且不自同步，访客获得房主当前选择的地图。切换存档后核实目录和地图显示。
- 对照两端本次日志、实际落盘及 Xaero 展示。交付说明目标、JDK、测试实例、构建命令、产物路径、失败原因及未测范围。单次报告和测试日志写入 `cache/tmp/`。未经授权不推送或发布。
