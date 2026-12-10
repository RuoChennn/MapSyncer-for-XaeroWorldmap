# MapSyncer 分版本构建指南

## 项目结构（G1–G4）

```
libs/common/          # 全版本业务逻辑
libs/mc-1.20/         # G1 锚点（编译目标 1.20.1）
libs/mc-1.21/         # G2 锚点（编译目标 1.21.1）
libs/mc-1.21.11/      # G3 锚点
libs/mc-26/           # G4 锚点（编译目标 26.1）
mc-{精确版本}/{fabric|forge|neoforge}/   # Loader 胶水层
```

完整 includes / excludes 见 [gradle/versions.toml](../../gradle/versions.toml)。

## 当前胶水模块

| 锚点组 | 编译 MC | Fabric | Forge | NeoForge | JAR 后缀示例 |
|--------|---------|--------|-------|----------|--------------|
| G1 | 1.20.1 | `mc-1.20.1/fabric` | `mc-1.20.1/forge` | — | `1.0.4-fabric-1.20` |
| G2 | 1.21.1 | `mc-1.21.1/fabric` | `mc-1.21.1/forge` | `mc-1.21.1/neoforge` | `1.0.4-fabric-1.21` |
| G3 | 1.21.11 | `mc-1.21.11/fabric` | `mc-1.21.11/forge` | `mc-1.21.11/neoforge` | `1.0.4-fabric-1.21.11` |
| G4 | 26.1 | `mc-26.1/fabric` | — | `mc-26.1/neoforge` | `1.0.4-fabric-26.1` |
| G4′ | 26.2 | `mc-26.2/fabric` | — | `mc-26.2/neoforge` | `1.0.4-fabric-26.2` |
| G4″ | 26.3 | `mc-26.3/fabric` | — | `mc-26.3/neoforge` | `1.0.4-fabric-26.3` |
| G4‴ | 26.4 | `mc-26.4/fabric` | — | `mc-26.4/neoforge` | `1.0.4-fabric-26.4` |

元数据 MC 范围按锚点组放宽（如 G2 `>=1.21 <1.22`），二进制仍按上表锚点编译。

## 隔离 settings（Loom / ForgeGradle 冲突）

| 场景 | settings 文件 | Gradle |
|------|---------------|--------|
| 默认（Fabric 1.20/1.21 + NeoForge） | `settings.gradle` | 9.4（wrapper） |
| Forge 全版本 | `scripts/fastbuild/settings-forge.gradle` | **8.9**（`gradle-8.9/`，ForgeGradle 不支持 Gradle 9） |
| Fabric 1.21.11 | `scripts/fastbuild/settings-12111.gradle` | 9.4 |
| MC 26.x（Fabric + NeoForge） | `scripts/fastbuild/settings-26.gradle` | 9.4 |

## 产物收集

Windows 脚本通过 `copy-release-jars.bat` 收集 JAR，Linux/WSL 由 `build-all.sh` 用原生 `cp` 收集；两者都会**自动排除** `-slim.jar`、`-sources.jar`、`-javadoc.jar`。

根项目 `./gradlew collectJars` 仅收集**当前 settings 已 include** 的模块产物（不含 Forge / 隔离 Fabric）。

## 使用构建脚本

### 首次环境准备（一键部署依赖）

安装 JDK 17/21/25、下载 Gradle 8.9、引导 Wrapper，并预拉取 Maven / MC 工件：

```batch
cmd /c scripts\setup-deps.bat          # 完整部署（含 Maven 预拉取，耗时较长）
cmd /c scripts\setup-deps.bat -Quick   # 仅 JDK 检测 + Gradle 8.9 + Wrapper
```

也可双击 `scripts\setup-deps.bat`；Windows 脚本全部为 cmd，不依赖 PowerShell。

### Windows 批处理（cmd，推荐）

```batch
cmd /c scripts\fastbuild\build-fabric-1.21.1.bat
cmd /c scripts\fastbuild\build-forge-1.20.1.bat
cmd /c scripts\fastbuild\build-26.1.bat
cmd /c scripts\fastbuild\build-all.bat
cmd /c scripts\fastbuild\build-packager.bat

rem 通用入口（按 target 分派到对应 .bat）
cmd /c scripts\fastbuild\build-target.bat fabric-1.21.1
cmd /c scripts\fastbuild\build-target.bat forge-1.20.1
```

缺少目标组合时，按现有 `.bat` 风格新增脚本，不要改用 PowerShell。

### Linux / WSL（bash）

Linux 使用标准的 bash 脚本，`build-all.sh` 内部不调用 PowerShell：

```bash
bash scripts/fastbuild/build-all.sh
bash scripts/fastbuild/build-packager.sh
```

Forge 构建需要可用的 `gradle-8.9/bin/gradle`；缺少时会跳过 Forge 阶段。
如果 `gradlew` 没有执行权限，先运行 `chmod +x gradlew scripts/fastbuild/*.sh`。

## Forge 构建前提

1. 项目根目录存在 `gradle-8.9/`（Gradle 8.9 二进制）
2. Forge 脚本会临时切换 `settings-forge.gradle` 并覆盖 `gradle.properties` 中的 `org.gradle.java.home`
3. G1 Forge 需要 JDK 17；G2/G3 Forge 需要 JDK 21

## GitHub Actions 自动编译和发布

推送到 `main`、向 `main` 提交 PR，或在 Actions 手动运行 **Build and Release**，都会编译并校验 14 个模组目标。构建结果可在对应运行的 **Artifacts** 下载。

发版时先提交 `gradle.properties` 中的 `mod_version`，再为该提交推送同版本的 `v` 标签。例如 `mod_version=1.0.4` 对应以下命令。

```bash
git tag -a v1.0.4 -m "MapSyncer 1.0.4"
git push origin v1.0.4
```

全部目标构建并通过 JAR 校验后，工作流会生成 GitHub Release 说明，并上传 14 个单文件模组 JAR。带后缀的标签（如 `v1.0.5-beta.1`）会发布为预发行版，`mod_version` 同样需要带上后缀。

### 同步发布到 Modrinth

首次使用时，在 [Modrinth 的访问令牌设置](https://modrinth.com/settings/pats) 创建具有 **Create versions** 权限的令牌。令牌所属账号须能为 [MapSyncer 项目](https://modrinth.com/project/AW5A8Q2T) 创建版本。在 GitHub 仓库的 **Settings → Secrets and variables → Actions** 中将令牌保存为仓库 Secret `MODRINTH_TOKEN`。

**Build and Release** 创建 GitHub Release 后会自动同步到 Modrinth。通过 GitHub 页面发布带有完整 14 个 JAR 的 Release 也会触发同步。每个 JAR 单独创建一个 Modrinth 版本，版本号采用 `<GitHub 标签>-<目标>`，更新日志沿用 GitHub Release 说明。`1.0.4beta2` 和 `v1.0.5-beta.1` 这类标签会进入 Beta 通道。

同步失败时，可在 Actions 重跑失败的作业，或手动运行 **Publish to Modrinth** 并填写已发布的 GitHub Release 标签。若该版本号已在 Modrinth 上且文件哈希一致，工作流会跳过该 JAR。文件哈希冲突会使对应目标报错。

## 注意事项

1. **不要**再引用已删除的 `mc-*/shared/`；MC 相关源码在 `libs/mc-*`
2. 切换 settings 后 fastbuild 脚本会自动恢复 `settings.gradle`
3. G2/G4 元数据覆盖多版本，跨网络协议版本需实机验证
