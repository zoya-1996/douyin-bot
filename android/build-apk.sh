#!/bin/bash
# 编译调试版 APK，并复制一份到仓库根目录的 release/。
#
#   ./build-apk.sh             正常构建
#   DIRECT=1 ./build-apk.sh    让 Gradle 绕过系统代理直连（代理连不上 Google Maven 时用）
#
# 其余参数原样传给 Gradle，例如 ./build-apk.sh --refresh-dependencies
set -euo pipefail
cd "$(dirname "$0")"

if [ -z "${JAVA_HOME:-}" ]; then
  JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null || true)"
  if [ -z "$JAVA_HOME" ]; then
    echo "找不到 JDK 17，请先安装（或设置 JAVA_HOME）" >&2
    exit 1
  fi
  export JAVA_HOME
fi

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [ ! -d "$ANDROID_HOME" ]; then
  echo "找不到 Android SDK：$ANDROID_HOME（或设置 ANDROID_HOME）" >&2
  exit 1
fi

JVM_ARGS="-Xmx2048m -Dfile.encoding=UTF-8"
if [ "${DIRECT:-0}" = "1" ]; then
  # macOS 上 JDK 会自动沿用系统代理，这两个参数让所有主机都不走代理
  BYPASS="-Dhttp.nonProxyHosts=* -DsocksNonProxyHosts=*"
  export GRADLE_OPTS="${GRADLE_OPTS:-} $BYPASS"
  JVM_ARGS="$JVM_ARGS $BYPASS"
fi

./gradlew "-Dorg.gradle.jvmargs=$JVM_ARGS" assembleDebug "$@"

VERSION="$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)"
OUTPUT="../release/live-helper-$VERSION-debug.apk"
mkdir -p ../release
cp app/build/outputs/apk/debug/app-debug.apk "$OUTPUT"
echo "APK: $(cd ../release && pwd)/live-helper-$VERSION-debug.apk"
