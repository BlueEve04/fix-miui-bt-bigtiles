# libxposed 模块入口：框架通过 META-INF/xposed/java_init.list 反射加载，必须保留
-keep class io.github.blueeve04.bttilefix.BtTileFixModule { *; }
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
-adaptresourcefilecontents META-INF/xposed/java_init.list

# UI 入口（Manifest 已引用，显式保留更稳）
-keep class io.github.blueeve04.bttilefix.MainActivity { *; }

# compileOnly 的 libxposed API 不在 APK 内，R8 不要报缺失
-dontwarn io.github.libxposed.**
