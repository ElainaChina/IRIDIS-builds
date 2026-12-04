# AGENTS.md — 小海兔AI（IRIDIS 二次开发）

> 给 AI 编码代理的项目指令。人类文档见本地《小海兔AI-开发者文档.md》（含签名密钥，不入库）。

## 项目概览

- 应用：小海兔AI，fork 自 IRIDIS；`applicationId = com.xhtai`（debug 加 `.debug` 后缀）
- 仓库：github.com/ElainaChina/IRIDIS-builds（本地 `/workspace/iridis`）
- 技术栈：Kotlin 2.3.21 + Compose BOM 2024.12.01 + Material3 + kotlinx.serialization；minSdk 31 / targetSdk 35
- 规模：约 84k 行 Kotlin、19 个顶层包（`ui/` 占 45%）；单模块 `:app`，flavor `full`/`lite`
- 沙箱默认无 Android SDK，编译验证依赖 GitHub Actions（除非已按《开发者文档》§7 装本地门禁）

## 构建与验证

```bash
# 本地编译门禁（装好 SDK 后；增量、秒~分钟级，改动后必跑）
./gradlew :app:compileFullReleaseKotlin

# CI 失败诊断（一步取编译错误行，勿用 gh run view --log-failed，它可能返回空）
JOB=$(gh api repos/ElainaChina/IRIDIS-builds/actions/runs/$RUN/jobs --jq '.jobs[0].id')
gh api repos/ElainaChina/IRIDIS-builds/actions/jobs/$JOB/logs | grep -E "^e: |Execution failed for"
```

发布：改版本号（`app/build.gradle.kts` L42-43）→ push main → 打 tag `vX.X.X` push 触发 release workflow（约 8 分钟）→ `gh release view vX.X.X --json assets` 验证资产 `XiaoHaiTuAI-vX.X.X.apk` → lark-cli 通知飞行社 `oc_5481f876ef6bccb6ee9aa74a5359714c`（仅用户身份）。CI 遇 Maven 429 限流重跑即可。

## 板块地图（需求 → 只读对应板块）

| 板块 | 路径 | 关键文件/符号 |
|---|---|---|
| 悬浮球/悬浮窗 | `floating/` | `FloatingService.kt`（showBubble/BallView L213/applyBubbleLook/面板菜单、FloatingLogic 纯 JVM 可单测）、`BallRender.kt`（drawBall/gradientShader/css/HSV-HSL 换算） |
| 工具箱 UI | `ui/toolbox/` | `ToolboxPage.kt`（FloatSection ≈L130-210）、`BallStylePanel.kt`（颜色面板：HueRing/SvPanel/CodeFields/GradientEditor/StopsSection/CssBar）、`BubbleStyle.kt`（BubbleCropDialog/decodeBubbleSource/exportCircleCrop） |
| 设置/数据 | `data/` | `Models.kt`（AppSettings：floatStyle/floatColor/floatIconPath/floatSize…；BallColorSpec/FloatingBallColorConfig）、Settings 持久化 |
| 主题/组件 | `ui/theme/` + `ui/components/` | `Theme.kt`（IrisColors 字段、`object Iris` L269）、`Buttons.kt` IrisButton L135、`Dialogs.kt` IrisDialog L64/L95、`Lists.kt` SettingsRow L128/SwitchRow L204/SliderRow L261 |
| 聊天 | `ui/chat/` | ChatViewModel.kt（1539 行）、ChatScreen.kt、MessageItem.kt |
| 设置页 | `ui/settings/` | SettingsScreens.kt（1491 行）、StoragePage.kt |
| 引擎推理 | `engine/` | EngineManager.kt（1233 行） |
| Agent/工具 | `agent/` | ToolCallParser.kt（1046 行）、GUI/无障碍 |
| 图像生成 | `imagegen/` | ImageGenViewModel.kt |
| 语音 | `voice/` | ASR/TTS/同传 |
| 翻译 | `translate/` | 翻译链路 |
| 资源 | `res/` | strings×7（values 默认 + en/zh-rTW/de/es/hi/ja）、drawable-nodpi 资产 |

其余：knowledge/ memory/ server/ service/ util/ character/ context/ files/ prompts/ task/ widget/，按 Grep 定位。

## 工作流规则

1. 需求先映射到上表板块，**只读该板块文件**；Grep 定位行号后只读区段（±30 行），禁止整读未改文件、禁止整读刚写过的文件
2. 改动后自查走坑清单（下方），对照 grep 检查，不做全文重读
3. commit message 一行主题 + ≤3 行要点；tag 一次打对（错打：`git push origin :refs/tags/vX.X.X` 删远端后重打）
4. strings.xml 有 7 处必须同步；文案前缀 `v3XX_`（版本 0.0.X → v32X）
5. 一个任务一个新会话，开局只读本文件 + `git log --oneline -3`

## 已知坑

- `Iris.colors` 是 **@Composable getter**（Theme.kt L270），不能在 `Canvas {}`/DrawScope lambda 内读取——先在 Composable 上下文存局部变量
- 扩展需显式导入：`androidx.compose.ui.graphics.drawscope.drawIntoCanvas`、`androidx.compose.ui.graphics.nativeCanvas`
- Kotlin 无 `Int.and(Long)`：`x and 0xFFFFFFFFL` 要求 x 为 Long（`x.toLong() and ...`）
- `Color.HSVToColor` 返回 Int；`RGBToHSV` 是 void 出参
- `IrisButtonStyle` 只有 Primary/Tonal/Outline/Text（无 Secondary）
- PointerInputScope 的 `size` 是 `IntSize` 不是 `Size`（需 `Size(w.toFloat(), h.toFloat())`）
- `drawable-nodpi` 不随密度缩放；资源名仅小写字母/数字/下划线
- 版本号在 `app/build.gradle.kts` L42-43

## 边界（红线）

- **永不提交**：签名信息、`keystore.properties`、密钥库（.jks）、含密码的文档——它们只存在于本地
- 不修改 `.github/workflows`、proguard 规则、依赖版本，除非明确说明原因并获同意
- 不引入新依赖除非功能必需且说明理由
- 悬浮球默认观感以 v0.0.5 配置为准（背景 #3A7BD5→#00D2FF 线性 135°、图标/眼睛纯白），不要无意改动
