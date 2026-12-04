# BlockShot / ForceCapture 1.9.1

纯 LSPosed 单模块，不依赖 Magisk。系统层放开 secure/capture 限制，并在
system_server 启动时自动对 SurfaceFlinger 原生层打补丁（放开截图图层过滤），
两层配合实现不勾选目标应用的通配截图。

仅用于本人或经授权的测试设备，目标机型 OPPO PLG110 Android 16
（BP2A.250605.015）。其他机型/ROM 一律拒绝打补丁。

> **实验状态**：已完成离线构建与主机测试；真机截图效果需按下方步骤验证。
> 附带 APK 为调试签名，仅供学习与授权测试，不能用于正式分发。

> **许可说明**：本仓库尚未声明项目整体许可证；内置第三方编译依赖的权利
> 和许可归各自权利人所有，使用前请核对。

## 下载

- [1.9.1 APK（GitHub Releases）](https://github.com/yz8023/BlockShot/releases/tag/v1.9.1)
- [1.9.0 APK（GitHub Releases）](https://github.com/yz8023/BlockShot/releases/tag/v1.9.0)

## 启用与作用域

1. 覆盖安装 1.9.1 APK（固定包名 `Forinxy.unblock.screenshort`，同签名覆盖）。
2. 在 LSPosed 中启用模块，作用域勾选：
   - 系统框架（system）
   - 系统界面（com.android.systemui）
   - Oplus 截屏（com.oplus.screenshot）
   - Oplus 应用平台（com.oplus.appplatform）
   **不勾选 dyyds 或任何普通应用。**
3. 重启手机。模块在 system_server 启动时自动校验设备指纹并对 SurfaceFlinger
   打原生补丁（先 remount /system 为读写，写入后恢复只读）。
4. 打开目标应用截图，验证能截到内容（非白屏）。

## 验收标准

- 不勾选 dyyds，仅保留上述系统组件作用域。
- 重启后能截到内容。
- 若仍白屏：在模块内导出诊断 ZIP（自动包含 `hook-errors.log`），发回排查。

## 日志与报错

所有报错写入文件，无需手抓 logcat：

- `/data/adb/forinxy-sf-patch/install.log`、`watchdog.log`：SF 补丁安装、启动看门狗。
- `/data/local/tmp/forinxy-errors.log`：Hook / 补丁报错，诊断导出自动包含。

## 安全与回滚

- SF 补丁只匹配 OPPO PLG110 / BP2A.250605.015，原始 SF SHA-256
  `9db4f7a48c6248b22896b057339a12e883141f558224add3c0d4a56c5f6e87bb`。
  系统更新、其他机型、其他 ROM 拒绝打补丁。
- 内置软件看门狗：若带补丁启动未完成，下次自动回滚到原版 SF。
- 停用模块并重启可回退；也可用 root 手动还原
  `cp /data/adb/forinxy-sf-patch/original-surfaceflinger /system/bin/surfaceflinger`。
- 系统层 Hook 与原生补丁有稳定性风险；仅在授权设备测试，先准备安全模式与备份。

## 本版变化

### 1.9.1（修复）

- **修复 SF 补丁写入失败**：1.9.0 直接 `cp` 写 `/system/bin/surfaceflinger`，
  但 Android 16 的 `/system` 为只读分区，写入静默失败，补丁从未生效，截屏仍
  空白。1.9.1 在写入前先 `mount -o remount,rw /system`，写入后
  `mount -o remount,ro /system`，确保补丁真正落盘。

### 1.9.0

- **纯 LSPosed 单模块**：SF 原生补丁器 `SfPatcher` 内置，用 root 在运行时校验
  指纹与原始哈希、精确写入补丁字节、备份、验证、回滚，无需 Magisk。
- 新增 `ErrorLog`：Hook/补丁报错持久化到 `/data/local/tmp/forinxy-errors.log`，
  诊断导出自动包含。
- 保留六域作用域、现代 API102 热重载交接、诊断与日志导出。
