# 小叶打印 · LeafPrint

在 Android 手机上把试卷、照片和文档整理成 A4 PDF，交给系统打印，或通过家庭 Wi-Fi 直接发送到兼容的打印机。

**[下载 APK](https://github.com/meichuanxiang/LeafPrint/releases/latest)** · [自己编译](#自己编译) · [设备兼容性](docs/compatibility.md) · [隐私说明](PRIVACY.md) · [English](README.en.md)

Android 9 及以上 · 简体中文 · Java · MIT

## 先试一张，不用纸

1. 安装 Releases 里的 APK，打开 **试卷扫描 → 体验示例试卷**。
2. 拖动四角对齐纸张，按需勾选「黑白增强」，点 **校正 → 保留原卷**。
3. 预览 A4 页面，点 **保存 PDF**。这一步不需要打印机、账号或云端密钥。

看图题、几何题和复杂表格建议选「保留原卷」。想改文字时再用「AI 图文重排」，打印前可对照原图检查漏题、数字和插图。

## 一张照片打多张

打开 **照片打印 → 单张照片**。在预览下方的「打印张数」点 **＋ / −**，也可以点中间的数字直接输入 **1～99**。每页放同一张照片，换文件后恢复为 1 张。单页 PDF、排成一页的证件照和照片拼版也能这样打印，保存的 PDF 保持原页数。

- **局域网直打** 可以再改张数。点「下一步」核对总张数，或点「只验证」检查任务，无需出纸。
- **系统打印** 会把所选张数排成对应页数。例如选 3 张后预览有 3 页，请选单面、全部页面，份数保留 1 份。再选 3 份会打印 9 页。

## 两种打印方式

| | 系统打印 | 局域网直打 |
|---|---|---|
| 适合 | 手机已经能找到打印机，或需要双面、份数、指定页码 | 支持 IPP 与 PWG Raster 的打印机 |
| 入口 | 文件预览下方的「系统打印」 | 首页先「查找或更换打印机」，再从预览页选择「局域网直打」 |
| 页数 | 在系统预览中选择 | 单页可选 1～99 张，多页 PDF 默认整份，也能只打当前页 |
| 纸张与质量 | 由系统打印服务提供 | A4 单面，草稿、标准、高清或跟随设备默认，黑白或彩色 |
| 传输 | Android 打印服务 | 局域网明文 IPP，仅限可信网络 |

首次直打时，选择搜索结果或填写打印机 IPv4 地址。对照型号、地址和设备标识末八位，确认后绑定。点 **只验证** 可以检查设备是否接受参数，并在手机上准备打印数据。同一页仅编码一次，发送时在同一个任务中按张数重复。这个步骤不向打印机发送文档，也不消耗纸墨。

如果设备拒绝参数，应用会停止并提示更改设置。提交结果不明确时请先检查打印机队列，以免重复出纸。

## 还能做什么

- **平板扫描**：从支持 eSCL 的一体机读取玻璃板原稿，换页续扫并合成 PDF。
- **照片与证件**：单张或多图拼版、身份证正反面排版、一寸和二寸照片、作业灰度增强。
- **文件与分享**：接收其他应用分享的 PDF、图片或文字。支持 TXT 和 DOCX、XLSX、PPTX 的文字提取。保留 Office 版式请先导出 PDF。
- **外部扫描应用**：可打开另行安装的 CS 扫描全能王，处理后通过「分享 → PDF → 小叶打印」返回。仓库不包含该应用、其 SDK 或会员服务。
- **可选 AI**：自备 DeepSeek API Key，在手机端设置。上传前会显示预览并要求确认，可能按服务商规则收费。普通打印、扫描校正和 PDF 导出无需 API Key。

## 自己编译

安装 **JDK 17**、Android SDK **Platform 35**、**Build Tools 35.0.0** 和 Platform Tools。在 Android Studio 打开仓库根目录，或在终端设置 ANDROID_HOME 后运行下列命令。首次构建需要下载 Gradle 和 Android 构建工具依赖。

~~~bash
# macOS / Linux
./gradlew protocolTests :app:lintDebug :app:assembleDebug
~~~

~~~powershell
# Windows PowerShell
.\gradlew.bat protocolTests :app:lintDebug :app:assembleDebug
~~~

调试包在 <code>app/build/outputs/apk/debug/app-debug.apk</code>。调试版有独立的 <code>.debug</code> 包名后缀。发布构建、签名与测试方法见 [贡献指南](CONTRIBUTING.md)。

## 测试与反馈

首个公开版本验证了 HP DeskJet Plus Ink Advantage 6078 的设备识别、六组 IPP 打印参数和 eSCL 扫描能力查询。**无纸验证不能证明实际出纸速度、色彩或每个机型都兼容。** 欢迎在 [Issues](https://github.com/meichuanxiang/LeafPrint/issues) 报告其他设备的表现。请先删去 IP、设备编号、密钥和私人文档。

[更新记录](CHANGELOG.md) · [MIT 许可证](LICENSE) · [第三方说明](NOTICE.md)
