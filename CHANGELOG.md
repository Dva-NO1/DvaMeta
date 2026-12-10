# DvaMeta 更新日志 (Changelog)

本文件记录 DvaMeta 每个发布版本的更新内容与 Bug 修复记录。完整安装包请前往 [GitHub Releases](https://github.com/Dva-NO1/DvaMeta/releases) 下载。

---

## v1.3.4 (`versionCode 648`) — 2026-12-10

重点修复 **ROOT TUN 模式局域网直连** 与 **ROOT TUN2SOCKS 模式下部分国产应用（如抖音）在 WiFi 环境中断流/刷不动** 两大核心问题，并建立版本号逐版递增规范。

### Bug 修复
1. **修复 ROOT TUN 模式内网/局域网访问全部失联（同时保证外网代理与零 DNS 泄露）**：
   - 新增私网/局域网 CIDR 集合精确扣减模块（`PrivateCidrBypass.kt`），在保留 TUN 子网、Fake-IP 地址池、用户强制代理私网段的基础上，为 ROOT TUN 模式提供路由层与规则层双层内网直连保护。
   - **路由层**：通过 Mihomo 原生 `route-exclude-address` 排除局域网与保留网段（`10.0.0.0/8`、`172.16.0.0/12`、`192.168.0.0/16`、链路本地、组播/mDNS 等），同时从路由排除中扣减当前物理网络 DNS 服务器（如路由器 `10.0.0.1/32`），使局域网 HTTP/串流/mDNS 直出 `wlan0` 且不破坏 `AutoRedirectMarkMode = false`（Android 下不使用 `route-exclude-address-set`，避免 `sing-tun` 跳过 `9010+` 规则导致外网无法代理），并确保发往路由器 53 端口的 DNS 仍进 TUN 劫持、无 DNS 泄露。
   - **规则层**：在 `dns-out` 规则之后自动前置全量私网 `IP-CIDR,...,DIRECT,no-resolve`（覆盖路由器自身的 SMB 445 等非 53 端口服务），同时不影响已有跨配置应用分流规则与外网代理。
2. **修复 ROOT TUN2SOCKS 模式下抖音等黑名单应用在 WiFi 下几乎断网（与小米 HyperOS 等 OEM `fwmark` 位冲突）**：
   - 定位并修复了 OEM 系统的 `mangle OUTPUT` 链（例如 Xiaomi HyperOS 的 `tc_limiter_OUTPUT` 写入 `CONNMARK 0x20000000/0x30000000` + 双网加速 `qcom_SLM` 对特定应用 UID 的 `RELATED,ESTABLISHED` 包执行 `CONNMARK --restore-mark`）将 `0x20000000` 恢复到 `skb->mark`，与 `asteriskd` 的路由标记 `ASTERISKD_PRIMARY_MARK = 0x20000000/0x60000000` 正面冲突，导致黑名单应用从第 2 个包起被 `ip rule` 误劫持进 `asterisk0` 丢弃的问题。
   - 新增不污染子模块的 `asteriskd` 补丁（`asteriskd/src/main/patches/0002-tun2socks-stability.patch`），在 `ASTERISK_TUN_OUTPUT` / `ASTERISK_TUN6_OUTPUT` / `ASTERISK_TPROXY*_OUTPUT` 链首部清除外部误带入的 `0x60000000` 路由位（开启应用名单增强时保留 `0x1000000` 分类位，且不触碰 OEM 与 Android `netId` 标记位）。
3. **加固 TUN2SOCKS 数据面 UDP/QUIC 与并发连接稳定性**：
   - 关闭 `hev-socks5-tunnel` 虚拟网卡 `offload`（`tso/uso/jumbo: false`）与 TCP Fast Open，提升 UDP 接收缓冲（`udp-recv-buffer-size: 2097152`、`udp-copy-buffer-nums: 32`），并放行 IPv6 `::1/128` 与 `fe80::/10` 链路本地流量。
   - 优化 `hev-flow-owner.c` / `hev-flow-metadata.c` 与 `0003-udp-resilience.patch`：增大 netlink 接收缓冲、改全量重置为精准定向清理、对瞬态 UDP 错误做容错退避，避免高并发短连接下会话群断。

### 版本与工程改进
- 应用版本号正式升级至 **`1.3.4`（`versionCode 648`）**，并在 `BuildConfig.kt` 引入 `MIN_VERSION_CODE` 保证后续每次发布严格递增。
- 新增并更新 `TunPrivateBypassAndTun2SocksTest` 单元测试覆盖私网 CIDR 扣减、路由排除、DNS 劫持顺序与分流规则隔离。

---

## v1.3.3-dva.3 (`versionCode 646`) — 2026-12-09

重点修复 **ROOT 模式（含 TUN2SOCKS）下直连/黑名单应用 DNS 劫持顺序、`cache.db` 打开超时及陈旧 DNS 缓存残留** 问题。

### Bug 修复
- **修复黑名单应用 53 端口 DNS 仍被劫持**：新增 `asteriskd/src/main/patches/0001-blacklist-dns-bypass.patch`，调整 `supervisor_xtables.c` 中端口 53 与强制代理私网段打标排在黑名单 UID 放行之前的顺序问题。
- **修复 `[CacheFile] cant open cache file: timeout` 锁超时**：Standby 预览核关闭 `store-selected` 与 `store-fake-ip`，新增 ROOT 生命周期围栏避免主进程与 ROOT 核心争抢 `cache.db`。
- **主动失效陈旧 DNS 缓存与切网动态刷新物理 DNS**：ROOT 启停、重载、黑名单变更与 WiFi ↔ 移动数据切换时自动清理 `netd` 与 Mihomo DNS/Fake-IP 缓存并刷新物理 DNS；为抖音/微信等国内媒体 CDN 补充直连 `nameserver-policy`。
- **补齐 ROOT 模式「应用分流」`DIRECT` 旁路与 Fake-IP 防护对齐**：将已启用的 `DIRECT` 应用提升进 UID 旁路并支持多用户/双开 UID 展开。

---

## v1.3.3-dva.2 (`versionCode 645`) — 2026-12-08

### Bug 修复与优化
- **修复黑名单/直连应用媒体内容加载极慢**：解决微信（公众号图片 `mmbiz.qpic.cn`）、抖音等国内应用在直连名单下图片/视频加载卡顿问题。
- **修复运行中修改黑名单不生效**：新增 650ms 防抖监听，服务运行期间调整分应用代理名单自动平滑生效。
- **修复 ROOT 黑名单 + 订阅自带 Fake-IP 黑洞超时漏洞**：关闭「覆写 DNS」时亦检测订阅内置 `fake-ip` 并安全降级为 `redir-host`。
- **修复 ROOT 模式 `"system"` DNS 失效导致的国内 CDN 落点劣化**：自动注入物理网络直连 DNS。

---

## v1.3.3-dva.1 (`versionCode 644`) — 2026-12-08

DvaMeta 首个公开版本（基于上游 [Asterisk4Magisk/AsteriskMETA](https://github.com/Asterisk4Magisk/AsteriskMETA) `v1.3.3`）。

### 核心特性
- **跨配置应用分流（Cross-Profile App Routing）**：聚合全部已导入配置的策略组与具体节点，运行时自动命名空间隔离合并、递归拉取子策略组/`dialer-proxy`/`proxy-providers` 依赖，双向隔离 `include-all*` 防止污染默认全局路由。
- **Overwatch D.Va MEKA 5 栏独立界面**：新增 5 栏 MEKA 底部控制台（`总览` / `应用分流` / `节点` / `配置` / `设置`）、D.Va 大招核心反应堆启停按键、自定义图标与多入口 1 键直达应用分流。
- **R8 全量优化与流畅度改造**：新增 `dvaRelease` R8 Full Mode 变体，移除开屏动画与高开销实时模糊，1Hz 遥测隔离至叶子组件。
