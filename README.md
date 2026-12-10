# DvaMeta

> **基于 [AsteriskMETA](https://github.com/Asterisk4Magisk/AsteriskMETA) 的应用分流增强版** · [发布版本与 APK 下载 (Releases)](https://github.com/Dva-NO1/DvaMeta/releases) · [更新日志 (CHANGELOG.md)](CHANGELOG.md) · [开发者文档 (docs/DEVELOPMENT.md)](docs/DEVELOPMENT.md) · [GPL-3.0 License](LICENSE)

**DvaMeta** 是一款基于开源项目 [AsteriskMETA](https://github.com/Asterisk4Magisk/AsteriskMETA) 深度增强的 Android Mihomo (Clash.Meta) 客户端。它在完整保留上游免 ROOT VPN Service 与多种 ROOT 代理核心能力的基础上，彻底打通了**跨配置文件的应用级精细分流**，并结合 **R8 全量发布优化** 与 **Overwatch D.Va MEKA 独立 5 栏视觉交互**，让多地区节点分流既能做到“按应用随心指定”，又能保证日常使用的流畅与顺手。

---

## 解决什么痛点

在多机场、多地区订阅并存的日常使用中，原版客户端的应用分流一直存在一个结构性限制：

| 对比维度 | 原版客户端痛点 | DvaMeta 的解法 |
| --- | --- | --- |
| **分流目标范围** | 应用分流被锁死在**当前单个配置文件**内，节点选择器只能选当前配置自己的策略组或节点。 | 节点选择器**聚合打通全部已导入配置**，按配置分组展示所有策略组、具体节点以及内置 `DIRECT` / `REJECT`。 |
| **跨地区精细分流** | 想要「默认全局走 `美国配置`，单个应用（例如 Bybit）单独走 `日本配置` 的某个节点」，或「不同应用各走不同订阅里的任意节点」，在结构上无法实现——只能手写超大合并配置或反复切换整套配置。 | 选中其他配置的任意节点或策略组后，运行时**自动合并进当前运行配置并真正生效**，支持递归拉取子策略组、`dialer-proxy` 与 `proxy-providers` 依赖。 |
| **默认流量隔离** | 手动合并多套配置极易把外部节点混进原有测速组/自动选择组，污染全局节点选择。 | 通过确定性命名空间与双向 `include-all*` 隔离机制，**未指定分流的应用继续沿用当前配置原有的节点与规则，零污染、不受任何影响**。 |
| **操作入口与维护** | 规则散落在深层菜单，外部订阅更新或节点失效时容易引起配置重载报错。 | 提供底栏/首页/配置卡多处 **1 键直达** 入口；外部配置更新自动触发热重载，来源配置删除或节点失效时安全跳过并标红提示，不导致核心崩溃。 |

```mermaid
flowchart LR
    APP_A["指定应用 A（例如 Bybit）"] -->|"PROCESS-NAME 优先匹配"| MERGE["运行时跨配置合并引擎\n命名空间隔离 + 依赖自动补齐"]
    MERGE --> JP["日本配置 · jp-node-01\n（任意其他已导入配置的节点/策略组）"]
    APP_B["其他未指定应用"] -->|"继续沿用当前配置原有规则"| US["美国配置（当前生效配置）\n默认全局节点与策略组不受影响"]
```

---

## 核心特性

- **跨配置应用分流（Cross-Profile App Routing）**：
  - 节点选择器聚合呈现**全部已导入配置**的策略组、具体节点与内置策略（`DIRECT` 直连 / `REJECT` 拦截），支持关键词实时搜索筛选。
  - 运行时自动将跨配置目标安全合入当前运行配置（自动处理命名冲突、隐藏外部临时分组、双向隔离 `include-all*`），未单独配置的应用完全保持当前配置原有路由。
  - 支持拖拽调整规则优先级、单条规则独立启停、添加备注，以及随时点击右上角预览最终生效的 `PROCESS-NAME` 规则与跳过诊断。
  - 修改分流规则或同步被引用外部订阅后，后台自动防抖热重载至运行中的核心，无需手动重启开关。
- **Overwatch D.Va MEKA 5 栏独立视觉交互**：
  - 独立 5 栏底部 MEKA 控制台（`总览` / `应用分流` / `节点` / `配置` / `设置`）与 5 枚定制矢量图标。
  - 首页 MEKA 核心反应堆一键启停、模式切换、`应用分流` 实时预览瓷砖与 1Hz 低开销遥测条。
- **R8 全量优化与流畅度改造**：
  - 发布包采用 `dvaRelease` 变体（开启 R8 Full Mode 代码压缩优化与资源裁剪，关闭调试开销）。
  - 移除每帧 GPU 实时模糊（Haze）与冗长开屏动画，1Hz 高频遥测隔离至叶子组件，滑屏与切页轻快跟手。
- **完整保留上游代理核心能力**：
  - 免 ROOT **VPN Service** 模式开箱即用；同时保留上游的 TPROXY / TUN / TUN2SOCKS / BPF2SOCKS（ROOT）模式、订阅定时更新、规则覆写/脚本覆写、连接监控、核心日志与广播控制。

---

## 使用方法

> **前提提示**：请先在 `配置` 页导入至少 1 个配置（如需跨配置分流，导入多个配置即可，例如 `美国配置` 与 `日本配置`），并确保首页路由模式处于 **规则模式（Rule）**，且当前配置未开启「原始配置模式（Raw）」。

### 1. 配置跨配置应用分流（完整路径）

1. 打开底部导航栏 **`配置`**，选中你想作为日常默认的生效配置（例如 `美国配置`）。
2. 点击该配置卡片右上角的 **`⋮`** 菜单 → 选择 **`应用分流`**。
3. 点击右下角 **`添加应用分流`**（空列表时可直接点击页面按钮），在已安装应用列表中搜索并选中目标应用（例如 Bybit；如需选择系统应用可勾选「显示系统应用」）。
4. 在节点选择器中，你可以直接浏览**当前配置**及**所有其他已导入配置**（按配置名称分组展示 `策略组` 与 `具体节点`，底部提供 `DIRECT` / `REJECT`），选中目标节点（例如 `日本配置` 下的 `jp-node-01` 或其策略组）。
5. 点击保存即可生效：若代理正在运行，DvaMeta 会在约 2 秒防抖后自动热重载至核心，无需手动断开重连。

### 2. 新版 1 键直达入口（针对当前生效配置）

为了减少日常调整分流规则的跳转步骤，DvaMeta 为当前生效配置提供了 3 处直达入口，点击即进入同一套实时生效的应用分流管理页：

- **底栏直达**：点击底部 5 栏导航栏第 2 项 **`应用分流`**；
- **首页瓷砖直达**：在 **`总览`** 页直接点击右侧 **`应用分流`** Bento 瓷砖（瓷砖实时展示生效规则数与前两条分流预览）；
- **配置页快捷栏直达**：在 **`配置`** 页顶部「当前生效配置」卡片的快捷栏点击 **`分流`**。

### 3. 日常管理小技巧

- **查看真实生效规则**：在应用分流页点击右上角 **预览（眼睛图标）**，可直观核对生成的 `PROCESS-NAME` 规则、跨配置条数及任何被安全跳过的失效条目。
- **拖拽排序与临时开关**：长按拖拽条目即可调整匹配优先级；每条规则自带独立开关，可随时临时停用而不必删除。
- **来源配置更新或删除**：当你更新了被引用的外部订阅（如 `日本配置`），运行中的核心会自动感知变化并重新合并生效；若来源配置被删除或目标节点已下线，该条规则会被安全跳过并在列表标红提示重新选择，不会影响其他应用或导致代理启动失败。

---

## 安装方式

### 1. 从 GitHub Releases 下载 APK

前往 [**DvaMeta Releases**](https://github.com/Dva-NO1/DvaMeta/releases) 页面下载最新版本的安装包：

| 安装包文件名 | 适用设备 | 说明 |
| --- | --- | --- |
| **`app-arm64-v8a-dvaRelease.apk`** | 主流 64 位 Android 手机（推荐） | 仅包含 `arm64-v8a` 原生库，体积更小、下载更快 |
| **`app-universal-dvaRelease.apk`** | 全架构通用（含模拟器 / 旧款 32 位设备） | 内置 `arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64` 全架构库 |

### 2. 安装与权限说明

- **系统要求**：Android 8.0（API 26）及以上。
- **免 ROOT 开箱即用**：默认使用系统 **VPN Service** 模式，安装后导入订阅、授予一次系统 VPN 权限即可直接使用，**无需 ROOT 权限**。
- **与原版共存安装**：DvaMeta 的 `dvaRelease` 发布包采用包名 `org.asterisk.zcc.ameta.debug`，可与原版 AsteriskMETA（`org.asterisk.zcc.ameta`）在同一台设备上**并存安装、数据相互独立**，方便随时对比体验。

---

## 开发与源码构建

如需了解完整的多模块构成、跨配置合并引擎的源码级实现原理、性能/UI 架构设计以及本地构建、单元测试与 Lint 校验命令，请参阅独立技术文档：

- 👉 [**开发者文档 (`docs/DEVELOPMENT.md`)**](docs/DEVELOPMENT.md)

---

## 上游关系、致谢与开源许可

### 上游关系与增量说明

**DvaMeta** 基于开源项目 [**Asterisk4Magisk/AsteriskMETA**](https://github.com/Asterisk4Magisk/AsteriskMETA)（`v1.3.3`，上游基线 commit `16663cf`）二次开发。相对上游，DvaMeta 的核心增量工作集中在：

1. **跨配置应用分流全栈引擎**：零 Room 迁移向后兼容数据模型、全配置目录聚合、带命名空间与双向 `include-all*` 隔离的运行时合并管线、覆写脚本后置保护、外部配置指纹追踪热重载及 31 项专项单元测试；
2. **交互与视觉重构**：独立 5 栏 MEKA 底部控制台（`应用分流` 升格为一级入口）、首页 MEKA 核心反应堆与分流预览瓷砖、D.Va 定制矢量图标与零分配 `drawWithCache` 视觉修饰；
3. **流畅度与发布构建优化**：新增 R8 Full Mode `dvaRelease` 变体、移除实时 `Haze` 模糊与开屏阻塞、1Hz 遥测叶子隔离。

### 致谢

衷心感谢上游项目及以下开源社区贡献者：

- [@Asterisk4Magisk/AsteriskMETA](https://github.com/Asterisk4Magisk/AsteriskMETA) — 本项目上游客户端基座
- [@MetaCubeX/mihomo](https://github.com/MetaCubeX/mihomo) — Mihomo (Clash.Meta) 代理核心
- [@Asterisk4Magisk/AndroidLibClashLite](https://github.com/Asterisk4Magisk/AndroidLibClashLite) — Android 端代理核心绑定库
- [@MetaCubeX/ClashMetaForAndroid](https://github.com/MetaCubeX/ClashMetaForAndroid) / [@heiher/hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel) / [@topjohnwu/libsu](https://github.com/topjohnwu/libsu) / [@MetaCubeX/meta-rules-dat](https://github.com/MetaCubeX/meta-rules-dat)

### 开源许可

遵守上游 AsteriskMETA 开源协议要求，本仓库主许可证保持为 [**GNU General Public License v3.0 (GPL-3.0)**](LICENSE)。
