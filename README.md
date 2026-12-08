<p align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_app_logo.png" alt="学伴 StudyMate" width="128" height="128" />
</p>

<h1 align="center">学伴（StudyMate）</h1>

<p align="center">
  基于 Android Jetpack Compose 构建的独立开源课程学习与 AI 辅助客户端
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-1.0.0-2563EB?style=flat-square" alt="Version 1.0.0" />
  <img src="https://img.shields.io/badge/Package-xin.coren.studymate-0EA5E9?style=flat-square" alt="Package xin.coren.studymate" />
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(minSdk%2026)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <a href="./LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue?style=flat-square" alt="License MIT" /></a>
</p>

---

> [!IMPORTANT]
> **学伴（StudyMate）** 是一款完全独立重构与维护的开源学习辅助工具，仅用于个人学习效率提升与 Android 客户端架构、Jetpack Compose、AI 辅助工作流等技术研究交流。**严禁**将本项目用于任何商业用途、违规作弊或违法活动；任何个人或组织因使用本项目及其衍生代码所产生的一切后果与法律责任，均由使用者自行承担。

## 核心功能

### 学习任务中心
- **全量任务聚合**：一站式拉取并按截止时间排序展示课程作业、随堂练习、主题讨论、考试与近期任务。
- **WebView 直达与视口适配**：自动解析课程与任务详情直达链接，针对考试、随堂与问卷页面提供宽屏自适应缩放与整卷预览切换。
- **课程隐藏与同步**：支持隐藏指定课程并同步过滤学习任务，支持定时同步配置。

### AI 答题辅助
- **多源联网检索与识图**：支持结合题目文本与图片进行联网检索与推理，支持在底部抽屉查看搜索参考来源。
- **多题型适配与缓存**：支持单选、多选、判断、填空、简答、连线、选词填空与问卷等题型，内置逐题延迟写入与 6 小时本地结果缓存，支持手动确认提交与重填。
- **双通道配置**：支持用户自备 OpenAI 兼容 / DeepSeek API Key，也支持接入自建 `cloud-server` 网关进行统一鉴权与用量统计。

### 桌面小组件与更新
- **桌面待办小组件**：支持在桌面直接查看待完成学习任务列表、一键刷新，以及快捷跳转学习任务与 RandomQuiz 练习页。
- **GitHub Releases 自动更新**：内置基于 GitHub Releases API 的版本检测、变更日志展示、安装包流式下载、SHA-256 校验与系统安装唤起。

### 界面与账号
- **iOS 风格现代 UI**：基于 Jetpack Compose 构建，支持跟随系统 / 浅色 / 深色主题无缝切换。
- **多账号快速切换**：支持保存多个学习通账号会话并一键切换。

## 系统要求与安装

