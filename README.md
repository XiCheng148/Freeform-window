# Freeform window

用 Android 原生 Freeform 模式打开可缩放的小窗。已 Root 的 PixelOS 用同一个 Magisk / KernelSU 模块；未 Root 的 Pixel 走 Shizuku 无线调试。两条路径共用一个控制脚本，不注入 SystemUI，不改系统分区。

## PixelOS：Magisk / KernelSU

1. 在管理器的「模块」里从本地安装 `dist/Freeform-window-v0.1.0-Magisk-KernelSU.zip`，然后重启。无需 LSPosed、Zygisk 或挂载元模块。不要从 Recovery 刷入。
2. 模块在系统开机完成后开启 freeform 设置。支持模块操作按钮的管理器可查看状态；也可在 Root 终端测试：
   ```sh
   su
   sh /data/adb/modules/freeform_window/freeform.sh status
   sh /data/adb/modules/freeform_window/freeform.sh launch com.android.settings
   ```
3. **停用或卸载前先恢复设置**：启动完成后，在 Root 终端运行 `sh /data/adb/modules/freeform_window/freeform.sh restore`，随后在管理器停用或卸载，再重启。只停用或卸载不会撤销已写入的全局设置。

## 原厂 Pixel：无需 Root，使用 Shizuku

1. 在开发者选项打开无线调试，按 [Shizuku 官方指南](https://shizuku.rikka.app/guide/setup/)配对并启动服务（Android 11+）。在 Shizuku 的「在终端应用中使用 Shizuku」里导出并配置官方 `rish`，然后从终端运行并授权。重启后如需再次从终端操作，先重新启动 Shizuku。
2. 解压 `dist/Freeform-window-v0.1.0-Shizuku.zip`，把 `freeform.sh` 放到手机的 Download 目录。如果脚本位于其他目录，下面的路径也要改。**下列命令在 rish 内执行**：
   ```sh
   sh /sdcard/Download/freeform.sh enable
   sh /sdcard/Download/freeform.sh status
   sh /sdcard/Download/freeform.sh launch com.android.settings
   ```
3. 试完要恢复：在同一个 rish 环境运行 `sh /sdcard/Download/freeform.sh restore`。

## 如何确认真的开了小窗

成功的标志是应用出现在可移动、可缩放的独立窗口里。脚本读到 `enable_freeform_support=1` 或 `am start` 返回成功，只说明设置/启动请求已提交，不代表实际窗口模式。测试前可先从最近任务中划掉目标应用，以免复用现有全屏任务。如果仍是全屏，重启后重试；若仍不行，该 ROM 或应用可能限制 Freeform。本项目不会为最近任务添加系统级「小窗」按钮，也不强制所有应用可缩放。

## 构建

运行 `python build.py`，生成两个 ZIP。无 Android SDK 依赖；Shizuku ZIP 是终端脚本包，不是 APK。当前版本需在目标 PixelOS / Pixel 上验收实际窗口效果。

参考：[AOSP Freeform 设置实现](https://android.googlesource.com/platform/frameworks/base/+/a42e14ce6379/services/core/java/com/android/server/wm/ActivityTaskManagerService.java)、[Magisk 模块指南](https://topjohnwu.github.io/Magisk/guides.html)、[KernelSU 模块指南](https://kernelsu.org/guide/module.html)。
