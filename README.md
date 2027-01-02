# MonoIcon

![README 浏览次数](https://komarev.com/ghpvc/?username=Jerrey-liang-MonoIcon&label=++++浏览次数++++&color=007ec6)
[![主仓库和 LSPosed 仓库的总下载次数](https://raw.githubusercontent.com/Jerrey-liang/MonoIcon/stats/stats.svg)](https://github.com/Jerrey-liang/MonoIcon/tree/stats "主仓库和 LSPosed 仓库的发布附件下载次数合计，每 10 分钟统计一次")

为 HyperOS 应用换上随壁纸配色或自定义配色的单色图标。

- [下载最新版](https://github.com/Jerrey-liang/MonoIcon/releases/latest)
- [LSPosed 仓库](https://github.com/Xposed-Modules-Repo/com.jerrey.monoicon/releases)
- [反馈问题](https://github.com/Jerrey-liang/MonoIcon/issues/new/choose)
- [English](#english)

**2.9.0** 支持分别调整浅色和深色图标的前景与背景。游戏、中国大陆应用和其他应用可以各用一套图标来源顺序。新增图案镂空，内置 Lawnicons 图案增至 652 张。

使用 **HyperOS 4** 的用户请在升级后重启一次手机，让固定在系统桌面的小米云服务和云盘快捷方式也能跟随图标配色。

## 功能

- 从桌面壁纸取色或自选种子色，提供九种配色风格，跟随系统明暗模式。
- 实时预览图标圆角和大小。使用 HyperOS 预置图标或 MonoIcon 生成的图标时，还能调整图案圆角和白边。
- 在「应用图标定制」中，把「HyperOS 预置图标」筛选为「有」，即可找到有两套原图的应用。打开应用，选择「应用原图」或「HyperOS 预置图标」直接生成图标。选回「自动选择」可恢复之前的来源优先级。
- 在「图标来源优先级」中，每组都能单独开关来源、拖动排序。只有「游戏」默认启用 Lawnicons 3，另外两组默认将它关闭并放在末尾。
  - 「游戏」适用于所有地区，默认先用 Lawnicons 3。没有对应图案时，依次尝试 Perfect Icons、HyperOS 预置图标、应用原生和 MonoIcon 生成。
  - 「中国大陆应用」默认优先使用 Perfect Icons，找不到合适的图案时依次尝试 HyperOS 预置图标、应用原生和 MonoIcon 生成。
  - 「其他应用」默认依次尝试 HyperOS 预置图标、应用原生、Perfect Icons 和 MonoIcon 生成。升级后沿用已保存的全局顺序。
- MonoIcon 先根据系统标记和内置包名清单识别游戏，再为其余应用判断地区。单个应用已设置的顺序优先。要单独调整，请关闭该应用的「使用全局优先级」。
- MonoIcon 会尝试去除原图的底色，保留图案的渐变、高光和阴影。
- 在「图标样式」打开「图案镂空」，选择让壁纸或图标底色透过图案显示。该选项默认关闭，也可为单个应用设置。
  - 全局首次开启时默认选择「图标底色」中的「纯色填充」，已有选择会保留。纯色填充用前景色填充图案，用图标底色显示细节。仅适用于 MonoIcon 为非系统应用生成的图标，笔记、天气等可卸载的系统预装工具也不适用。效果因应用而异，符合条件但显示不佳时，请[提交 Issue](https://github.com/Jerrey-liang/MonoIcon/issues/new?template=02-icon.yml)。
  - 「内描边」保留图案内侧的轮廓，让中心透出底色。
  - 「半透明」可调节图案透明度，默认 50%。调到 0% 时图案完全不透明，调到 100% 时只显示图标底色。

## 使用前确认

需要 Android 15 或更高版本、arm64 设备、Root 权限和支持 API 102 的 LSPosed。

HyperOS 3 使用 Java 桌面的图标处理。HyperOS 4 在 Android 主用户下同步系统主题图标。若当前主题提供单应用静态大图标，且桌面正在使用，MonoIcon 也可为 2×1、1×2 和 2×2 图标换色。动态大图标和应用配对图标保留原主题样式。

## 安装与使用

1. 从发布页下载并安装 APK。
2. 在 LSPosed 中启用 MonoIcon。HyperOS 4 勾选「系统界面」和「系统框架」，首次启用「系统框架」后重启手机。HyperOS 3 勾选「系统桌面」和「系统界面」。
3. 打开 MonoIcon，按 Root 管理器提示授权。「启用模块」默认开启。需要重新加载桌面和系统界面时，可使用右上角的重启菜单。HyperOS 4 选择「重启桌面和系统界面」，HyperOS 3 选择「重启作用域」。
4. 在「图标样式」选择配色和形状。系统切换深浅色时，桌面图标会自动更新，无需打开 MonoIcon。HyperOS 4 还可在主页点「刷新桌面图标」，在「运行诊断」查看同步状态。

Perfect Icons 已内置在 APK 中，首次使用即可离线加载，无需上传应用包名。对已收录的应用，可用固定图案替换带有活动角标或促销文字的图标。MonoIcon 会将图案居中、统一留白，并根据深浅色模式调整明暗。如果图案缺失或不可用，会继续尝试下一来源。所有来源都不可用时保留应用原图。[Perfect Icons 项目](https://github.com/pzcn/Perfect-Icons-Completion-Project)

在「图标样式」打开「取色来源」。壁纸取色可选「仅系统取色」（默认）、「系统优先」或「仅 Root 计算」。「系统优先」在系统未提供颜色时会使用 Root 读取壁纸并计算颜色。

选择「自定义取色」，用取色盘选种子色，再点浅色或深色图标的「前景」或「背景」色块单独调整。点「恢复自动配色」只还原当前颜色。更换种子色会重置全部四种颜色，点「保存」后生效。

所有来源都可选择「图标配色引擎」。Material 2025（默认）和 Material 3（MD3）根据种子色生成配色。「Android 壁纸取色」在 Root 读取壁纸时使用 Android 算法提取种子色，在其他情况下直接使用系统或自选的种子色，均由 Material 2025 生成配色。

HyperOS 3 可在「模块设置」的「实验功能」中单独开启「优化应用抽屉滚动」和「搜索推荐图标」。两项默认关闭，改动后请重启系统桌面。预生成图标会增加内存占用。

在「模块设置」打开「隐藏桌面图标」即可隐藏 MonoIcon 自己的图标。要恢复图标，从 LSPosed 的模块列表打开 MonoIcon，再关闭开关。首次安装时若桌面还没有图标，可从 LSPosed 打开一次。

要切换到日语界面，可在「模块设置」的「语言」中选择「日本語」。感谢 @fitudao3788 提供[日语翻译](https://github.com/Jerrey-liang/MonoIcon/pull/5)。

如果 HyperOS 要求授权读取已安装应用列表，请在「图标样式」中授权后使用「应用图标定制」。

## 刷新和日志

HyperOS 4 的「刷新桌面图标」会重新生成所有可见桌面应用的 PNG。日常扫描仍会复用未变更的图标。在「运行诊断」中刷新可核对归档和图标模式。若有未完成的手动请求，系统会重试。诊断区分上次运行、本次同步和仅检查归档的结果。归档已应用并不能证明桌面已经重新加载。

「模块设置 → 详细运行日志」默认开启。复现一次问题后，选择「发送日志 → 保存日志」，按同一批次的 `sync=` 查找渲染来源、缓存、Root 归档、系统刷新和失败阶段。日志保留在应用私有目录，最多两份，每份约 4 MiB。导出也会尝试收集正在运行的 Hook 进程的近期日志。文件可能包含包名、组件名和异常堆栈，分享前请检查。关闭详细日志后仍会记录基本状态和错误。应用启动时的 GitHub 版本检查独立于离线图标。

## 已知限制与排查

- 使用 HyperOS 预置图标时，日历显示日期和星期，时钟指针跟随本地时间，小尺寸下用粗刻度代替数字。天气在云朵内显示气温，没有读数时只保留太阳和云朵。桌面不支持动态显示时会使用静态图标。
- 更换大图标形状后，若仍显示旧样式，可重启桌面。
- 在 HyperOS 4 上卸载 MonoIcon 或在 LSPosed 停用它前，先在 MonoIcon 内关闭「启用模块」，保持 Root 授权并等待「运行诊断」显示主题图标已恢复。若已经卸载，可在 HyperOS「主题」中重新应用图标主题。
- 在 HyperOS 4 上切换系统主题后，若同步暂停，可在「运行诊断」选择「在当前主题上应用 MonoIcon」。如果系统移除了图标主题且仍有有效备份，可选「恢复原主题图标」。从早期使用 NativeHook 的版本升级后，请重启一次手机。
- HyperOS 4 通过「系统框架」为主用户固定在系统桌面的小米云服务和云盘快捷方式换色。联系人、对话和文档快捷方式保留原图。
- 选定的取色来源无法提供壁纸颜色时，使用默认配色。动态壁纸的当前画面不可用时，预览会使用同一壁纸的上次画面或缩略图。没有可用图片时，显示默认背景。
- 图标没有变化时，检查 LSPosed 作用域、Root 授权和「启用模块」。在 HyperOS 4 上，若同步失败，可在「运行诊断」的「系统主题图标」下查看同步阶段，长按原因可复制。
- HyperOS 3 桌面启动失败时，启动保护可能自动停用模块。要重试，在主页重新开启「启用模块」，再点「重启作用域」。

反馈时请附上机型、系统版本、桌面版本、MonoIcon 和 LSPosed 版本、复现步骤及实际表现。若涉及 HyperOS 4 同步，请附上诊断中的同步阶段和原因。若涉及大图标，也请注明图标尺寸和系统主题。 [反馈问题](https://github.com/Jerrey-liang/MonoIcon/issues/new/choose)

## 构建未签名的 Debug APK

使用 JDK 21 和项目指定的 Android SDK、NDK 与 CMake，运行 `bash gradlew -Pmonoicon.unsignedDebug=true :app:assembleDebug`。输出文件为 `app/build/outputs/apk/debug/app-debug-unsigned.apk`。安装前需自行签名，覆盖已有安装时需使用相同的签名证书。省略该参数时保留默认的 Debug 签名。

## 许可

MonoIcon 采用 **GPL-3.0-or-later**。 [项目许可声明](docs/LICENSE) [许可证全文](LICENSE) [第三方许可与署名](docs/THIRD_PARTY_NOTICES.md)

---

## English

MonoIcon gives HyperOS apps monochrome icons that match your wallpaper or a colour you choose.

- [Download](https://github.com/Jerrey-liang/MonoIcon/releases/latest)
- [LSPosed repository](https://github.com/Xposed-Modules-Repo/com.jerrey.monoicon/releases)
- [Report an issue](https://github.com/Jerrey-liang/MonoIcon/issues/new/choose)

**Version 2.9.0** lets you adjust foreground and background colours separately for light and dark mode. Games, mainland Chinese apps and other apps can each use a different icon source order. You can now cut out artwork, and the bundled Lawnicons collection has grown to 652 designs.

**Upgrading on HyperOS 4?** Reboot once after updating so that pinned Xiaomi Cloud and Mi Drive shortcuts on the system launcher can use your icon colours.

### Features

- Pick a seed colour or use colours from your home wallpaper. Choose from nine styles that adapt to system light and dark modes.
- Preview icon corners and size as you adjust them. You can also adjust artwork roundness and padding for HyperOS stock icons and icons generated by MonoIcon.
- In **App icon customization**, set the **HyperOS stock icon** filter to **Available**. Open an app and select **Original app icon** or **HyperOS stock icon** to generate an icon from that image. Select **Automatic** to restore your previous source priority.
- In **Icon source priority**, enable and reorder sources for each group independently. Lawnicons 3 is on by default for **Games** and off at the end of the other two lists.
  - **Games** covers all regions. It tries Lawnicons 3 first, followed by Perfect Icons, HyperOS stock icons, app-provided themed icons and MonoIcon generation.
  - **Mainland China** tries Perfect Icons first, followed by HyperOS stock icons, app-provided themed icons and MonoIcon generation.
  - **Other apps** tries HyperOS stock icons, app-provided themed icons, Perfect Icons and MonoIcon generation. Updates keep your saved global order for this group.
- MonoIcon checks Android's game classification and a built-in list of package names before grouping other apps by region. An app's custom order takes precedence. Turn off **Use global priority** for that app to edit its order.
- MonoIcon can remove the original background while keeping gradients, highlights and shadows.
- Turn on **Artwork cutout** in **Icon style** to show the wallpaper or the icon background through the artwork. Cutout is off by default and can be set per app.
  - **Solid fill** is the initial global default under **Icon background**. Saved choices stay in place. The artwork uses the foreground colour and details use the background colour. It applies only to icons MonoIcon generates for non-system apps. Removable system tools such as Notes and Weather are also excluded. Results vary by app. If an eligible icon looks wrong, please [open an issue](https://github.com/Jerrey-liang/MonoIcon/issues/new?template=02-icon.yml).
  - Choose **Inner outline** to keep a line along the inside edge of the artwork and reveal the background in the center.
  - Choose **Translucent** to adjust the artwork’s transparency. The default is 50%. At 0% the artwork is fully opaque. At 100% only the icon background remains.

### Requirements

You need Android 15 or newer, an arm64 device, root access and an LSPosed build that supports API 102.

HyperOS 3 uses Java launcher icon processing. On HyperOS 4, MonoIcon syncs system theme icons for the primary Android user. If the current theme provides static large icons for single apps and they're in use on the home screen, MonoIcon can recolour them in 2×1, 1×2 and 2×2 sizes. Dynamic and paired-app large icons keep their theme artwork.

### Installation and setup

1. Download and install the APK from the release page.
2. Enable MonoIcon in LSPosed. On HyperOS 4, select **System UI** and **System Framework**, then reboot if you enabled **System Framework** for the first time. On HyperOS 3, select **System launcher** and **System UI**.
3. Open MonoIcon and grant root access when prompted. **Enable module** is on by default. To reload the launcher and System UI, open the top-right restart menu. Select **Restart launcher and System UI** on HyperOS 4 or **Restart scope** on HyperOS 3.
4. Choose your colours and shape under **Icon style**. Icons follow the system's light or dark mode without opening MonoIcon. On HyperOS 4, select **Refresh launcher icons** on **Home** for a manual refresh. Open **Diagnostics** to check sync status.

Perfect Icons ships in the APK and works offline from first use. Icon lookup never sends package names to a server. For supported apps, bundled artwork can replace icons that carry promotional badges or sale text. MonoIcon centers the artwork, keeps margins consistent and adjusts tones for light and dark modes. If the artwork is missing or unusable, MonoIcon tries the next source. If no source works, it keeps the original icon. [Perfect Icons project](https://github.com/pzcn/Perfect-Icons-Completion-Project)

Under **Icon style**, open **Color source**. For wallpaper colours, choose **System only** (default), **System first** or **Root calculation only**. With **System first**, MonoIcon uses root access to read the wallpaper and calculate its colours when Android supplies none.

Choose **Custom colors** to pick a seed with the colour wheel. Tap a foreground or background to adjust it for light or dark mode. **Use generated color** resets that colour. Changing the seed resets all four colours. Tap **Save** to apply your changes.

**Icon colour engine** works with any source. **Material 2025** (default) and **Material 3 (MD3)** generate a palette from the seed. **Android wallpaper colours** uses Android's extraction algorithm for wallpaper read with root access. It uses the system or custom seed directly for other sources and always generates colours with Material 2025.

On HyperOS 3, open **Experimental features** in **Module settings** to enable **Smoother app drawer scrolling** or **Search suggestion icons**. Both are off by default. Restart the system launcher after making changes. Preparing icons in advance uses more memory.

To hide MonoIcon's own icon, turn on **Hide launcher icon** in **Module settings**. To restore it, open MonoIcon from the LSPosed module list and turn the switch off. If the icon is absent after a fresh install, open MonoIcon once from LSPosed.

To switch to Japanese, choose **日本語** in the **Language** section of **Module settings**. Thanks to @fitudao3788 for the [Japanese translation](https://github.com/Jerrey-liang/MonoIcon/pull/5).

If HyperOS requires permission to read installed apps, grant it from **Icon style** to use **App icon customization**.

### Refresh and logs

On HyperOS 4, **Refresh launcher icons** rebuilds the PNGs for every visible launcher app. Routine scans reuse unchanged icons. Refreshing **Diagnostics** checks the archive and icon mode and retries any pending manual request. The status distinguishes previous sessions, current syncs and archive checks. An active archive alone cannot confirm that the launcher has reloaded it.

**Module settings → Detailed logging** is on by default. After reproducing an issue, choose **Send logs → Save logs**. Follow the same `sync=` identifier across rendering, cache decisions, root operations, system refresh and failures. The app keeps two private log files of up to 4 MiB each. Export also requests recent logs from running hook hosts. Review package names, components and stack traces before sharing. Turning off detailed logging retains basic status and errors. The GitHub release check at startup runs independently of offline icon rendering.

### Known limits and troubleshooting

- With HyperOS stock artwork, Calendar shows the date and weekday. Clock follows local time and uses bold ticks in place of numerals at small sizes. Weather shows the temperature inside the cloud when available. Without a reading, only the sun and cloud appear. Launchers without live icon support use static images.
- If large icons keep their old shape after you change it, restart the launcher.
- Before uninstalling MonoIcon or disabling it in LSPosed on HyperOS 4, turn off **Enable module** in MonoIcon. Keep root access enabled and wait for **Diagnostics** to show that theme icons are restored. If you already uninstalled MonoIcon, reapply your icon theme in the HyperOS Themes app.
- If sync pauses after you switch themes on HyperOS 4, select **Apply MonoIcon to the current theme** under **Diagnostics**. If the system removed the icon theme and a valid backup is available, select **Restore original theme icons**. Reboot once after upgrading from an older version that used NativeHook.
- On HyperOS 4, the **System Framework** scope lets MonoIcon recolour Xiaomi Cloud and Mi Drive shortcuts pinned to the primary user's system launcher. Shortcuts to contacts, conversations and documents keep their original artwork.
- MonoIcon uses its default colours when the chosen source provides no wallpaper colours. When the current live wallpaper frame is unavailable, the preview can use the last frame from the same wallpaper or its thumbnail. With no available image, it shows the default background.
- If icons stay unchanged, check the LSPosed scopes, root permission and **Enable module**. On HyperOS 4, open **Diagnostics** and look under **System theme icons** for the failed sync stage. Long-press the cause to copy it.
- On HyperOS 3, startup protection may disable the module if the launcher fails to start. To retry, turn **Enable module** back on and select **Restart scope**.

When reporting an issue, include your device model, OS and launcher versions, MonoIcon and LSPosed versions, steps to reproduce and what happened. For HyperOS 4 sync issues, include the stage and cause from Diagnostics. For large icon issues, include the icon size and system theme. [Report an issue](https://github.com/Jerrey-liang/MonoIcon/issues/new/choose)

### Build an unsigned debug APK

With JDK 21 and the configured Android SDK, NDK and CMake, run `bash gradlew -Pmonoicon.unsignedDebug=true :app:assembleDebug`. Sign `app/build/outputs/apk/debug/app-debug-unsigned.apk` before installing it. Updating an existing installation requires the same signing certificate. Omitting the property keeps normal debug signing.

### Licence

MonoIcon is licensed under **GPL-3.0-or-later**. [Project licence notice](docs/LICENSE) [Full licence text](LICENSE) [Third-party licences and credits](docs/THIRD_PARTY_NOTICES.md)
