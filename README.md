# LinguaLive Android（全离线内置语音包通用版）

原生 Android 中 / 俄 / 英自动同声传译 App（Kotlin + Jetpack Compose + 内置 Sherpa-ONNX Whisper 三语离线语音包 + 内置 OPUS-MT 离线翻译包 + 云端 Gemini / DeepSeek 双引擎）。

## 核心特点
- **100% 全离线一体化 `.apk`（全安卓品牌通用，零谷歌服务依赖）**：
  - 内置 **Whisper-base (int8)** 离线三语语音识别模型（自动识别中文 / 俄语 / 英语）。
  - 内置 **OPUS-MT (int8)** 离线神经机器翻译引擎（支持 `中↔俄`、`中↔英`、`俄↔英` 断网互译）。
  - 华为 / 小米 / OPPO / vivo / 三星等全安卓机型直接点 `.apk` 永久安装，无需 7 天续签，装完开飞行模式即可使用。
- **1:1 复刻 iPhone 版界面与功能**：
  - 四大页面：听译、面对面双向对话（含 180° 上下分屏）、文本快译/精翻、设置。
  - 纯白浅色主题 + 纯黑 + 4 款暗调渐变 + 自定义相册聊天背景。
  - 支持顶部一键切换 **本地离线** / **云端 Gemini 3.8 Flash / 3.5 Lite / DeepSeek**，以及单句 **✨ 精修**。

## 云端自动编译打包（免费，GitHub Actions）
推送到 GitHub 后，`Build Android Offline APK` 会自动在免费 Ubuntu 云端下载并校验全部离线模型、编译签名发布版 `.apk`，并自动发布到仓库 **Releases** 页面直接下载安装。