- **系统要求**：Android 8.0 及以上（`minSdk >= 26`，`arm64-v8a`），包名 `xin.coren.studymate`。
- **不支持的平台**：不支持 iOS / iPadOS 及 HarmonyOS NEXT。
- **下载安装**：前往本仓库 [Releases](https://github.com/Cooanyh/StudyMate/releases) 下载最新正式版 APK。

## 仓库目录结构

```text
StudyMate/
├── .github/workflows/
│   └── release.yml                     # Tag 触发自动构建签名 APK 并发布 GitHub Release
├── app/
│   ├── build.gradle                    # 应用构建配置（xin.coren.studymate）
│   ├── proguard-rules.pro              # R8 混淆保留规则
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/xin/coren/studymate/
│       │   ├── MainActivity.kt         # 应用主入口与 2-Tab 导航架构
│       │   ├── core/                   # 异常处理、隐藏课程管理、GitHub Releases 更新器
│       │   ├── data/
│       │   │   ├── ai/                 # AI 检索与答题核心（StudyAiHelper）
│       │   │   ├── auth/               # 会话持久化与认证客户端（StudyHttpClient）
│       │   │   ├── model/              # 数据实体与序列化模型
│       │   │   └── study/              # 课程与学习任务聚合同步（StudyTaskHelper）
│       │   ├── ui/
│       │   │   ├── components/         # 通用 iOS 风格组件、弹窗与更新卡片
│       │   │   ├── feature/
│       │   │   │   ├── auth/           # 登录与多账号切换页面
│       │   │   │   ├── quiz/           # RandomQuiz WebView 页面
│       │   │   │   ├── settings/       # 设置与关于页面
│       │   │   │   └── study/          # 学习主页、任务列表、WebView 作答与 AI 配置弹窗
│       │   │   └── theme/              # 深浅色自适应主题系统
│       │   └── widget/                 # 桌面待办小组件（Provider & Service）
│       └── res/                        # 图标、矢量资源、小组件布局与 XML 配置
├── cloud-server/                       # 可选：AI 答题云端网关与用量管理服务（Node.js 22 + SQLite）
├── gradle/                             # Gradle Wrapper 与版本目录（libs.versions.toml）
├── build.gradle
├── settings.gradle
├── LICENSE                             # MIT License
└── README.md
```

## 本地构建与自部署

### 构建 Android 客户端

1. **环境要求**：JDK 21、Android SDK（`compileSdk 37`）。
2. **签名配置（构建正式包可选）**：通过环境变量指定签名信息：
   - `STUDYMATE_KEYSTORE_PATH`
   - `STUDYMATE_KEYSTORE_PASS`
   - `STUDYMATE_KEY_ALIAS`
   - `STUDYMATE_KEY_PASS`
3. **执行构建**：

```bash
./gradlew assembleRelease
```

### 部署可选云端网关（`cloud-server`）

```bash
cd cloud-server
cp .env.example .env
# 填写 .env 中的 DEEPSEEK_API_KEY 与 ADMIN_PASSWORD 等配置
npm start
```

---

## 第三方声明与合规说明

### 1. 非官方与商标声明
- 本项目为**独立开发的非官方开源客户端工具**，与**超星集团 / 北京世纪超星信息技术发展有限责任公司**及其旗下「学习通」平台不存在任何隶属、授权、赞助或合作关系。
- 「学习通」「超星」及相关标识、名称均为其各自权利人的注册商标或知识产权，本文中提及仅用于客观描述软件兼容性与技术场景。

### 2. 第三方开源组件清单
本项目在构建与运行过程中使用了以下第三方开源库，其版权与许可条款均归各自原作者所有：

| 组件 | 用途 | 开源协议 |
| :--- | :--- | :--- |
| Jetpack Compose / AndroidX / Navigation / Core KTX | UI 渲染、导航与系统组件 | Apache-2.0 |
| Kotlin / kotlinx.serialization | 开发语言与 JSON 序列化 | Apache-2.0 |
| OkHttp | HTTP 网络通信与 Cookie 管理 | Apache-2.0 |
| Fastjson2 | 高性能 JSON 解析 | Apache-2.0 |
| Coil 3 | 图片异步加载 | Apache-2.0 |

### 3. 隐私与数据说明
- 用户的登录会话、课程任务缓存及自备 API Key 均仅保存在本地设备的应用私有目录中，不会上传至任何未经授权的第三方服务器。
- AI 答题与联网检索功能仅在用户主动触发时向用户所配置的接口发送必要的题目内容。
- 应用内版本检查仅请求 GitHub Releases 公开接口获取最新版本元数据。

### 4. 免责声明
- 本软件按「现状（AS-IS）」提供，不附带任何明示或暗示的担保。因第三方平台接口变更、网络环境异常或系统权限限制导致的功能失效，作者不保证持续可用性。
- 请遵守所在学校的教学管理规定、学术诚信规范及相关法律法规，合理使用本工具。

## 开源协议

本项目采用 **[MIT License](./LICENSE)** 开源许可证发布。
