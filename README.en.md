# LeafPrint · 小叶打印

An Android app for preparing A4 PDFs, printing over a home network and scanning from a flatbed. The current UI is in Simplified Chinese. Android 9 or newer is required.

**[Download the APK](https://github.com/meichuanxiang/LeafPrint/releases/latest)** · [中文说明](README.md) · [MIT license](LICENSE)

## Try it without a printer

Choose **试卷扫描 → 体验示例试卷** to open the built-in example. Align the four corners, tap **校正**, then **保留原卷** to keep the original layout. Use **保存 PDF** to export the result. No account or cloud credentials are required for the local workflow.

## Select pages and print in the background

Choose **选择页码** under a multi-page preview to print all, current, odd, even or custom pages. Page numbers start at one. A range such as `1,3-4` with two copies produces pages 1, 3, 4, 1, 3, 4 in that order. Overlaps are merged. Choose 1–99 copies with **打印份数**. Selecting another document resets the choice. For system printing keep all pages and one copy to use the selection already made in the app.

Use **照片打印 → 多张照片 · 每张一页** for one photo per sheet. **网页打印 → 分页预览** converts the loaded static web view into A4 pages. Page boundaries may cut through a line or image.

Direct printing and confirmed DeepSeek uploads can continue when you switch apps. The panel separates preparation, upload and waiting for confirmation. Notifications are optional. Return to the app to review the result. Avoid force-stopping a running job. An interrupted upload is never resubmitted automatically.

## Print several sheets from one photo

Choose **照片打印 → 单张照片**. Use **− / +** under the preview, or tap the number in **打印张数** to enter 1–99 sheets. This also works with single-page PDFs and single-page photo layouts. Opening another file resets the count to one. Saving a PDF keeps the original document unchanged.

For system printing, select all pages, one-sided printing and **one copy**. A selection of three sheets already produces three pages in the Android print preview. Direct printing sends those pages in one job.

## Print and scan

- **System print** uses Android's installed print services. Use this for duplex, copies and page ranges where supported.
- **Direct print** sends a single, multi-page PWG Raster document over IPP. Choose **查找或更换打印机**, check the address, model and device identifier, then confirm the binding. In the preview, **局域网直打 → 只验证** validates attributes and builds the job locally without submitting the document. Direct jobs are simplex A4. The job contains the selected pages in collated order.
- **Flatbed scan** requires the same device to expose IPP and eSCL. Successive JPEG pages can be saved as one PDF.
- **Local tools** include photo sheets, perspective correction, grayscale enhancement and text extraction from Office Open XML files. Convert to PDF first if Office formatting matters.

IPP and eSCL connections are unencrypted. Use a trusted network. UUID matching helps prevent accidental delivery to another device but does not authenticate the printer. The first public release was checked against the HP DeskJet 6078 using read-only capabilities and IPP Validate-Job. No physical print speed claim is made.

CamScanner is an optional external application. A user-provided DeepSeek key is required only for cloud-assisted transcription. Confirming an upload sends the selected image to DeepSeek and may incur charges. Check figures and numbers before printing. See [privacy notes](PRIVACY.md).

## Build

Use JDK 17, Android SDK Platform 35, Build Tools 35.0.0 and Platform Tools. Configure ANDROID_HOME or open the root in Android Studio.

~~~bash
./gradlew protocolTests :app:lintDebug :app:assembleDebug
~~~

On Windows use <code>.\gradlew.bat</code>. The debug APK is under <code>app/build/outputs/apk/debug/</code>. Tests generate synthetic data locally and need no printer or cloud account. Never commit local keys, real documents or printer identifiers.
