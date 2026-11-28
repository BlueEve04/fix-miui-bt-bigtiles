# BT 磁贴修复（Bt Tile Fix）

一个 LSPosed 模块：把 HyperOS 控制中心**二级详情面板**里硬编码创建的 `bt` 小磁贴改成非 `bt` 的 spec（`hotspot`），让面板的 tiles map 里不再有 `"bt"`，从而避开这张磁贴导致的过渡动画问题。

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

这张小磁贴会让二级详情面板（例如蓝牙面板）的过渡动画出问题。把它换成任意非 `"bt"` 的 spec（手工改 APK 时改成 `"hotspot"` 即可），tiles map 里就不会有 `"bt"`，`prepareShow()` 按 `"bt"` 查找时提前返回，动画问题随之消失。

## 原理

控制中心插件来自 `miui.systemui.plugin`，但实际运行在 **`com.android.systemui` 进程**里，由宿主通过 `createPackageContext` 加载。所以：

1. 模块作用域包含 `com.android.systemui`；
2. 在 `com.android.systemui` 进程里 hook 宿主的
   `com.android.systemui.shared.plugins.PluginInstance$PluginFactory.createPluginContext`；
3. 从它返回的 `ContextWrapper` 取出**插件类加载器**（与 HyperCeiler 的做法一致）；
4. 用该加载器反射拿到 `QSController` / `DetailPanelTilesDelegate` 并安装 hook：
   - `DetailPanelTilesDelegate.createTiles()` 执行期间用 `ThreadLocal` 打标记；
   - 标记内调用 `QSController.createTile("bt")` 时，通过 `chain.proceed(new Object[]{"hotspot"})` 把 spec 换掉；
   - 仅 `supportMobileTilesStyle()` 为 true 时生效，避免误改 WiFi 样式下的 bt 卡片。

## 适用条件

- 设备走**移动数据样式**（`supportMobileTilesStyle() == true`，蜂窝机型或开启 Pad 共享网络）。
- WiFi 样式下 `bt` 来自 `res/values/arrays.xml` 的 `card_style_tiles_wifi`，不在本模块处理范围。

## 安装

1. 安装 `BtTileFix-v1.0.2.apk`（release 构建，使用长期签名密钥）。
2. 在 LSPosed 中启用「BT 磁贴修复」。作用域已通过 `META-INF/xposed/scope.list` 静态声明：
   - `com.android.systemui`（主要）
   - `miui.systemui.plugin`（兜底，插件独立进程的 ROM）
3. 重启系统界面（或重启手机）后生效。
4. 打开模块 App 可随时开关修复，切换后下次打开控制中心生效。

## 已知行为

- 副面板的 bt 小磁贴会以 `hotspot` spec 创建（与手工改 APK 的效果一致），此时 tiles map 里没有 `"bt"`；
  打开 BT 二级面板时 `prepareShow()` 会提前返回，面板内容仍在，from-icon 过渡动画缺失——这正是规避动画问题的方式。

## 构建

环境：JDK 17+（本机使用 JDK 25）、Android SDK（compileSdk 37）、Gradle 9.8。

```bash
# 构建未签名 release
JAVA_HOME="C:/Program Files/Microsoft/jdk-25.0.4.7-hotspot" ./gradlew :app:assembleRelease

# 签名（示例使用本地长期 key，勿提交密钥）
apksigner sign --v2-signing-enabled true --v3-signing-enabled true \
  --ks /path/to/key.jks --ks-key-alias key_longterm \
  --ks-pass pass:**** --key-pass pass:**** \
  --out release/BtTileFix-v1.0.2.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
```

## 目录

```
app/src/main/java/io/github/blueeve04/hotspottile/
  HotspotTileModule.java   # LSPosed 入口、插件工厂 hook 与 spec 替换
  MainActivity.kt          # Miuix Compose 界面
  Prefs.java               # remote prefs 键
app/src/main/resources/META-INF/xposed/
  module.prop              # minApiVersion=101 / targetApiVersion=101 / staticScope=true
  java_init.list           # 入口类
  scope.list               # 作用域
```

## 版本

- v1.0.2（versionCode 3）：修复注入——改为在 `com.android.systemui` 进程 hook 插件工厂拿插件类加载器；spec 改回 `hotspot`（与手工改 APK 一致）；桌面图标改为蓝牙。
- v1.0.1（versionCode 2）：尝试直接移除 bt 磁贴（因注入位置不对，设备上无效果）。
- v1.0.0（versionCode 1）：首次发布。
