# VRChat-Cam-Android

一个把 VRChat 安卓端相机 UI 在真机上复刻出来的原生相机 App（CameraX + 纯 Canvas 自绘界面），并且**把 VRChat 风格的白色相框和信息行烧进拍出来的 JPEG 里**。

> An Android camera that looks and behaves like the in-game VRChat camera, and prints the white photo frame with `拍摄者 / 日期 / 定位` baked into the saved JPEG.

包名 `com.oscar.vrcam`，Java 8 源码，`minSdk 29` / `targetSdk 34`，无第三方 UI 库——全部界面和图标（含 20+ 个矢量字形）都是代码画出来的。

## 功能

**相机**
- CameraX 预览 + ImageCapture，后摄 / 前摄切换，不自动跳镜头
- 分辨率：HD 720p / FHD 1080p / QHD 1440p / 4K / 8K / 16K
- 拍照模式：单张（照片）／视频（MediaStore 落盘 `Movies/VRCam`）
- 倒计时 0 / 3 / 5 / 10 秒，逐秒滴答音 + 快门音
- 对焦：关闭 / 全自动 / 半自动（拖动对焦点）/ 手动（对数焦距滑条），带对焦圈显示开关
- E / Z 双竖滑条：曝光补偿、变焦（0.6x 超广角 ~ 主摄以上）
- 夜景模式：AE OFF，固定快门 + ISO 上限
- 曝光时长：自动 / 1/60 / 1/15 / 1/4 / 1/2 / 1s（经 `Camera2Interop` 烘焙进 capture request）
- 滤镜：无 / 黑白 / 暖调 / 冷调 / 胶片，另支持导入 `.cube` LUT（`LutPanel` + `LutStore`）

**相框（Photoframe）**
- 只作用于照片，预览和录像不加框
- 比例按真实 VRChat 打印件量：白边 3.1%W、底部信息带 13.8%W、字号 1.85%W，文字压底
- 左侧 `拍摄者` + 人像图标 + 名字，右侧 `日历图标 日期` + `定位图标 地点`
- 任意一项为空就整块不画；日期留空自动填拍摄当天（`MM/dd/yyyy`）
- 信息在应用内「设置」卡片里录入，存 SharedPreferences，不落任何文件

## 架构

```
MainActivity   界面组装、权限、HUD 事件分发、各种子面板
HudView        整个相机 UI 的自绘 View：两页方形磁贴菜单、取景框、滑条、命中测试
CameraEngine   CameraX 绑定、分辨率/对焦/曝光/夜景、拍照与录像、LUT 与相框应用
PhotoFrame     JPEG 落盘前合成白框 + 信息行（支持 8K/16K 直接按目标尺寸绘制）
ShotMeta       SharedPreferences 读写相框四项信息
Lut / LutStore / LutPanel   .cube 解析、存放、导入面板
Glyphs         所有图标与字形，纯 Path/Canvas 绘制
```

## 编译

需要 JDK 17 与 Android SDK 34：

```bash
./gradlew assembleDebug
# 产物 app/build/outputs/apk/debug/app-debug.apk
```

安装到设备（`-g` 直接授予相机/麦克风权限）：

```bash
adb install -r -g app-debug.apk
```

## 已知限制

- 8K / 16K 超出传感器物理分辨率（本机主摄 4:3 约 4580 万像素），画面由全分辨率裁切 + 重采样得到；16K 单张位图超过 512 MB 堆，会自动降为 RGB565，4:3 + 16K 可能回退到原生尺寸。
- 部分国产 ROM 的 Camera2 HAL 只在 `bindToLifecycle` 时读取 `SENSOR_*` / `LENS_FOCUS_DISTANCE`，运行时 `setCaptureRequestOptions` 会被丢弃，所以改曝光/对焦走的是重新绑定 + 冻结帧。
- 在 vivo V2318A（Android 13）上实测通过；其他机型未验证。

## 协作声明

这个项目是和多个 AI 助手一轮轮迭代出来的，实机调试、代码、文档都由它们共同参与：

- **豆包 Doubao**（字节跳动）— 主力开发：CameraX 管线、HUD 自绘、相框合成、ADB 实机调参
- **DeepSeek** — 相机参数与疑难问题排查讨论
- **Kimi**（月之暗面）— 方案讨论与文本整理

## License

MIT
