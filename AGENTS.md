# MapSyncer

- 游戏内测试使用固定实例。服务端位于 `E:\Game\服务器端`，按 loader 和 MC 版本选取。客户端位于 `E:\Game\pcl\.minecraft\versions`。读取实例的 `logs/latest.log`。未启用 PCL 版本隔离时，客户端日志在 `.minecraft/logs/latest.log`。
- 固定实例可直接用于游戏测试，只写测试所需的模组、配置和日志。其他临时文件放 `cache/tmp/<任务名>/`，只清理对应子目录。向其他仓库外路径写入前先征得同意。
- 编译使用 `scripts/fastbuild/`。Windows 用 cmd 运行 `build-target.bat`，Linux 或 WSL 用 bash 运行对应脚本。缺少目标时补 cmd 和 bash 入口，失败时修复原构建入口。交付 `output/` 中独立加载的单文件 JAR。
