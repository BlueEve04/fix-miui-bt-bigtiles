# BT 磁贴修复（Bt Tile Fix）

一个 LSPosed 模块：移除 HyperOS 控制中心**二级详情面板**底部的 `bt` 小磁贴，避免它的过渡动画异常。

- 目标：`miui.systemui.plugin`（系统界面组件）18.3.x，HyperOS 3 / Android 16
- 运行时 hook，不修改系统 APK，不需要重签系统应用
- 使用 [libxposed API 101](https://github.com/libxposed/api)（LSPosed 2.x）
- 界面使用 [Miuix Compose](https://github.com/compose-miuix-ui/miuix)（只有一个开关）

## 背景

原逻辑位于 `DetailPanelTilesDelegate.createTiles()`：

```java
if (QSController.supportMobileTilesStyle()) {
    QSTile tile = qsController.createTile("bt");   // 副面板底部的 bt 小磁贴
    ...
}
```

这张小磁贴会让二级详情面板（例如蓝牙面板）的过渡动画出问题。只要让 `createTiles()` 里不再出现 spec 为 `"bt"` 的磁贴，`prepareShow()` 按 `"bt"` 查找就会提前返回，动画问题消失。把磁贴删掉、或把字符串换成任意非 `"bt"` 的值，都能达到目的。

## 原理

模块在 `miui.systemui.plugin` 进程里做两处 hook：

1. `DetailPanelTilesDelegate.createTiles()` —— 用 `ThreadLocal` 标记「当前正在创建副面板磁贴」；
2. `QSController.createTile(String)` —— 仅在标记内、spec 为 `"bt"`、且 `supportMobileTilesStyle()` 为 true 时，
   **直接返回 null**，等价于删掉这张磁贴（原代码会走 `if-eqz` 跳过添加）。

这样只影响 `createTiles()` 里那一次硬编码创建，不会动主面板的蓝牙卡片，也不会动 WiFi 样式下由 `card_style_tiles_wifi` 创建的 `bt` 卡片。

## 适用条件

- 设备走**移动数据样式**（`supportMobileTilesStyle() == true`，蜂窝机型或开启 Pad 共享网络）。
- WiFi 样式下 `bt` 来自 `res/values/arrays.xml` 的 `card_style_tiles_wifi`，不在本模块处理范围。

## 安装

1. 安装 `BtTileFix-v1.0.1.apk`（release 构建，使用长期签名密钥）。
2. 在 LSPosed 中启用「BT 磁贴修复」。作用域已通过 `META-INF/xposed/scope.list` 静态声明：
   - `miui.systemui.plugin`（系统界面组件）
   - `com.android.systemui`（兜底，插件被加载进 SystemUI 进程的机型）
3. 重启系统界面（或重启手机）后生效。
4. 打开模块 App 可随时开关修复，切换后下次打开控制中心生效。

## 已知行为

- 副面板不再创建 BT 小磁贴；打开 BT 二级面板时 `prepareShow()` 按 `"bt"` 查找会提前返回。
  面板内容仍在，from-icon 过渡动画会缺失——这正是本模块想要规避的动画问题。

## 构建

环境：JDK 17+（本机使用 JDK 25）、Android SDK（compileSdk 37）、Gradle 9.8。

```bash
# 构建未签名 release
JAVA_HOME="C:/Program Files/Microsoft/jdk-25.0.4.7-hotspot" ./gradlew :app:assembleRelease

# 签名（示例使用本地长期 key，勿提交密钥）
apksigner sign --v2-signing-enabled true --v3-signing-enabled true \
  --ks /path/to/key.jks --ks-key-alias key_longterm \
  --ks-pass pass:**** --key-pass pass:**** \
  --out release/BtTileFix-v1.0.1.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
```

## 目录

```
app/src/main/java/io/github/blueeve04/hotspottile/
  HotspotTileModule.java   # LSPosed 入口与 hook
  MainActivity.kt          # Miuix Compose 界面
  Prefs.java               # remote prefs 键
app/src/main/resources/META-INF/xposed/
  module.prop              # minApiVersion=101 / targetApiVersion=101 / staticScope=true
  java_init.list           # 入口类
  scope.list               # 作用域
```

## 版本

- v1.0.1（versionCode 2）：修正为**直接移除** `bt` 小磁贴（v1.0.0 误做成了替换成 hotspot）。
- v1.0.0（versionCode 1）：首次发布。
