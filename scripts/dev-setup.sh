#!/usr/bin/env bash
# 本地编译门禁一键安装（沙箱重置后重跑即可）
# 用法: bash scripts/dev-setup.sh
set -e
SDK=${ANDROID_SDK_ROOT:-$HOME/android-sdk}
CMDLINE="commandlinetools-linux-11076708_latest.zip"

echo "==> 1/4 下载 Android cmdline-tools (~150MB)"
mkdir -p "$SDK/cmdline-tools"
[ -f "/tmp/$CMDLINE" ] || curl -fsSL -o "/tmp/$CMDLINE" \
  "https://dl.google.com/android/repository/$CMDLINE"
unzip -qo "/tmp/$CMDLINE" -d "$SDK/cmdline-tools"
[ -d "$SDK/cmdline-tools/latest" ] || mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"

echo "==> 2/4 安装 platform 35 + build-tools（接受许可）"
yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null 2>&1 || true
"$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-35" "platform-tools" "build-tools;35.0.0" >/dev/null

echo "==> 3/4 写入 local.properties"
cd "$(dirname "$0")/.."
grep -q "sdk.dir" local.properties 2>/dev/null || echo "sdk.dir=$SDK" >> local.properties

echo "==> 4/4 预热依赖并验证编译（首次 10-20 分钟，之后增量秒~分钟级）"
mkdir -p "$HOME/.gradle"
grep -q "org.gradle.caching" "$HOME/.gradle/gradle.properties" 2>/dev/null || cat >> "$HOME/.gradle/gradle.properties" <<'EOF'
org.gradle.caching=true
org.gradle.parallel=true
org.gradle.jvmargs=-Xmx4g
EOF
./gradlew :app:compileFullReleaseKotlin

echo "✅ 完成。以后每次改动后跑: ./gradlew :app:compileFullReleaseKotlin"
