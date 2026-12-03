# BlockShot / ForceCapture 1.4.0-lab

基于用户提供的系统层模块及上一版实验工程；本版不是课程 APK 专用 Hook。仅用于本人或经授权的测试设备。

> **实验状态**：仅完成构建和静态核验，尚未完成真机验证；附带 APK 为调试签名，不能用于正式分发。

> **许可说明**：本仓库尚未声明项目整体许可证；内置第三方编译依赖的权利和许可归各自权利人所有，使用前请核对。

## 下载实验版

- [1.4.0-lab 测试 APK（GitHub Releases）](https://github.com/yz8023/BlockShot/releases/tag/v1.4.0-lab)

## 启用与作用域

1. 安装实验 APK（包名 `com.xiaokan.qzgflp.lab`，可覆盖相同签名的 1.3.0-lab；不会覆盖原 `com.xiaokan.qzgflp`）。为避免重复 Hook，先禁用原版模块及课程 APK 专用模块。
2. 先在 LSPosed 启用此模块，再打开模块页面。支持现代 libxposed 服务的框架会异步连接并读取真实作用域；缺少 `system`（系统框架）或 `com.android.systemui`（系统界面）时显示申请按钮。点击后须在框架弹窗确认，模块不会无提示自行授权或申请普通应用。
3. 如服务未连接、框架较旧、申请失败/超时，请在 LSPosed 管理器手动勾选系统框架及系统界面。ColorOS 的截图组件 `com.oplus.screenshot` / `com.oplus.appplatform` 等是**可选**项，页面不会自动检测或申请，可在有需要时手动勾选。
4. 修改作用域后重启设备，然后以真实截图内容、录屏内容和日志验证。权限/作用域获得不证明 Hook 已加载，也不保证截图成功。
5. 本版修正上一版现代 `scope.list` 将 `android` 误写成系统进程的错误：现代接口使用虚拟包名 `system` 表示 system_server；`android` 是不同目标。经典接口仍保留自己的兼容入口和作用域声明。不同框架版本的行为须设备验证。

## 安全与回退

系统进程 Hook 可能导致启动异常、录屏或隐私/安全功能变化。仅在授权设备上测试，事先准备适合你自己设备与框架的安全模式、禁用模块及恢复方案。系统层处理不会承诺所有 App、所有录屏路径、DRM 或受保护硬件缓冲区可被捕获，也不保证不触发应用检测。停用实验模块并重启以恢复；不要与旧版同时启用。

## 本版变化

- 用户上传图抠除外围背景和圆形内部棋盘格空隙，输出 RGBA PNG；资源接入模块界面及自适应启动图标。不同桌面可能自行加底色或遮罩。
- 自动读取系统框架 / 系统界面作用域、缺失时显示申请按钮；查询在后台线程，支持框架异步绑定、失败/超时提示及旧框架手动回退。Service 采用 Maven `io.github.libxposed:service:101.0.0`（适配工程 compileSdk 36），Hook 入口仍为 API 102；两版服务的作用域 AIDL transaction 编号已静态核对，但未在真实框架验证。
- 缓存 `StackWalker` 对象但不缓存每次堆栈判断结果；保留原调用栈判断。缩小图片并排除该 Java service/interface 未静态引用的 Kotlin 标准库；未测量实际运行时性能或兼容性。
- 去掉上一版现代默认作用域错误的 `android`，改为 `system`。

## 构建

JDK 17、Gradle 8.11.1、Android SDK Platform 36 / Build Tools 35.0.0。工程未自带 Gradle wrapper，运行 `gradle clean :app:assembleDebug`。`service:101.0.0` 和传递依赖从 Maven Central 下载。签名为本环境调试签名；不具有原项目的签名密钥。

## 尚未验证

没有可连接的 Android / LSPosed 设备；实际服务绑定、申请弹窗、旧版兼容、图标在各桌面效果、system_server Hook、截图与录屏成功情况均未验证。日志、文件核验及局限见 `更新与验证报告.md`。
