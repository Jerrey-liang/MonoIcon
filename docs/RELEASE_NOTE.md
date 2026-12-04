# MonoIcon 发布说明 / Release notes

## 2.6.0

- [GitHub Release](https://github.com/Jerrey-liang/MonoIcon/releases/tag/v2.6.0)
- [LSPosed Release](https://github.com/Xposed-Modules-Repo/com.jerrey.monoicon/releases/tag/8-2.6.0)

### 中文

- 在「图标样式」的「取色来源」选择「仅系统取色」（默认）、「系统优先」或「仅 Root 计算」。Root 取色时，可用 Android 壁纸取色、Material 2025 或 Material 3。
- HyperOS 4 的「运行诊断」会显示系统主题图标同步失败的阶段与原因。长按原因可复制文字。
- 「模块设置」新增「隐藏桌面图标」。隐藏后可从 LSPosed 的模块列表打开 MonoIcon 并恢复。
- 在需要读取已安装应用权限的 HyperOS 设备上，授权后即可使用「应用图标定制」。可在「图标样式」重新授权。
- 主页显示 MonoIcon 版本和当前取色来源。图标样式中的「图标大小」和「白边大小」改为「AOSP大小」和「AOSP白边」。

在 HyperOS 4 上首次启用「系统框架」作用域后，请重启手机。若升级后想让 MonoIcon 在系统无法提供壁纸颜色时继续自行取色，请选择「系统优先」。 [HyperOS 4 使用与兼容性](hyperos4.md)

### English

- In **Icon style**, choose **System only** (default), **System first** or **Root calculation only** under **Wallpaper color source**. When using root to read the wallpaper, choose Android wallpaper colours, Material 2025 or Material 3.
- On HyperOS 4, **Diagnostics** shows the stage and cause of a system theme icon sync failure. Long-press the cause to copy it.
- Turn on **Hide launcher icon** in **Module settings**. Open MonoIcon from the LSPosed module list to restore its icon.
- On HyperOS devices that require permission to read installed apps, grant it to use **App icon customization**. You can grant it later from **Icon style**.
- Home shows the MonoIcon version and selected wallpaper colour source. The icon adjustment labels are now **AOSP size** and **AOSP white border**.

On HyperOS 4, reboot after enabling the **System Framework** scope for the first time. After upgrading, choose **System first** if you want MonoIcon to calculate wallpaper colours when Android supplies none. [HyperOS 4 setup and compatibility (Chinese)](hyperos4.md)

## 2.5.0

versionCode 7 · [GitHub Release](https://github.com/Jerrey-liang/MonoIcon/releases/tag/v2.5.0) · [LSPosed Release](https://github.com/Xposed-Modules-Repo/com.jerrey.monoicon/releases/tag/7-2.5.0)

### 中文

- HyperOS 4 主用户授予 Root 权限后，普通应用图标会随壁纸、图标设置和应用变更自动同步到系统主题。旧版 NativeHook 和 Profile 已移除，升级后无需导入配置。
- 支持当前主题已提供、桌面正在使用的 2×1、1×2 和 2×2 单应用静态大图标。动态和配对大图标保留主题原样。
- 修复从应用返回桌面时图标圆角短暂变化的问题。

在 HyperOS 4 上从旧版升级时，在 LSPosed 勾选「系统界面」和「系统框架」，打开 MonoIcon 授予 Root 权限，然后重启一次手机。更换系统主题后，可在「运行诊断」将 MonoIcon 应用到当前主题。卸载或在 LSPosed 停用前，先在 MonoIcon 内关闭「启用模块」，等原主题图标恢复。[使用、兼容性与恢复](hyperos4.md)

### English

- On HyperOS 4, regular app icons sync to the system theme when wallpaper, icon settings or installed apps change. Grant root access in the primary Android user. This release removes NativeHook and legacy profiles, so upgrades no longer require importing a profile.
- Supports static, single-app large icons in 2×1, 1×2 and 2×2 when the current theme provides them and they are already in use on the home screen. Dynamic and paired-app large icons keep the theme artwork.
- Fixed a brief change in icon corner shape when returning to the home screen from an app.

When upgrading on HyperOS 4, select **System UI** and **System Framework** in LSPosed, open MonoIcon to grant root access, then reboot once. After changing system themes, use **Diagnostics** to apply MonoIcon to the current theme. Before uninstalling or disabling MonoIcon in LSPosed, turn off **Enable module** in MonoIcon and wait for the original theme icons to be restored. [Setup, compatibility and recovery (Chinese)](hyperos4.md)

## 更早版本 / Older releases

[GitHub Releases](https://github.com/Jerrey-liang/MonoIcon/releases)
