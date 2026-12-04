#!/usr/bin/env bash
# 本地编译门禁一键安装（沙箱重置后重跑即可）
# 用法: bash scripts/dev-setup.sh（脚本幂等，中断后直接重跑续上）
set -e
# SDK 必须放 /workspace：$HOME 下非隐藏文件会被沙箱回收（见文档 §4 坑 20）
SDK=${ANDROID_SDK_ROOT:-/workspace/android-sdk}
CMDLINE="commandlinetools-linux-11076708_latest.zip"

# 项目 Gradle 8.11.1 / AGP 8.7.3 要求 JDK 17（沙箱默认 25 不受支持）
if [ -z "$JAVA_HOME" ] || ! "$JAVA_HOME/bin/java" -version 2>&1 | grep -q 'version "17'; then
  J17=$(mise where java@temurin-17.0.20+101 2>/dev/null || mise where java@17 2>/dev/null || true)
  [ -n "$J17" ] && export JAVA_HOME="$J17" && export PATH="$JAVA_HOME/bin:$PATH"
fi
"$JAVA_HOME/bin/java" -version 2>&1 | head -1

echo "==> 1/4 下载 Android cmdline-tools (~150MB)"
mkdir -p "$SDK/cmdline-tools"
[ -f "$SDK/$CMDLINE" ] || curl -fsSL -o "$SDK/$CMDLINE" \
  "https://dl.google.com/android/repository/$CMDLINE"
unzip -qo "$SDK/$CMDLINE" -d "$SDK/cmdline-tools"
rm -f "$SDK/$CMDLINE"
[ -d "$SDK/cmdline-tools/latest" ] || mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest"

echo "==> 2/4 安装 platform 36（compileSdk=36）+ build-tools（接受许可）"
yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null 2>&1 || true
"$SDK/cmdline-tools/latest/bin/sdkmanager" "platforms;android-36" "platform-tools" "build-tools;35.0.0" >/dev/null

echo "==> 3/4 写入 local.properties"
cd "$(dirname "$0")/.."
sed -i 's|^sdk.dir=.*|sdk.dir='"$SDK"'|' local.properties 2>/dev/null || echo "sdk.dir=$SDK" >> local.properties
grep -q "sdk.dir" local.properties || echo "sdk.dir=$SDK" >> local.properties

echo "==> 4/4 预热依赖并验证编译（首次 10-20 分钟，之后增量秒~分钟级）"
sh scripts/fetch-deps.sh
mkdir -p "$HOME/.gradle"
# 沙箱仅 3GB 内存：Kotlin 编译是内存大户，须给 Kotlin daemon 1400m、Gradle daemon 1024m
# （768m 会报 Not enough memory，4g 会 GC 抖动/OOM；见文档 §4 坑 21/24）
grep -q "org.gradle.caching" "$HOME/.gradle/gradle.properties" 2>/dev/null || cat >> "$HOME/.gradle/gradle.properties" <<'EOF'
org.gradle.caching=true
org.gradle.jvmargs=-Xmx1024m -XX:MaxMetaspaceSize=512m
org.gradle.workers.max=2
kotlin.daemon.jvmargs=-Xmx1400m
systemProp.org.gradle.internal.repository.max.retries=5
EOF

# 沙箱强制走本地代理：curl 会读环境变量而 Java/Gradle 不会，需注入 JVM 代理参数
if [ -n "$HTTPS_PROXY" ]; then
  PHOST=$(echo "$HTTPS_PROXY" | sed -E 's|https?://([^:]+):([0-9]+).*|\1|')
  PPORT=$(echo "$HTTPS_PROXY" | sed -E 's|https?://([^:]+):([0-9]+).*|\2|')
  grep -q "systemProp.https.proxyHost" "$HOME/.gradle/gradle.properties" 2>/dev/null || \
    printf 'systemProp.http.proxyHost=%s\nsystemProp.http.proxyPort=%s\nsystemProp.https.proxyHost=%s\nsystemProp.https.proxyPort=%s\n' \
      "$PHOST" "$PPORT" "$PHOST" "$PPORT" >> "$HOME/.gradle/gradle.properties"
  # wrapper JVM 在读 gradle.properties 之前就要下载发行包，须用 GRADLE_OPTS 注入
  export GRADLE_OPTS="-Dhttp.proxyHost=$PHOST -Dhttp.proxyPort=$PPORT -Dhttps.proxyHost=$PHOST -Dhttps.proxyPort=$PPORT"
fi

./gradlew :app:compileFullReleaseKotlin

echo "✅ 完成。以后每次改动后跑: ./gradlew :app:compileFullReleaseKotlin"
