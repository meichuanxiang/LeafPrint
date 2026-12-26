# 开发与测试

## 环境

使用 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、Platform Tools。项目固定 Gradle 8.10.2 和 Android Gradle Plugin 8.8.2。首次构建须能访问 Gradle、Google Maven 和 Maven Central。应用的运行时类路径不依赖第三方 SDK。

~~~bash
./gradlew protocolTests :app:lintDebug :app:assembleDebug :app:assembleRelease
~~~

Windows 用 <code>.\gradlew.bat</code> 代替 <code>./gradlew</code>。调试包可与发布包并存。发布构建产出 <code>app/build/outputs/apk/release/app-release-unsigned.apk</code>，须用你自己的密钥签名后安装。可使用 Android Studio 的 Generate Signed Bundle / APK。不要把密钥、口令或本机路径写入版本库。

## 目录

| 位置 | 内容 |
|---|---|
| app/src/main/java/io/github/meichuanxiang/leafprint | Java 源码 |
| Main、Photos、Docs、ExamCrop、Illustrated | 文件入口、图像处理、文字和试卷排版 |
| DeviceBinding、DeviceDiscovery | 设备发现、身份确认和更换 |
| PrintRun、Direct、Raster | 直打界面、IPP 请求、PWG 编码 |
| Flatbed、Escl、ScanPdf | 扫描流程、eSCL 请求、多页 PDF 封装 |
| Cloud | 可选的 DeepSeek 上传与本机密钥管理 |
| tests | 脱离 Android UI 的 JVM 回归测试 |

## 如何验证改动

- <code>protocolTests</code> 使用合成数据，检查设备身份、地址限制、六组质量与颜色组合、IPP 验证和提交参数的一致性、JPEG 合成 PDF 的交叉引用表，以及多页 PWG 的逐像素解码。
- 打开「试卷扫描 → 体验示例试卷」，验证角点调整、黑白增强、预览及 PDF 导出。通过「图文排版示例（离线）」测试插图，无需上传。
- 用多页 PDF 检查整份默认勾选和当前页模式。连接设备时优先选择「只验证」。只有明确准备好纸墨时才实际提交。
- 设备测试请区分能力查询、无纸验证、任务接收、实际出纸。用虚构数据重现问题，避免提交含真实姓名或设备信息的样本。

提交改动时说明行为变化、测试环境和结果。Java 代码按 google-java-format 的默认风格排版。保持云端处理可选、密钥留在本机，不在不确定提交结果时自动重试。
