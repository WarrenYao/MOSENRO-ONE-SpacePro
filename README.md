# MOSENRO ONE · PICO Space Pro Edition

> **「一间小办公室，一个人的公司」**  
> 基于 **PICO Spatial SDK 6.3.4**、**Kotlin** 与 **Jetpack Compose** 原生打造的全空间 3D 企业与量化决策指挥舱（PICO Space Program 2026 参赛作品）。

![MOSENRO ONE Full-Space 3D Desk](docs/screenshots/fullspace_desk.png)

## 核心理念：电脑算力 × PICO 空间操控

- **电脑端**：构建策略逻辑、管理金融数据库、运行回测框架引擎与本地多角色 AI 数字员工。
- **PICO Space Pro 端**：突破二维物理屏幕局限，以 **原生全空间 3D（`StageStyle.Mixed`）** 实现自由多窗并行、策略资金曲线 3D 物理合并对比、因子逻辑与回测协同分析、员工报告空间批注及 3D 贾维斯语音控窗。

![3D Equity Curve Merge & Comparison](docs/screenshots/equity_merge_compare.jpg)

## 核心特性（v0.11.0 当前基础版）

- **全空间 3D 三屏 + 无限 6DoF 浮窗**：支持轻点原位切换与横拉任意卡片抽离为独立 3D 浮窗，四边隐形抓取移动、全视角正对人眼（Yaw + Pitch）、双指缩放、拖入底部 3D 垃圾桶关闭。
- **多资产并行 & 双资金曲线 3D 合并**：支持在三维空间同时打开 `BTC/USDT`、`ETH/USDT`、`BNB/USDT` 等独立资产浮窗；将两条策略资金曲线浮窗在 3D 空间物理靠近，即时融合为同屏双曲线净值与回撤对比视图。
- **策略六维驾驶舱 & 因子研究**：覆盖策略逻辑、资金曲线、月度热力图、参数平原、仓位成本与空间手写备注（Spatial Ink），以及因子 5 分层收益与 Rank IC。
- **AI 员工协作 & 3D 贾维斯语音光球**：内置端侧离线中文 Vosk 语音模型与 AI 员工研报审阅流，支持在员工报告中即时写入要点备注与手写批注。
- **100% 脱敏离线开箱即用**：默认启用合成演示数据集（`ShowcaseData`），无任何真实企业数据、内网地址或密钥凭证。

## 演进路线（Next Roadmap）

1. **接入完整量化回测框架**：在 PICO 空间直接确认因子 → 一键构建回测 → 空间查看与深度分析回测结果。
2. **多角色本地 AI 员工矩阵**：AI 员工在电脑本地持续运行，沟通与因子/策略成果读取全部在 PICO 空间完成。
3. **深度 AI 大脑驱动贾维斯**：接入更强推理大模型作为贾维斯大脑，让创始人戴上眼镜只专注核心决策与分析。

## 快速构建与测试

- 环境要求：JDK 21、Android SDK 35、Gradle 8.13

```bash
# 运行全部 294 项 JUnit 单元测试
./gradlew testDebugUnitTest

# 构建 Debug APK
./gradlew assembleDebug

# 安装到 PICO Space Pro 或 SpaceOS 6.3+ 模拟器
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

详细参赛提交说明与交付物清单见 [docs/COMPETITION_SUBMISSION.md](docs/COMPETITION_SUBMISSION.md)。
