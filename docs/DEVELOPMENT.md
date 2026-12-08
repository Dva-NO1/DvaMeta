# DvaMeta 开发者文档

本文档面向参与维护、二次开发或代码审计的开发者，系统介绍 **DvaMeta**（基于 [`Asterisk4Magisk/AsteriskMETA`](https://github.com/Asterisk4Magisk/AsteriskMETA) `v1.3.3` / commit `16663cf`）的工程模块构成、跨配置应用分流合并引擎实现原理、性能与 UI 架构优化以及本地构建、测试与校验流程。

> 用户安装与快速上手指引请参阅根目录 [README.md](../README.md)。

---

## 1. 项目构成

### 1.1 多模块工程结构

仓库采用多模块 Gradle 工程组织，原生辅助组件版本统一固定在 [`buildSrc/src/main/kotlin/BuildConfig.kt`](../buildSrc/src/main/kotlin/BuildConfig.kt) 的 `ProjectConfig` 中：

```text
AsteriskMETA/
├── app/                         # 主 Android 应用模块（Kotlin + Jetpack Compose + Room + Mihomo 绑定）
│   ├── build.gradle.kts         # 构建变体（debug / release / dvaRelease）、ABI 分包、R8 与 KSP 配置
│   └── src/
│       ├── main/kotlin/         # 核心引擎、状态存储、UI 页面与主题系统
│       ├── main/res/            # 多语言文案、D.Va 视觉资源与启动主题
│       └── test/kotlin/         # JVM 单元测试（含 31 项应用分流与跨配置合并专项单测）
├── asteriskd/                   # ROOT 模式网络守护进程子模块（v2.4.1，监听网卡/热点并刷新规则）
├── bpf2socks/                   # eBPF 透明代理转发子模块（v1.2.5，用于 BPF2SOCKS ROOT 模式）
├── bpfmatcher/                  # eBPF 匹配辅助子模块（v1.0.3）
├── enhance/                     # AsteriskEnhance 增强模块封装（v1.0.10，Zygisk Next DNS 分流增强）
├── hevtun/                      # hev-socks5-tunnel 原生封装（2.20.0，VPN/ROOT TUN2SOCKS 隧道）
├── buildSrc/                    # 统一版本配置、原生子模块构建/同步任务与资源生成任务
│   └── src/main/kotlin/
│       ├── BuildConfig.kt       # ProjectConfig 常量与 GenerateProjectInfoTask
│       └── SyncGitSubmoduleVersionTask.kt # 强制校验子模块洁净度并检出固定 tag
├── gradle/libs.versions.toml    # 依赖版本目录（AGP 9.5.3 / Kotlin 2.5.0 / Compose 1.13.0 / Room 2.8.5）
├── docs/DEVELOPMENT.md          # 本文档
├── LICENSE                      # GNU GPL-3.0 开源许可证
└── README.md                    # 项目公开说明文档
```

核心代理库 `AndroidLibClashLite`（固定版本 `v1.19.34-android.13`）在构建时通过 `settings.gradle.kts` 配置的 GitHub Release Ivy 仓库自动下载对应的 `libclash`（默认 `-Pcore=mihomo`）或 `libclash-rs`（`-Pcore=meow`）AAR。

### 1.2 DvaMeta 核心增量代码分布表

| 所属分层 | 文件路径 | 核心职责 |
| --- | --- | --- |
| **数据模型与状态快照** | `app/src/main/kotlin/app/MihomoRuleOverrideModels.kt` | 定义 `AppRouteEntry`（含向后兼容字段 `targetProfileId`、`targetProfileName`）、`MihomoRuleOverrideState.appRoutes`、`runtimeProjection()`、规范化与结构校验。 |
| **外部依赖指纹** | `app/src/main/kotlin/app/AppStateModels.kt` | 实现 `referencedCrossProfileIds()`、`CrossProfileDependencyFingerprint` 与 `selectedMihomoProfileRuntimeSnapshot()`，追踪被引用外部配置及其覆写脚本变更。 |
| **编译器与跨配置合并引擎** | `app/src/main/kotlin/engine/mihomo/MihomoAppRouting.kt` | 核心纯函数引擎：`compileAppRoutes()`、`compileAppRoutesWithCatalog()`、`loadMihomoAppRouteCatalog()`、`loadReferencedExternalMihomoConfigs()`、`mergeCrossProfileAppRouteTargets()`、`preserveCrossProfileMergedTargetsAfterScript()` 与 `isolateExistingIncludeAllGroups()`。 |
| **规则覆写与编译管线** | `app/src/main/kotlin/engine/mihomo/MihomoRuleOverride.kt`<br>`app/src/main/kotlin/engine/mihomo/MihomoProfile.kt` | 在 `applyMihomoRuleOverride()` 中串联跨配置合并与 `PROCESS-NAME` 规则前置；在 `compileMihomoProfile()` 中执行脚本覆写后的跨配置目标保护，统一服务启动、热重载与预览。 |
| **热重载与进程隔离** | `app/src/main/kotlin/app/AsteriskApplication.kt`<br>`app/src/main/kotlin/app/effects/RunningConfigurationApplier.kt`<br>`app/src/main/kotlin/engine/proxy/AndroidProxyEngine.kt`<br>`app/src/main/kotlin/engine/vpn/VpnMihomoConfig.kt` | 监听 `selectedMihomoProfileRuntimeSnapshot` 变化并经 2 秒防抖合批触发热重载；VPN 模式下通过 Unix 控制套接字原地重载；`:service` 进程跳过 UI 层初始化。 |
| **应用分流 UI** | `app/src/main/kotlin/features/mihomo/MihomoAppRoutingPage.kt`<br>`app/src/main/kotlin/features/mihomo/MihomoAppRoutingComponents.kt`<br>`app/src/main/kotlin/features/mihomo/MihomoAppRoutingSheets.kt` | 顶层 `MihomoAppRoutingTabPage`、独立路由 `MihomoAppRoutingPage`、草稿模式 `MihomoAppRoutingDialog`、免 ROOT 应用选择器与按配置分组的跨配置目标选择器。 |
| **5 栏 MEKA 视觉与性能** | `app/src/main/kotlin/app/navigation/MainDestination.kt`<br>`app/src/main/kotlin/app/AppContent.kt`<br>`app/src/main/kotlin/app/AppStateSlices.kt`<br>`app/src/main/kotlin/ui/components/AsteriskGlassChrome.kt`<br>`app/src/main/kotlin/ui/theme/DvaVisuals.kt`<br>`app/src/main/kotlin/features/mihomo/DashboardPage.kt`<br>`app/src/main/kotlin/features/mihomo/MihomoProfileListPage.kt` | 5 栏 `MainDestination` 与 `DvaBottomDock`、零实时模糊的 `AsteriskScaffold`、5 枚定制 D.Va 矢量图标与零分配 `drawWithCache` 修饰器、1Hz 遥测叶子隔离与配置卡片快捷分流栏。 |
| **构建与启动优化** | `app/build.gradle.kts`<br>`app/src/main/kotlin/app/MainActivity.kt`<br>`app/src/main/kotlin/data/AppSettingsPreferences.kt`<br>`app/src/main/res/values-v31/styles.xml` | 新增 `dvaRelease`（R8 Full Mode + `.debug` 包名后缀）、零耗时 Splash 退出、`loadBootstrapModes()` 快速引导。 |
| **单元测试** | `app/src/test/kotlin/engine/mihomo/MihomoAppRoutingTest.kt` | 31 项覆盖规则编译、跨配置单节点/策略组/依赖链/环路合并、双向 `include-all*` 隔离、脚本后置保护、失效跳过、JSON 兼容性、热重载防抖及 VPN 零 ROOT 静态守护的单元测试。 |

---

## 2. 跨配置节点合并的实现原理

### 2.1 端到端编译与热重载管线

```mermaid
flowchart TD
    UI["应用分流 UI / 订阅同步\n更新 AppRouteEntry 或外部配置"] --> DB["Room v8 mihomo_profiles.ruleOverrideJson\n(kotlinx.serialization 零迁移)"]
    DB --> WATCH["AsteriskApplication.applySelectedProfileChanges()\n比对 SelectedMihomoProfileRuntimeSnapshot\n(含 CrossProfileDependencyFingerprint)"]
    WATCH -->|"变更检测通过"| APPLIER["RunningConfigurationApplier\n(2s 防抖 + Channel.CONFLATED 合批)"]
    APPLIER --> ENGINE["AndroidProxyEngine.hotReloadManagedProfile()"]
    ENGINE --> LOAD["loadReferencedExternalMihomoConfigs()\n按需读取并执行被引用外部配置的脚本"]
    LOAD --> MERGE["mergeCrossProfileAppRouteTargets()\n命名空间克隆 / 递归依赖 / 双向 include-all* 隔离"]
    MERGE --> COMPILE["compileAppRoutes() + applyMihomoRuleOverride()\nPROCESS-NAME 前置 + 失效条目安全跳过"]
    COMPILE --> SCRIPT["QuickJS 覆写脚本 (如启用)"]
    SCRIPT --> PRESERVE["preserveCrossProfileMergedTargetsAfterScript()\n防止脚本覆盖顶层 proxies/groups/providers"]
    PRESERVE --> MANAGED["toAsteriskRuntimeProfileYaml()\n注入运行模式/控制端口/DNS 等托管字段"]
    MANAGED --> RELOAD["原子写入候选 YAML → Clash API reloadProfile()\n(VPN 经 external-controller-unix 到 :service 进程)"]
```

### 2.2 向后兼容数据模型与零 Room 迁移设计

在 [`MihomoRuleOverrideModels.kt`](../app/src/main/kotlin/app/MihomoRuleOverrideModels.kt) 中，单条应用分流规则建模为：

```kotlin
@Immutable
@Serializable
data class AppRouteEntry(
    val id: Int,
    val packageName: String,
    val appLabel: String = "",
    val targetPolicy: String,
    val enabled: Boolean = true,
    val remark: String = "",
    val targetProfileId: Int? = null,
    val targetProfileName: String = "",
)
```

- **语义约定**：`targetProfileId == null` 或等于当前生效配置 ID（或 `targetPolicy` 为 `DIRECT` / `REJECT`）表示命中当前配置或内置策略；当 `targetProfileId` 非空且指向其他配置时，视为跨配置目标，`targetProfileName` 用作展示快照（即使源配置后续被删除，UI 仍能提示「来源配置『日本配置』已删除或不可用」）。
- **零 Room 数据库迁移**：`MihomoRuleOverrideState` 通过 `MihomoRuleOverrideJson`（`app/src/main/kotlin/data/AppStateJson.kt`，配置 `encodeDefaults = true`、`ignoreUnknownKeys = true`）序列化为 JSON 存入 `AsteriskAppDatabase`（Room v8）既有表列 `mihomo_profiles.ruleOverrideJson`。由于 `appRoutes`、`targetProfileId`、`targetProfileName` 均带向后兼容默认值，因此：
  1. 无需升级 Room Schema 版本或编写 SQL 迁移脚本；
  2. 旧版备份与未含新字段的数据可无损反序列化；
  3. `appRoutes` 在 `MihomoRuleOverrideState.runtimeProjection()` 中**独立于手动规则覆写总开关 `enabled` 生效**——用户无需打开复杂手动规则覆写即可直接使用应用分流。

### 2.3 全配置目录聚合：`loadMihomoAppRouteCatalog()`

在 [`MihomoAppRouting.kt`](../app/src/main/kotlin/engine/mihomo/MihomoAppRouting.kt) 中，UI 打开目标选择器时异步调用 `loadMihomoAppRouteCatalog()`（运行于 `Dispatchers.IO`）：

1. 将当前正在编辑的配置放在目录首位（`isCurrentProfile = true`），并复用已解析好的 `currentOptions`；
2. 遍历其余全部已导入配置 `allProfiles`，读取各自 YAML 并通过 `resolveMihomoAppRoutePolicyOptionsBlocking()` 解析（若该外部配置绑定了有效的覆写脚本且未处于原始配置模式，则先运行其脚本以提取脚本动态新增的策略组与节点）；
3. `extractMihomoAppRoutePolicyOptions()` 按声明顺序提取 `proxy-groups`（名称、类型、成员数）与 `proxies`（名称、协议类型，自动排除 `type: dns`、`DNS_OUT` 以及与策略组/内置目标重名的项）；
4. 汇总内置策略 `MihomoAppRouteBuiltInTargets = listOf("DIRECT", "REJECT")`，返回不可变对象 `MihomoAppRouteCatalog`。
5. **故障隔离**：任何无关外部配置如果文件缺失、YAML 语法错误或脚本异常，仅对该配置标记 `loadFailed = true`，绝不中断其余可用配置的目录加载。

### 2.4 运行时合并管线与依赖闭环

在 `MihomoProfileFactory.buildProfileBytes()` / `compilePreview()` 中，先调用 `loadReferencedExternalMihomoConfigs()` **按需加载**被启用跨配置规则实际引用的外部配置（若不存在跨配置条目则直接返回空 Map，零额外 I/O 与解析成本），随后在 `applyMihomoRuleOverride()` 内执行 `mergeCrossProfileAppRouteTargets()`：

1. **确定性命名空间与冲突消解**：
   - 借助 `crossProfileAppRouteTargetName(sourceProfileId, originalTarget)` 统一映射为 `__app_route_p<sourceProfileId>_<safeName>`（先将 `,`、`\n`、`\r` 替换为 `_`，确保拼入 `PROCESS-NAME` 规则时不破坏逗号分隔语义）。
   - `allocateUniqueName()` 对照 `usedNodeNames`（预置当前配置所有节点、策略组及保留名 `DIRECT` / `REJECT` / `GLOBAL` / `DNS_OUT` 等）确保绝对不碰撞，必要时追加 `_2`、`_3` 后缀；同时通过 `mergedNodeNames[sourceProfileId to targetName]` 缓存复用，多条规则引用同一外部目标时只合并一次。
2. **外部策略组隐身（`hidden: true`）**：
   - 所有合入的外部策略组强制写入 `hidden: true`，确保 Mihomo 核心正常执行策略调度，但不会在客户端的「节点」页面把当前配置的分组列表弄乱。
3. **YAML 锚点展开与递归依赖合并**：
   - `deepCopyYamlMapWithMerge()` 深拷贝外部节点/策略组/provider 定义并递归展开 YAML `<<` 合并键，避免引用原配置不存在的锚点。
   - **单节点依赖**：合入外部 `proxies` 节点时，若节点含 `dialer-proxy`（链式代理），递归调用 `mergeTarget()` 将其前置代理节点或策略组一并命名空间化并重写 `dialer-proxy` 字段。
   - **策略组递归与环路防护**：合入外部 `proxy-groups` 时，递归合并其 `proxies` 列表中的子策略组与具体节点；通过 `inProgress: MutableSet<Pair<Int, String>>` 记录当前递归栈，遇到相互引用或自环时直接返回已分配的 `mergedNodeNames` 名称，彻底避免栈溢出。
   - **`proxy-providers` 合并与路径隔离**：通过 `mergeProvider()` 克隆组内 `use:`（或 `include-all-providers`）引用的外部 provider，对其内部 `override.dialer-proxy` 同样做递归重写；对 HTTP/URL 类型 provider 通过 `buildCrossProfileProviderPath()` 生成带 SHA-256 短哈希的隔离缓存路径 `./providers/app_route_p<sourceProfileId>_<slug>.yaml`，防止与当前配置或其他外部配置的 provider 缓存文件相互覆盖。
4. **覆写脚本后置保护：`preserveCrossProfileMergedTargetsAfterScript()`**：
   - 在 `compileMihomoProfile()` 中，若当前配置启用了 QuickJS 覆写脚本，脚本运行在 `applyMihomoRuleOverride()` 之后。如果用户脚本整体重建了顶层 `proxies`、`proxy-groups` 或 `proxy-providers`，只要脚本输出后的 `rules` 中仍然引用了合并生成的跨配置目标名，`preserveCrossProfileMergedTargetsAfterScript()` 会自动补回缺失的外部节点、策略组与 provider，并重新对脚本产出的 `include-all*` 策略组执行隔离守护。

### 2.5 双向 `include-all*` 隔离机制

这是保证「跨配置分流零污染」最核心的不变量：

- **方向一：防止当前配置节点渗入外部策略组**
  - 在 `mergeCrossProfileAppRouteTargets()` 克隆外部策略组时，读取其 `include-all`、`include-all-proxies`、`include-all-providers` 标志并立刻从副本中移除；
  - 仅在来源配置自身的 `proxyOrder` 上按该组原有的 `filter`、`exclude-filter`、`exclude-type` 条件过滤并显式展开为命名空间化的 `proxies` 列表，将来源配置的 `providerOrder` 显式展开并重写到 `use:`；
  - 若展开后 `use` 为空且曾展开过代理，则一并移除已消费的 `filter` / `exclude-filter` / `exclude-type`（避免正则继续过滤已被前缀重命名的成员）；若最终既无节点也无 provider，则回落 `proxies: [COMPATIBLE]` 以保持合法 YAML。
- **方向二：防止合并进来的外部节点/Provider 渗入当前配置策略组**
  - `isolateExistingIncludeAllGroups()` 检查当前配置原有的 `proxy-groups`：
    - 若本次合入了外部节点，且某既有分组包含 `include-all: true` 或 `include-all-proxies: true`，则向其注入 `exclude-filter: ^__app_route_p[0-9]+_`（若该组已有 `exclude-filter`，则安全拼接为 `(?:<原正则>)|^__app_route_p[0-9]+_`）；
    - 若本次合入了外部 `proxy-providers`，且某既有分组包含 `include-all: true` 或 `include-all-providers: true`，则移除 `include-all-providers`（若原本是 `include-all: true` 则降级为 `include-all-proxies: true`），并将合并前当前配置原有的 provider 列表固化写入 `use:`；
  - 不含 `include-all*` 的既有策略组直接原样返回（引用不变），未配置分流的应用继续完全按当前配置原有节点与规则转发。

### 2.6 `PROCESS-NAME` 规则前置与零 HTTP 400 诊断

- **严格优先级顺序**：`applyMihomoRuleOverride()` 按以下次序组装最终 `rules`：
  1. `appRoutes` 编译出的 `PROCESS-NAME,<packageName>,<target>`（最前，优先级最高）；
  2. 手动覆写 `prependRules`；
  3. 源配置 `rules`（经 `sourceEdits` 移除/替换后）；
  4. `beforeMatchRules`（插入到首个 `MATCH` 之前）；
  5. 首个 `MATCH`（可被 `matchTarget` 覆写）。
- **前后端一致的安全跳过**：UI 预览校验使用 `compileAppRoutesWithCatalog()`，运行时编译使用 `compileAppRoutes()`，共享完全一致的 `AppRouteInvalidReason` 诊断集合：
  - `MissingSourceProfile`（来源配置被删除或读取失败）
  - `MissingPolicyGroup`（来源配置或当前配置中已找不到对应策略组/节点）
  - `DuplicatePackage`（按小写包名去重，仅首条启用规则生效）
  - `InvalidPackageName` / `BlankTargetPolicy`（空值或包含 `,`/`\n`/`\r`）
- 所有诊断失效条目都会被**直接跳过、不输出到 `rules`**，并同时保留其余合法分流规则，从源头杜绝核心因悬空策略名拒绝加载而返回 HTTP 400。

### 2.7 外部配置变更感知、热重载与 VPN 零 ROOT 边界

- **外部配置变更感知**：`AsteriskApplication.applySelectedProfileChanges()` 持续监听 `stateStore.state.map(AppState::selectedMihomoProfileRuntimeSnapshot).distinctUntilChanged()`。快照不仅覆盖当前选中配置，还为每个 `referencedCrossProfileIds()` 生成 `CrossProfileDependencyFingerprint`（包含外部配置的 `contentSha256`、`contentSizeBytes`、`overrideScriptId`、`disableOverrides` 及绑定脚本内容）。因此，即使用户或定时任务更新了一个未选中的外部订阅（如 `日本配置`），只要它被当前配置的跨配置规则引用，系统便会自动触发 `RunningConfigurationApplier`。
- **防抖合批与原地热重载**：`RunningConfigurationApplier` 内部以 `Channel.CONFLATED` 合并密集改动并设置 **2 秒防抖窗口**（且等待资源文件下载任务空闲），随后调用 `ProxyServiceUseCase.applyConfiguration()` → `AndroidProxyEngine.hotReloadManagedProfile()`：
  1. 在核心数据目录原子写入临时候选 YAML，确保相对 provider 路径与 Mihomo safe-path 校验完全一致；
  2. VPN 模式下通过应用私有 Unix Domain Socket（`external-controller-unix`）调用 `MihomoControlClient.reloadProfile()` 向运行于 `:service` 进程的核心控制 API 下发原地热重载；仅在修改了启动期专属字段且核心抛出 `CoreRestartRequiredException` 时才自动回退重启。
- **VPN 模式零 ROOT 架构边界**：
  - **免 ROOT 应用目录**：应用选择器使用 Android 标准 `PackageManager`（`QUERY_ALL_PACKAGES` 权限 + `services.packageCatalog.getCurrentUserPackagesInfo(ANDROID_PACKAGE_SCOPE_ALL)`），全程零 `su`/Shell 调用；
  - **`:service` 独立进程隔离**：`AsteriskVpnService` 与 `MihomoTrafficStatsNotificationService` 运行在 `android:process=":service"`，`AsteriskApplication.onCreate()` 检测到 `AsteriskVpnService.isServiceProcess(this)` 后仅初始化 `MihomoBridge` 与服务日志即返回，避免在核心进程重复拉起 UI 状态库、Room 或 WorkManager；
  - **静态回归守护**：单元测试 `vpnZeroRootGuard_appRoutingSourcesContainNoRootReferences` 会扫描应用分流相关 Kotlin 源码，强制保障其绝不引入任何 ROOT 包或 `libsu` 依赖。

---

## 3. 性能与 UI 架构说明

### 3.1 `dvaRelease` R8 全量优化变体

在 [`app/build.gradle.kts`](../app/build.gradle.kts) 中新增了面向日常分发与并存安装的 `dvaRelease` 构建类型：

- 继承 `release` 配置：`isDebuggable = false`、`isJniDebuggable = false`、`isMinifyEnabled = true`、`isShrinkResources = true`，配合 `gradle.properties` 中的 `android.enableR8.fullMode=true` 与 `app/proguard-rules.pro` 消除未用代码与 Compose 调试元数据开销；
- 保留 `applicationIdSuffix = ".debug"`，生成包名 `org.asterisk.zcc.ameta.debug`，支持与上游 release 版（`org.asterisk.zcc.ameta`）在同设备并存安装。

### 3.2 移除实时 `Haze` 模糊与开屏阻塞

- **零 GPU 实时模糊**：[`AsteriskGlassChrome.kt`](../app/src/main/kotlin/ui/components/AsteriskGlassChrome.kt) 将 `AsteriskScaffold`、顶栏与浮动控件改造为高对比度 tonal surface 填充配合精细 `0.5dp`/`0.75dp` 描边（保留 `backdrop: HazeState?` 参数为空操作以兼容调用方），消除列表滚动时每帧离屏渲染与模糊卷积的 GPU 掉帧。
- **瞬时冷启**：[`MainActivity.kt`](../app/src/main/kotlin/app/MainActivity.kt) 在 `attachBaseContext()` 中通过 `AppSettingsPreferences.loadBootstrapModes()` 仅读取语言与深浅色两个整型键（避免阻塞解析完整配置），并在 Android 12+ `onCreate()` 中立即移除系统 Splash 退出动画，配合 `values-v31/styles.xml` 的 `windowSplashScreenAnimationDuration = 0` 消除开屏停顿。

### 3.3 1Hz 遥测叶子隔离与状态切片

- [`DashboardPage.kt`](../app/src/main/kotlin/features/mihomo/DashboardPage.kt) 将随时间每秒跳动的数据隔离在独立叶子 Composable 中：
  - `DvaReactorUptimeLine`：隔离运行计时跳动，不触发外层 `DvaCoreReactorCard` 重组；
  - `HomeCompactSpeedBentoTile` 与 `HomeCompactTelemetryStrip`：通过 `.sample(HomeUiSampleIntervalMillis.milliseconds)` 与 `.distinctUntilChanged()` 以 1Hz 节流订阅，不触碰静态模式按钮、分流瓷砖或订阅卡；
- [`AppStateSlices.kt`](../app/src/main/kotlin/app/AppStateSlices.kt) 提供 `collectAppChromeState()`、`collectHomeScaffoldState()`、`collectProxyRunning()` 等细粒度 `@Immutable` 切片，避免无关设置变动引发根界面大范围重组。

### 3.4 5 栏 `DvaBottomDock` 与 `DvaVisuals.kt` 零分配绘制

- [`MainDestination.kt`](../app/src/main/kotlin/app/navigation/MainDestination.kt) 与 [`AppContent.kt`](../app/src/main/kotlin/app/AppContent.kt) 将顶层导航重构为 5 个一级入口：`总览 (Home)`、`应用分流 (AppRouting)`、`节点 (Proxies)`、`配置 (Configurations)`、`设置 (Settings)`，由全宽边缘贴合的 `DvaBottomDock` 承载；
- [`DvaVisuals.kt`](../app/src/main/kotlin/ui/theme/DvaVisuals.kt) 提供 5 枚通过 `by lazy` 一次性构建复用的 D.Va / MEKA 主题 `ImageVector`（`DvaBunnyIcon`、`DvaMicroMissilesRouteIcon`、`DvaBoostersNodeIcon`、`DvaMekaVaultIcon`、`DvaHeadsetSettingsIcon`），所有装饰效果（`dvaMekaHeroDecoration`、`dvaUltChargeRing`、`dvaCardBorder`、`dvaTopBeam`、`dvaLeadingStatusBar`、`DvaCheekMarks`）均严格使用 `drawWithCache` 预缓存 `Path`、`Brush` 与 `Stroke`，做到**绘制帧零堆对象分配、零无限空转动画**。

---

## 4. 构建与测试方法

### 4.1 环境要求

| 工具 / 组件 | 版本要求与说明 |
| --- | --- |
| **JDK** | Gradle Wrapper 为 `9.9.3`，已启用 `org.gradle.toolchains.foojay-resolver-convention`。`BuildConfig.kt` 与 `buildSrc/build.gradle.kts` 当前固定 **`JVM_VERSION = 26` / `jvmToolchain(26)`**；建议使用 **JDK 21+** 启动 Gradle（由 Foojay 自动拉取匹配的 JDK 26 工具链）或直接本地安装 JDK 26。 |
| **Android SDK** | 需通过 SDK Manager 安装与 `ProjectConfig` 对齐的 Compile/Target SDK **`37`（minor `2`）**、Build-Tools **`37.0.0`**（最低运行要求 `minSdk = 26`，即 Android 8.0+）。 |
| **Android NDK** | 固定版本 **`30.0.16248370`**（定义于 `ProjectConfig.NDK_VERSION`，用于编译原生子模块）。 |
| **Git Submodules** | 克隆仓库后必须先初始化全部原生子模块，否则原生构建任务无法运行。 |

> **原生子模块版本同步说明**：构建原生模块（`:asteriskd`、`:bpf2socks`、`:bpfmatcher`、`:enhance`、`:hevtun`）时，`buildSrc/src/main/kotlin/SyncGitSubmoduleVersionTask.kt` 会自动检查子模块工作区是否洁净，并将其检出至 `BuildConfig.kt` 固定的 tag 版本。若子模块内残留未提交修改，同步任务会直接报错中断——请保持子模块工作树干净。

### 4.2 初始化与构建命令

#### 1. 克隆并初始化子模块

```bash
git clone https://github.com/Dva-NO1/DvaMeta.git
cd DvaMeta
git submodule update --init --recursive
```

#### 2. 运行单元测试（含 31 项应用分流专项测试）

Windows (PowerShell)：

```powershell
# 运行全部 JVM 单元测试
.\gradlew.bat :app:test

# 仅运行 Debug 变体单元测试（含 MihomoAppRoutingTest 全部 31 项用例）
.\gradlew.bat :app:testDebugUnitTest
```

macOS / Linux：

```bash
./gradlew :app:test
./gradlew :app:testDebugUnitTest
```

#### 3. 运行 Android Lint 静态检查

```powershell
# Windows
.\gradlew.bat :app:lintDebug
```

```bash
# macOS / Linux
./gradlew :app:lintDebug
```

#### 4. 构建发布包 (`dvaRelease`) 与调试包 (`debug`)

```powershell
# 构建 DvaMeta 发布优化版 APK（R8 Full Mode + ABI 分包 + Universal 全架构包）
.\gradlew.bat :app:assembleDvaRelease

# 如需仅构建 Debug 开发包
.\gradlew.bat :app:assembleDebug

# 如需切换打包 Meow 核心（默认 -Pcore=mihomo）
.\gradlew.bat :app:assembleDvaRelease -Pcore=meow
```

macOS / Linux 将 `.\gradlew.bat` 替换为 `./gradlew` 即可。

### 4.3 APK 产物路径与验证方法

执行 `:app:assembleDvaRelease` 成功后，APK 产物输出在 `app/build/outputs/apk/dvaRelease/` 目录下：

- `app/build/outputs/apk/dvaRelease/app-arm64-v8a-dvaRelease.apk`（主流 64 位真机推荐）
- `app/build/outputs/apk/dvaRelease/app-universal-dvaRelease.apk`（全架构通用）
- `app/build/outputs/apk/dvaRelease/app-armeabi-v7a-dvaRelease.apk`
- `app/build/outputs/apk/dvaRelease/app-x86-dvaRelease.apk`
- `app/build/outputs/apk/dvaRelease/app-x86_64-dvaRelease.apk`

#### 安装与实机验证建议

```bash
# 1. 安装到测试机（包名 org.asterisk.zcc.ameta.debug，不覆盖原版）
adb install -r app/build/outputs/apk/dvaRelease/app-arm64-v8a-dvaRelease.apk

# 2. 验证包名与版本元数据
adb shell dumpsys package org.asterisk.zcc.ameta.debug | grep -E "versionName|versionCode"
```

跨配置应用分流冒烟验证清单（使用测试配置示例，切勿在仓库提交真实订阅）：

1. 导入两份测试配置（例如 `美国配置` 与 `日本配置`，分别包含测试节点 `us-node-01`、`jp-node-01`）；
2. 选中 `美国配置` 为当前生效配置，以 VPN Service 免 ROOT 模式启动代理；
3. 进入底部 **`应用分流`** 板块 → 添加目标测试应用 → 在跨配置节点选择器中选中 `日本配置` 下的 `jp-node-01` 并保存；
4. 点击右上角 **预览** 确认生成 `PROCESS-NAME,<测试应用包名>,__app_route_p<id>_jp-node-01`，且代理保持运行完成热重载；
5. 打开 `总览` → `连接监控` 或访问测试域名（如 `example.com`），核实该测试应用流量经 `jp-node-01` 出口，而未配置分流的其余应用继续走 `美国配置` 原有出口且原配置节点列表无外部节点混入；
6. 删除外部测试配置 `日本配置` 后回到应用分流页，核实失效规则被安全跳过并标红提示，核心运行不报错。
