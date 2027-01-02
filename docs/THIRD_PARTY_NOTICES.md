# 许可证与第三方声明（Licences and third-party notices）

MonoIcon 采用 **GNU GPL 第 3 版或任何后续版本（GPL-3.0-or-later）**。第三方代码与素材保留各自的许可证和署名。分发组合构建时须遵守 GPL-3.0-or-later，包括提供对应源代码。 [项目许可声明](LICENSE) [许可证全文](../LICENSE)

MonoIcon is licensed under the **GNU General Public License, version 3 or (at your option) any later version (GPL-3.0-or-later)**. Third-party components retain their own licence terms and attributions. Distributing a combined build requires complying with GPL-3.0-or-later, including providing the corresponding source. [Project licence notice](LICENSE) [Full licence text](../LICENSE)

## KernelSU 界面适配（KernelSU interface adaptations）

MonoIcon adapts its interface from KernelSU Manager at revision `2fe188310309bd7a7c9b5a80beed6f14469c6cd2`. [KernelSU source](https://github.com/tiann/KernelSU/tree/2fe188310309bd7a7c9b5a80beed6f14469c6cd2)

KernelSU's README licenses its manager and other non-kernel code under **GPL-3.0-or-later**. The adapted navigation, home, settings, theme, About, background effects, dialogs and blur helpers retain that licence and their upstream copyright notices. MonoIcon adapted these components for its LSPosed status, runtime diagnostics, release feed, logs and project links. [KernelSU GPL terms](licenses/KernelSU-GPL-3.0.txt)

KernelSU's `FloatingBottomBar.kt` attributes the compose-miuix-ui code to Apache-2.0. MonoIcon retains that notice in `LiquidGlassNavigationBar.kt`.

### 源码对应关系（Source map）

MonoIcon paths are relative to its Kotlin source directory. [Browse MonoIcon source](../app/src/main/java/com/jerrey/monoicon/)

| MonoIcon | KernelSU manager source |
| --- | --- |
| `ui/screens/SettingsScreen.kt` | `ui/MainActivity.kt`, `ui/component/bottombar/BottomBar.kt`, `BottomBarMiuix.kt` |
| `ui/screens/OverviewScreen.kt`, `HomeSystemInfo.kt`, `HomeTopBarActions.kt` | `ui/screen/home/HomeMiuix.kt`, home view model, reboot popup |
| `ui/screens/ModuleSettingsScreen.kt` | `ui/screen/settings/SettingsMiuix.kt`, dialog components |
| `ui/screens/ConfigurationRuntimeContent.kt` | `ui/screen/settings/SettingsMiuix.kt` card and preference layout |
| `ui/screens/ThemeSettingsScreen.kt`, `ui/theme/Theme.kt` | `ui/screen/colorpalette/ColorPaletteScreenMiuix.kt`, `ui/theme/MiuixTheme.kt` |
| `ui/screens/LawniconsAppsScreen.kt`, `AppIconSettingsScreen.kt`, `IconStyleScreen.kt`, `IconStyleParameterScreen.kt`, `IconStylePreview.kt` | `ui/screen/superuser/SuperUserMiuix.kt`, `ui/screen/settings/SettingsMiuix.kt`, `ui/screen/colorpalette/ColorPaletteScreenMiuix.kt`, Miuix preference components |
| `ui/screens/KernelSearch.kt` | `ui/component/miuix/SuperSearchBar.kt`, `ui/component/SearchStatus.kt` |
| `ui/screens/AboutScreen.kt`, `ui/settings/effect/` | `ui/screen/about/AboutMiuix.kt`, background effect components |
| `ui/settings/SendLogDialog.kt` | `ui/component/miuix/SendLogDialog.kt` |
| `ui/liquid/BlurredBar.kt` | `ui/util/BlurExt.kt` |
| `ui/liquid/LiquidGlassNavigationBar.kt` | `ui/component/FloatingBottomBar.kt` |

## Hyper Icon Pack

MonoIcon 的 HyperOS 4 主题图标实现参考了 Hyper Icon Pack 的原生主题图标归档格式和系统读取流程。APK 内附 Hyper Icon Pack 的版权声明和 MIT 许可证全文。 [参考源码](https://github.com/yungui314/HyperIconPack/tree/546e79b9781f5127285e19d5b7edf1d01b4ece2d) [MIT 许可证](../app/src/main/assets/licenses/HyperIconPack-MIT.txt)

MonoIcon's HyperOS 4 theme icon implementation references Hyper Icon Pack for the native theme icon archive format and system loading behavior. The APK includes Hyper Icon Pack's copyright notice and the full MIT License text. [Reference source](https://github.com/yungui314/HyperIconPack/tree/546e79b9781f5127285e19d5b7edf1d01b4ece2d) [MIT License](../app/src/main/assets/licenses/HyperIconPack-MIT.txt)

## Lawnicons 图案（Lawnicons artwork）

The bundled 652 PNG masks are derived from the original SVG artwork in Lawnicons v2.18.0 at revision `74b428b747004046686cbe5e24218e958afe2eb9`. [Lawnicons artwork source](https://github.com/LawnchairLauncher/lawnicons/tree/74b428b747004046686cbe5e24218e958afe2eb9/svgs)

Copyright remains with the Lawnicons contributors. The artwork is licensed under Apache-2.0. MonoIcon rasterizes the artwork at 768×768 while retaining the asset names, component aliases and proportional layout. [Source and image hashes](../app/src/main/assets/lawnicons/raster-sources.json)

The APK includes the upstream licence and attribution alongside the artwork. [Bundled licence](../app/src/main/assets/lawnicons/LICENSE.txt) [Bundled attribution](../app/src/main/assets/lawnicons/NOTICE.txt)

## Perfect Icons

MonoIcon 内置完美图标补全计划的 2,363 组前景及背景，按上游 Git 文件哈希去重，保留图层原始字节。署名随 APK 提供。上游的主题授权与作者署名见 [随包说明](../app/src/main/assets/perfect-icons/NOTICE.md) 和 [对应版本](https://github.com/pzcn/Perfect-Icons-Completion-Project/tree/fdbfc004a6ec068641b5a0d83c32a63452d05e30)。上游此版本未提供统一的素材再分发许可证，对外分发前请核实授权。

MonoIcon bundles 2,363 pairs from the Perfect Icons Completion Project at revision fdbfc004a6ec068641b5a0d83c32a63452d05e30. Identical layers share a Git blob ID and retain the original bytes. See the [credits included in the APK](../app/src/main/assets/perfect-icons/NOTICE.md). That revision does not include a general redistribution licence for the artwork. Verify the applicable permissions before distributing the artwork.

Run `python3 tools/sync_perfect_icons_catalog.py --check` to verify the packaged source files offline. Import a pinned upstream snapshot with `--archive /path/to/revision.zip` and check a compiled APK with `--check-apk /path/to/app.apk`.

## commonmark-java

MonoIcon 使用 commonmark-java 0.24.0 和同版本的 GFM 删除线扩展显示更新说明。APK 内附版权声明和 [BSD 两条款许可证](../app/src/main/assets/licenses/CommonMark-BSD-2-Clause.txt)。

MonoIcon uses [commonmark-java](https://github.com/commonmark/commonmark-java) 0.24.0 and its GFM strikethrough extension to display release notes. The APK includes the copyright notice and the [BSD 2-Clause licence](../app/src/main/assets/licenses/CommonMark-BSD-2-Clause.txt).

## Material Color Utilities

The Material 2025 and Material Design 3 colour implementations derive from Google's Material Color Utilities (2025 and 2021 specifications) and retain its Apache-2.0 copyright notices in the source files. [Upstream project](https://github.com/material-foundation/material-color-utilities) [Apache-2.0 licence](licenses/Apache-2.0.txt)

## Liquid Glass 控件（Liquid Glass controls）

控件的按压回弹、开关透镜、菜单展开和玻璃材质参考了 [FlClash](https://github.com/concord-net/FlClash/tree/3bd22c49e67c1ae805a6278d102bd317435ad844) 使用的 [Prism UI](https://github.com/chen08209/prism_ui/tree/c661c8040033daac613f12e8bedae0f4d061e69f)。MonoIcon 使用 Compose 和 Android 着色器实现这些效果。

MonoIcon implements the press response, switch lens, menu transitions and glass materials in Compose and Android shaders, following FlClash’s Prism UI controls.

MonoIcon 的开关和滑块参考了 Kyant0 的 AndroidLiquidGlass 示例，使用 Miuix 的图层采样和 MonoIcon 现有的折射着色器绘制滑钮。

MonoIcon’s switches and sliders use the track sampling approach demonstrated in Kyant0’s AndroidLiquidGlass [LiquidToggle](https://github.com/Kyant0/AndroidLiquidGlass/blob/28df770f7a7b4e5aec58b3a27e4e242c72739625/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidToggle.kt) and [LiquidSlider](https://github.com/Kyant0/AndroidLiquidGlass/blob/28df770f7a7b4e5aec58b3a27e4e242c72739625/app/src/commonMain/kotlin/com/kyant/backdrop/catalog/components/LiquidSlider.kt) examples. [Apache-2.0 licence](licenses/Apache-2.0.txt)

底栏的悬浮布局和底部渐隐参考了 LoveIwara 的[浮动标签栏](https://github.com/FoxSensei001/LoveIwara/blob/397336b260424f9582524e4f42a8b6729f561b04/lib/app/ui/widgets/glass/glass_floating_tab_bar.dart)和[边缘渐变](https://github.com/FoxSensei001/LoveIwara/blob/397336b260424f9582524e4f42a8b6729f561b04/lib/app/ui/widgets/glass/edge_fade_scrim.dart)。

LoveIwara’s floating tabs and edge fade informed the navigation layout. MonoIcon implements these visual ideas in Compose without bundling LoveIwara’s code or assets.

早期版本的控件尺寸和交互动效参考了 [mochi-compose](https://github.com/feice11/mochi-compose/tree/b3dd732df88efa3c50ee420a329669eb7a5c3c9f)。[Apache-2.0 licence](licenses/Apache-2.0.txt)

Earlier versions used mochi-compose as a reference for control sizing and motion.

## Miuix 与 Material 图标（Miuix and Material icons）

Miuix libraries, adapted Miuix example liquid-glass helpers and Material icons are distributed under their upstream Apache-2.0 terms. The adapted source files retain their attributions. [Miuix](https://github.com/compose-miuix-ui/miuix) [Material icons](https://github.com/google/material-design-icons) [Apache-2.0 licence](licenses/Apache-2.0.txt)
