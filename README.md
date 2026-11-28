# BT 磁贴修复（Bt Tile Fix）

一个 LSPosed 模块：移除 HyperOS 控制中心**二级详情面板**里硬编码创建的 `bt` 小磁贴，避免它的过渡动画问题。

- 目标：`miui.systemui.plugin`（系统界面组件）18.3.x，HyperOS 3/4
- 运行时 hook，不修改系统 APK，不需要重签系统应用
- 使用 [libxposed API 101](https://github.com/libxposed/api)（LSPosed 2.x）
- 界面使用 [Miuix Compose](https://github.com/compose-miuix-ui/miuix)

## 背景

原逻辑位于 `DetailPanelTilesDelegate.createTiles()`：

```java
if (QSController.supportMobileTilesStyle()) {
    QSTile tile = qsController.createTile("bt");   // 副面板底部的 bt 小磁贴
    ...
}
```

这张小磁贴会让二级详情面板（例如蓝牙面板）的过渡动画出问题。把它删掉、或把 spec 换成任意非 `"bt"` 的值，`prepareShow()` 按 `"bt"` 查找时就会提前返回。

## 原理

控制中心插件来自 `miui.systemui.plugin`，但实际运行在 **`com.android.systemui` 进程**里，由宿主通过 `createPackageContext` 加载。所以：

1. 模块作用域包含 `com.android.systemui`；
2. 在 `com.android.systemui` 进程里 hook 宿主的
   `com.android.systemui.shared.plugins.PluginInstance$PluginFactory.createPluginContext`；
3. 从它返回的 `ContextWrapper` 取出**插件类加载器**（与 HyperCeiler 的做法一致）；
4. 只 hook `DetailPanelTilesDelegate.createTiles()`：原方法执行完后，反射取 `getTiles()` / `getViews()`，
   把 `"bt"` 条目移除；仅当对应 view 是 `QSTileItemIconView`（小磁贴）时才删，
   WiFi 样式下的 `bt` 大卡片（`QSCardItemView`）保持不动。

关键：**不 hook `QSController.createTile`**。之前版本在全局 tile 创建路径上插桩，实测会让面板的共享元素展开动画被跳过（变成闪现）；现在 tile 创建路径完全没有 hook，只有 `createTiles()` 结束后一次轻量的 map 修改。

## 适用条件

- 设备走**移动数据样式**（`supportMobileTilesStyle() == true`，蜂窝机型或开启 Pad 共享网络）。
- WiFi 样式下 `bt` 来自 `res/values/arrays.xml` 的 `card_style_tiles_wifi`，本模块不会动它。

## 安装

1. 安装 `BtTileFix-v1.0.5.apk`（release 构建，使用长期签名密钥）。
2. 在 LSPosed 中启用「BT 磁贴修复」。作用域已通过 `META-INF/xposed/scope.list` 静态声明：
   - `com.android.systemui`（主要）
   - `miui.systemui.plugin`（兜底，插件独立进程的 ROM）
3. 重启系统界面（或重启手机）后生效。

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
  --out release/BtTileFix-v1.0.5.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
```

## 目录

```
app/src/main/java/io/github/blueeve04/hotspottile/
  HotspotTileModule.java   # LSPosed 入口、插件工厂 hook 与 map 清理
  MainActivity.kt          # Miuix Compose 界面（状态说明）
  Prefs.java               # 保留（当前未使用）
app/src/main/resources/META-INF/xposed/
  module.prop              # minApiVersion=101 / targetApiVersion=101 / staticScope=true
  java_init.list           # 入口类
  scope.list               # 作用域
```

## 版本

- v1.0.5（versionCode 6）：改为**只 hook `createTiles()`**，执行完从 tiles/views map 移除 bt 小磁贴；不再 hook 全局 `createTile`，尝试修复展开动画被跳过（闪现）的问题；移除开关与 prefs 依赖。
- v1.0.4（versionCode 5）：回退到 v1.0.2 验证可生效的机制（`createTiles` 标记 + `proceed("hotspot")`），只把 remote prefs 读取移出 UI 热路径。
- v1.0.3（versionCode 4）：调用栈匹配 + 反射调用，设备上未命中，等于没生效。
- v1.0.2（versionCode 3）：修复注入位置——在 `com.android.systemui` 进程 hook 插件工厂拿插件类加载器；spec 换成 `hotspot`；桌面图标改为蓝牙。
- v1.0.1（versionCode 2）：尝试直接移除 bt 磁贴（注入位置不对，无效果）。
- v1.0.0（versionCode 1）：首次发布。
