#!/usr/bin/env bash
# 本地编译门禁一键安装（沙箱重置后重跑即可）
# 用法: bash scripts/dev-setup.sh
set -e
SDK=${ANDROID_SDK_ROOT:-$HOME/android-sdk}
CMDLINE="commandlinetools-linux-11076708_latest.zip"

# 项目 Gradle 8.11.1 / AGP 8.7.3 要求 JDK 17（沙箱默认 25 不受支持）
if [ -z "$JAVA_HOME" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q 'version "17'; then
  J17=$(mise where java@temurin-17.0.20+101 2>/dev/null || mise where java@17 2>/dev/null || true)
  [ -n "$J17" ] && export JAVA_HOME="$J17" && export PATH="$JAVA_HOME/bin:$PATH"
fi
"$JAVA_HOME/bin/java" -version 2>&1 | head -1

echo "==> 1/4 下载 Android cmdline-tools (~150MB)"
mkdir -p "$SDK/cmdline-tools"
[ -f "/tmp/$CMDLINE" ] || curl -fsSL -o "/tmp/$CMDLINE" \
  "https://dl.google.com/android/repository/$CMDLINE"
unzip -qo "/tmp/$CMDLINE" -d "$SDK/cmdline-tools"
[ -d "$SDK/cmdline-tools/latest" ] || mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"

echo "==> 2/4 安装 platform 36（compileSdk=36）+ build-tools（接受许可）"
yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null 2>&1 || true
"$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-36" "platform-tools" "build-tools;35.0.0" >/dev/null

echo "==> 3/4 写入 local.properties"
cd "$(dirname "$0")/.."
grep -q "sdk.dir" local.properties 2>/dev/null || echo "sdk.dir=$SDK" >> local.properties

echo "==> 4/4 预热依赖并验证编译（首次 10-20 分钟，之后增量秒~分钟级）"
sh scripts/fetch-deps.sh
mkdir -p "$HOME/.gradle"
grep -q "org.gradle.caching" "$HOME/.gradle/gradle.properties" 2>/dev/null || cat >> "$HOME/.gradle/gradle.properties" <<'EOF'
org.gradle.caching=true
org.gradle.parallel=true
org.gradle.jvmargs=-Xmx4g
systemProp.org.gradle.internal.repository.max.retries=5
EOF
./gradlew :app:compileFullReleaseKotlin

echo "✅ 完成。以后每次改动后跑: ./gradlew :app:compileFullReleaseKotlin"
