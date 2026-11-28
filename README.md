# BT 磁贴修复（Bt Tile Fix）

一个 LSPosed 模块：用**静态类替换**的方式，把 HyperOS 控制中心二级详情面板里 `DetailPanelTilesDelegate.createTiles()` 的 `"bt"` 小磁贴改成 `"hotspot"`，避免过渡动画问题。

- 目标：`miui.systemui.plugin`（系统界面组件）18.3.x，HyperOS 3/4
- 模块内带 `patch.dex`，在插件 ClassLoader 创建时注入到 pathList 最前面，直接加载修改后的类字节码
- **不 hook `createTiles` / `createTile` 等 tile 方法**，避免运行时插桩影响展开动画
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

这张小磁贴会让二级详情面板（例如蓝牙面板）的过渡动画出问题。把 spec 换成 `"hotspot"`（或任意非 `"bt"` 的值）即可。

## 原理（静态类替换）

控制中心插件来自 `miui.systemui.plugin`，但实际运行在 **`com.android.systemui` 进程**里，由宿主通过 `createPackageContext` 加载。

1. 模块 assets 里带一个只含修改后 `DetailPanelTilesDelegate` 类的 `patch.dex`（`bt` → `hotspot`，由 smali 编译）；
2. 模块 hook 宿主的
   `com.android.systemui.shared.plugins.PluginInstance$PluginFactory.createPluginContext`；
3. 拿到返回的 `ContextWrapper` 的插件 ClassLoader，把 `patch.dex` 解到缓存目录并**设为只读**（ART 拒绝加载可写 dex），再加载成 `DexFile`；
4. 构造 `DexPathList.Element` 并**插到 `dexElements` 数组最前面**，让 ClassLoader 优先从 patch dex 加载修改后的类；
5. 插件加载 `DetailPanelTilesDelegate` 时直接使用修改后的字节码——和静态改 APK 的代码路径一致，没有方法 hook。

如果注入失败，LSPosed 日志里会有 `inject patch dex failed` / `loader has no pathList` 等错误。

## 适用条件

- 设备走**移动数据样式**（`supportMobileTilesStyle() == true`，蜂窝机型或开启 Pad 共享网络）。
- WiFi 样式下 `bt` 来自 `res/values/arrays.xml` 的 `card_style_tiles_wifi`，本模块不会动它。

## 安装

1. 安装 `BtTileFix-v2.0.5.apk`。
2. 在 LSPosed 中启用「BT 磁贴修复」。作用域已通过 `META-INF/xposed/scope.list` 静态声明：
   - `com.android.systemui`（主要）
   - `miui.systemui.plugin`（兜底，插件独立进程的 ROM）
3. 重启系统界面（或重启手机）后生效。

## 构建

环境：JDK 17+（本机使用 JDK 25）、Android SDK（compileSdk 37）、Gradle 9.8。

```bash
# 1) 生成 patch.dex（只含修改后的 DetailPanelTilesDelegate 类）
#    源码：../../tools/DexAssembler.java，输入是含该类 smali 的目录
java -cp "tools;apktool.jar" DexAssembler patch_build app/src/main/assets/patch.dex 29

# 2) 构建未签名 release
JAVA_HOME="C:/Program Files/Microsoft/jdk-25.0.4.7-hotspot" ./gradlew :app:assembleRelease

# 3) 签名
apksigner sign --v2-signing-enabled true --v3-signing-enabled true \
  --ks /path/to/key.jks --ks-key-alias key_longterm \
  --ks-pass pass:**** --key-pass pass:**** \
  --out release/BtTileFix-v2.0.5.apk \
  app/build/outputs/apk/release/app-release-unsigned.apk
```

## 目录

```
app/src/main/assets/patch.dex     # 只含修改后 DetailPanelTilesDelegate 的 dex
app/src/main/java/io/github/blueeve04/bttilefix/
  BtTileFixModule.java          # 插件工厂 hook + DexPathList 注入
  MainActivity.kt                 # Miuix Compose 状态说明
app/src/main/resources/META-INF/xposed/
  module.prop                     # minApiVersion=101 / targetApiVersion=101 / staticScope=true
  java_init.list                  # 入口类
  scope.list                      # 作用域
```

## 版本

- v2.0.5（versionCode 12）：开启 R8 混淆 + 资源压缩，APK 从 23.7MB 降到约 2.1MB；移除未使用的 miuix-icons。
- v2.0.4（versionCode 11）：增加致谢（Mari0us / 酷安贴文）；增加“隐藏桌面图标”开关。
- v2.0.3（versionCode 10）：界面增加作者信息（BlueEve + GitHub 主页 + 头像）；图标缩小蓝牙并加右下角笔形标记。
- v2.0.2（versionCode 9）：包名改为 `io.github.blueeve04.bttilefix`，入口类改名 `BtTileFixModule`；功能不变。
- v2.0.1（versionCode 8）：修复 ART 拒绝加载可写 dex 的问题——解出的 patch.dex 先 `setReadOnly()`/`chmod 0444` 再交给 `DexFile`；静态类替换生效，动画正常。
- v2.0.0（versionCode 7）：改为**静态类替换**——模块 assets 带 patch.dex，注入插件 ClassLoader 的 DexPathList；不再 hook 任何 tile 方法。
- v1.0.5（versionCode 6）：只 hook createTiles 后从 map 移除 bt；动画仍闪现，放弃。
- v1.0.4（versionCode 5）：回退到 v1.0.2 机制（proceed hotspot），动画仍闪现。
- v1.0.3（versionCode 4）：调用栈匹配 + 反射，未命中。
- v1.0.2（versionCode 3）：修复注入位置；动画闪现。
- v1.0.1 / v1.0.0：早期尝试。

## 作者

<table>
  <tr>
    <td width="80" valign="middle">
      <img src="https://github.com/BlueEve04.png" width="80" height="80" alt="BlueEve" />
    </td>
    <td valign="middle">
      <strong>BlueEve</strong><br/>
      <a href="https://github.com/BlueEve04">https://github.com/BlueEve04</a>
    </td>
  </tr>
</table>

## 致谢

<table>
  <tr>
    <td width="80" valign="middle">
      <img src="https://github.com/BlueEve04/fix-miui-bt-bigtiles/raw/main/Mari0us.jpg" width="80" height="80" alt="Mari0us" />
    </td>
    <td valign="middle">
      感谢 <strong>Mari0us</strong> 的方案 <br/>
      <a href="https://www.coolapk.com/feed/68806312?s=OTAyYTQwMWIxYTI1MDJlZzZiMGFiN2Vlega1661">https://www.coolapk.com/feed/68806312</a>
    </td>
  </tr>
</table>
