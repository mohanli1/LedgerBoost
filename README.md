# 记账增强 LedgerBoost

**把背部轻敲 / AI 键变成记账入口的 Android 小工具**（Miuix UI，包名 `com.mohanli1.ledgerboost`）。

在手机上轻敲背部或按一下 AI 键，直接打开支持的记账软件（默认 Like记账）的自动记账页，或截屏分享给记账软件识别账单，省掉「解锁 → 找 App → 点记账」的步骤。

> **来源与致敬**：静音触发的原始思路来自 [JiXiangKing80/XiaoMiBackTapHTTP](https://github.com/JiXiangKing80/XiaoMiBackTapHTTP)（MIT License，Copyright (c) 2026 JiXiangKing80）——「背部轻敲绑定静音 → 无障碍服务接收铃声广播」。本应用沿用 [QuickGesturePlus / 快捷手势+](https://github.com/mohanli1/QuickGesturePlus) 的触发链路、保活与日志实现，并改为面向记账场景的双触发 × 双动作结构。原项目版权声明与 MIT 许可条款完整保留，感谢原作者的开源工作。

## 功能

### 两种触发方式

| 方式 | 适用机型 | 原理 |
|---|---|---|
| **方式二 · 快捷方式 / 打开应用**（默认） | vivo OriginOS 等可直接把背部轻敲 / AI 键设为「打开应用」或绑定快捷方式的机型 | 系统启动本应用或快捷方式入口，执行动作后立即退出；可开启「打开应用即触发」，启动即执行并自动退出 |
| **方式一 · 静音触发** | 小米 / Redmi HyperOS、OPPO / 一加等只能把按键设为「静音」的机型 | 无障碍监听系统铃声广播，铃声变成静音 / 振动时触发，随后自动还原铃声再执行动作 |

### 两种执行动作

| 动作 | 说明 | 依赖 |
|---|---|---|
| **快捷指令**（默认） | 打开支持的记账软件的快捷指令，默认 `likejz://ai-scan`（Like记账 自动记账） | 无需无障碍，不截屏 |
| **分享截图** | 调用系统无障碍截屏接口，压缩后分享给支持的记账软件（默认 Like记账，包名 `com.zyydxs.likejz`） | 需要无障碍服务；支付 / 密码页面受系统保护无法截取 |

### 其他

- **首次启动四步引导**：触发方式 → 执行动作 → 权限检查 → 打开应用跳转与摘要；首次引导不可跳过（按返回键只能退回上一步）。
- **打开应用即触发**：带防呆设计，长按图标「设置」、从最近任务返回或从无障碍设置进入时始终显示设置页，不会误触发。
- **权限集中管理**：无障碍、勿扰、后台弹出界面、电池优化、自启动五项一键跳转并实时检测。
- **可选后台保活**：支持 Shizuku / MonetSU / Root 守护脚本（每 10 秒检查并写回无障碍开关），重启后可恢复；不授权也可按「保活」页与引导里的电池、自启动、关联启动、后台锁定步骤手动防杀后台。
- **隐藏后台多任务卡片**：可选从最近任务列表隐藏本应用，避免误划掉卡片导致无障碍被关闭；回设置请长按图标 →「设置」。
- **诊断日志**：毫秒时间戳，记录触发链路、已设置的触发方式 / 快捷指令 / 目标包名与当前导向、Like记账 跳板 / 窗口 / Toast 提示、环境与权限摘要，关于页显示最近 80 条（完整日志可复制），自动清理 7 天前日志。
- **指令 / 包名分离**：快捷指令模式只按已保存的快捷指令运行（likejz:// 固定交给 Like记账），截图模式只按已保存的目标包名运行；修改后需点「确定」生效，下方实时显示当前生效的指令与包名。
- **通知栏保活**：无需 Shizuku / Root 也能开启前台服务常驻通知，降低被系统清理的概率。
- **附带来源应用（默认关闭）**：分享截图时附带当前前台应用的包名（extra：`beecount_source_package`），供支持该字段的记账软件判断支付平台并兜底默认账户；只取包名不读屏，不申请应用列表权限，过滤系统界面 / 桌面 / 相册等，其他记账软件会忽略。
- **检查更新**：打开 App 自动检查一次，发现新版本弹窗提示（不自动更新）；也可在「关于」页手动检查。检查优先走 Gitee（国内直连），失败回退 GitHub，支持用浏览器打开发布页或 App 内下载并调起系统安装器。
- **关于页**：开源仓库（GitHub / Gitee 镜像）、MIT 协议、致谢与检查更新。
- **底部标签栏**：权限 / 触发 / 保活 / 关于移到屏幕下方，单手更好点。
- **核心功能纯本地**：配置与日志只保存在本机；申请 `INTERNET` 权限仅用于「检查更新 / 下载安装包」（访问 Gitee / GitHub Releases），除此之外不联网，不上传任何数据。

## 下载安装

- 安装包见 [GitHub Releases](https://github.com/mohanli1/LedgerBoost/releases) 或 [Gitee Releases](https://gitee.com/mohanli1/LedgerBoost/releases)，下载 `LedgerBoost-vX.Y.Z-release.apk`。
- 国内镜像仓库：[gitee.com/mohanli1/LedgerBoost](https://gitee.com/mohanli1/LedgerBoost)。
- 最低 Android 8.0（API 26），目标 API 34。
- **v1.0.9**：旧版遗留的蜜蜂记账包名配置会自动迁移到 Like记账；`likejz://` 快捷指令显式打开 Like记账，不再被其他应用抢走；2 秒内重复触发自动去重。
- **关于签名**：v1.0.8 起记账增强改用独立签名（不再与「快捷手势+」共用）。从旧版本升级需先卸载旧版再安装，原有配置会清空；v1.0.8 起同签名可直接覆盖升级。

### 校验签名

仓库根目录附有公钥证书 [`ledgerboost-cert.pem`](ledgerboost-cert.pem)（**不含私钥**）。记账增强使用独立签名，与同作者的「快捷手势+」签名不同：

```bash
apksigner verify --print-certs LedgerBoost-v1.0.9-release.apk
# 期望的证书 SHA-256：
# c610ccf9b7c57dd7d4068cb5afbbe5a9d48d42ce9865aaf3a7eece31fa30961c
```

## 使用步骤

1. 首次打开按引导选择触发方式与动作，并按提示开启需要的权限。
2. 在系统设置里把背部轻敲 / AI 键设为：
   - 方式一：设为「静音」或「切换响铃、振动和静音」；
   - 方式二：设为「打开应用」并选择「记账增强」，或在按键上绑定本应用的「立即记账」「截图记账」快捷方式。
3. 点 App 顶部「测试一次」验证链路；没反应时到「关于」页看诊断日志。
4. 开启「打开应用即触发」后，回设置页请**长按桌面图标 →「设置」**，或 系统设置 → 无障碍 → 记账增强 → 设置。

### 常见问题

- **小米 / Redmi 背部轻敲没有「打开应用」选项**：请使用方式一（静音触发）。
- **开启「打开应用即触发」后怎么进设置**：长按桌面图标 →「设置」。
- **无障碍开关是灰色的（Android 13+）**：应用信息 → 右上角 ⋮ → 允许受限设置。
- **旧版本数据**：默认目标从旧版本升级后可能仍是旧值，到目标 App / 快捷指令处点「恢复默认」即可。

## 构建

本仓库未包含 Gradle Wrapper（没有 `gradlew`），请使用本地安装的 Gradle 构建：

```bash
# 需要 JDK 17、Gradle 8.5、Android SDK（compileSdk 34）；AGP 8.2.2、Kotlin 2.0.21
gradle assembleRelease
```

签名信息放在仓库外的 `keystore.properties`（不提交）：

```properties
storeFile=ledgerboost.jks
storePassword=***
keyAlias=ledgerboost
keyPassword=***
```

## 致谢

- [XiaoMiBackTapHTTP](https://github.com/JiXiangKing80/XiaoMiBackTapHTTP) — JiXiangKing80，MIT：背部轻敲绑定静音 + 无障碍监听铃声的原始思路。
- [QuickGesturePlus / 快捷手势+](https://github.com/mohanli1/QuickGesturePlus) — 本项目的前身，沿用触发、保活、日志与界面结构。
- [Miuix for Android](https://github.com/miuix-kotlin-multiplatform/miuix) — HyperOS 风格的 Compose 组件库。
- [Shizuku](https://github.com/RikkaApps/Shizuku) — RikkaApps，Apache-2.0：可选的后台保活授权框架。
- **Like记账** — 默认适配的记账 App，感谢其开放 `likejz://ai-scan` 自动记账快捷指令。

## 开源协议

[MIT License](LICENSE)
