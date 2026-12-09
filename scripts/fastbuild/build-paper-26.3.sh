#!/usr/bin/env bash
# 构建 Paper 26.3 服务端模块（隔离 settings，避免拉取 NeoForge/Fabric 依赖）
set -e
cd "$(dirname "$0")/../.."

SETTINGS_BAK=settings.bak.gradle
[ -f "$SETTINGS_BAK" ] && rm -f "$SETTINGS_BAK"
[ -f settings.gradle ] && mv settings.gradle "$SETTINGS_BAK"
cp scripts/fastbuild/settings-paper.gradle settings.gradle

set +e
gradle :mc-26.3:paper:clean :mc-26.3:paper:build -x test
RESULT=$?
set -e

rm -f settings.gradle
[ -f "$SETTINGS_BAK" ] && mv "$SETTINGS_BAK" settings.gradle

if [ $RESULT -ne 0 ]; then
  echo "Build failed!"
  exit 1
fi

echo
echo "产物: mc-26.3/paper/build/libs/"
ls -l mc-26.3/paper/build/libs/
