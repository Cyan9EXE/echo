# Echo(回声)

原生 Android(Kotlin + Compose)DeepSeek 客户端:导入官方历史会话(从deepseek网页版/app获得的deepseek_data-yyyy-mm-dd.zip),逐会话复活超 7 天未活跃对话;直接走你自己写进去的apiKey,无任何中转服务器.也可以导入Deepseek对话,转成Claude兼容格式,Claude格式可以直接导入Gemini app

## 下载

- [GitHub Releases](https://github.com/Cyan9EXE/echo/releases)(APK,minSdk 26 / targetSdk 35,V2 + V3 签名)

## 功能

- **历史导入**:支持官方导出 ZIP,按消息链还原当前分支并去重合并.
- **逐会话复活**:失效会话可选完整原文,或本机生成"前部摘要 + 后部原文".
- **对话体验**:流式输出,思考折叠,停止 / 重试 / 复制 / 朗读,联网搜索;支持 8K–64K 输出.
- **极简外观**:日间 / 夜间 / 暖黄 / 淡绿 × 六强调色;支持日/夜/自定义底色与扁平旋钮调节.
- **导出与隐私**:支持 Markdown / ZIP 导出与费用估算;API Key 经 Android Keystore(AES-256-GCM)加密仅存本机.

## 构建

需要 JDK 17 与 Android SDK 35:

```bash
./gradlew :app:assembleRelease -x lintVitalAnalyzeRelease -x lintVitalRelease
```

## 文档

- [ARCHITECTURE.md](ARCHITECTURE.md) · [docs/protocol-compat.md](docs/protocol-compat.md) · [CONTRIBUTING.md](CONTRIBUTING.md)

## 许可

代码采用 MIT 协议(见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)).Echo / 回声 名称,图标与视觉资产保留所有权利.

## 声明

部分代码由Gemini 4 Neon 与 Deepseek-V4.1Flash生成,第三方客户端与Deepseek官方无任何隶属关系.

关于"相关历史会话",app中的答疑专区可以帮助你获得该文件.
