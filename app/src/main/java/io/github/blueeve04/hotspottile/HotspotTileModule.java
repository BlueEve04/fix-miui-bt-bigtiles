package io.github.blueeve04.hotspottile;

import android.content.Context;
import android.content.ContextWrapper;
import android.util.Log;

import androidx.annotation.NonNull;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * BT 磁贴修复 —— LSPosed 入口（libxposed API 101）。
 *
 * 目标：DetailPanelTilesDelegate.createTiles() 里硬编码创建的那张 "bt" 小磁贴，
 * 把它的 spec 换成 "hotspot"（与直接改 APK 的那一行等价），让 tiles map 里
 * 不再有 "bt"。
 *
 * 为了不干扰面板的展开动画，这里刻意只做最少的事：
 *  - 不再 hook createTiles()，用调用栈精确判断是不是那一次显式调用；
 *  - 开关值在安装 hook 时读一次（不放在 UI 热路径上）；
 *  - 用反射以 "hotspot" 直接调用原 createTile，而不是依赖 proceed 改参。
 *
 * 控制中心插件运行在 com.android.systemui 进程，插件类加载器要从宿主的
 * PluginInstance$PluginFactory.createPluginContext 返回值里取。
 */
public class HotspotTileModule extends XposedModule {

    private static final String TAG = "BtTileFix";

    private static final String PKG_HOST = "com.android.systemui";
    private static final String PKG_PLUGIN = "miui.systemui.plugin";

    private static final String CLS_PLUGIN_FACTORY =
            "com.android.systemui.shared.plugins.PluginInstance$PluginFactory";
    private static final String CLS_QS_CONTROLLER =
            "miui.systemui.controlcenter.qs.QSController";
    private static final String CLS_DETAIL_TILES =
            "miui.systemui.controlcenter.panel.secondary.detail.DetailPanelTilesDelegate";

    /** 防止反射调用 createTile 时再次进入本 hook。 */
    private final ThreadLocal<Boolean> replacing = new ThreadLocal<>();

    private final Set<ClassLoader> hookedLoaders =
            Collections.newSetFromMap(new WeakHashMap<>());

    private volatile boolean factoryHookInstalled;
    private volatile boolean enabled = true;

    @Override
    public void onPackageLoaded(@NonNull PackageLoadedParam param) {
        handlePackage(param.getPackageName(), param.getDefaultClassLoader());
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        handlePackage(param.getPackageName(), param.getClassLoader());
    }

    private void handlePackage(String pkg, ClassLoader loader) {
        if (PKG_HOST.equals(pkg)) {
            installPluginFactoryHook(loader);
        } else if (PKG_PLUGIN.equals(pkg)) {
            // 兼容插件运行在独立进程 / 独立类加载器的 ROM
            tryInstall(loader);
        }
    }

    private synchronized void installPluginFactoryHook(ClassLoader hostLoader) {
        if (factoryHookInstalled || hostLoader == null) {
            return;
        }
        try {
            Class<?> factory = Class.forName(CLS_PLUGIN_FACTORY, false, hostLoader);
            int count = 0;
            for (Method method : factory.getDeclaredMethods()) {
                if (!"createPluginContext".equals(method.getName())) {
                    continue;
                }
                hook(method).intercept(new XposedInterface.Hooker() {
                    @Override
                    public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
                        Object result = chain.proceed();
                        try {
                            ClassLoader pluginLoader = pluginLoaderOf(result);
                            if (pluginLoader != null) {
                                tryInstall(pluginLoader);
                            }
                        } catch (Throwable t) {
                            log(Log.WARN, TAG, "handle plugin context failed", t);
                        }
                        return result;
                    }
                });
                count++;
            }
            if (count > 0) {
                factoryHookInstalled = true;
                log(Log.INFO, TAG, "plugin factory hook installed (" + count + ")");
            } else {
                log(Log.WARN, TAG, "createPluginContext not found");
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install plugin factory hook failed", t);
        }
    }

    private static ClassLoader pluginLoaderOf(Object result) {
        if (result instanceof ContextWrapper) {
            return ((ContextWrapper) result).getClassLoader();
        }
        if (result instanceof Context) {
            return ((Context) result).getClassLoader();
        }
        return null;
    }

    private void tryInstall(ClassLoader loader) {
        if (loader == null) {
            return;
        }
        synchronized (hookedLoaders) {
            if (hookedLoaders.contains(loader)) {
                return;
            }
        }
        Class<?> qsController;
        try {
            qsController = Class.forName(CLS_QS_CONTROLLER, false, loader);
        } catch (Throwable ignored) {
            return; // 不是控制中心插件的类加载器
        }
        try {
            enabled = readEnabled();
            installHooks(qsController);
            synchronized (hookedLoaders) {
                hookedLoaders.add(loader);
            }
            log(Log.INFO, TAG, "hooks installed");
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install hooks failed", t);
        }
    }

    private void installHooks(Class<?> qsController) throws Throwable {
        final Method supportMobileTilesStyle =
                qsController.getDeclaredMethod("supportMobileTilesStyle");
        final Method createTile = qsController.getDeclaredMethod("createTile", String.class);

        hook(createTile).intercept(new XposedInterface.Hooker() {
            @Override
            public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
                if (Boolean.TRUE.equals(replacing.get())) {
                    return chain.proceed();
                }
                Object spec = chain.getArg(0);
                if (!"bt".equals(spec)
                        || !enabled
                        || !isExplicitDetailPanelCall()
                        || !isMobileTilesStyle(supportMobileTilesStyle, chain.getThisObject())) {
                    return chain.proceed();
                }

                // 和直接改 APK 一样，以 "hotspot" 正常走完 createTile
                log(Log.INFO, TAG, "detail panel: bt -> hotspot");
                replacing.set(Boolean.TRUE);
                try {
                    Object tile;
                    try {
                        tile = createTile.invoke(chain.getThisObject(), "hotspot");
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (tile == null) {
                        log(Log.WARN, TAG, "createTile(hotspot) returned null");
                    }
                    return tile;
                } finally {
                    replacing.remove();
                }
            }
        });
    }

    /** 只匹配 DetailPanelTilesDelegate.createTiles() 里那一次显式 createTile("bt")。 */
    private static boolean isExplicitDetailPanelCall() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (int i = 0; i < stack.length; i++) {
            StackTraceElement frame = stack[i];
            if (!CLS_QS_CONTROLLER.equals(frame.getClassName())
                    || !"createTile".equals(frame.getMethodName())) {
                continue;
            }
            for (int j = i + 1; j < stack.length; j++) {
                StackTraceElement caller = stack[j];
                String name = caller.getClassName();
                if (name.startsWith("io.github.libxposed.")
                        || name.startsWith("io.github.blueeve04.")) {
                    continue;
                }
                return CLS_DETAIL_TILES.equals(name)
                        && "createTiles".equals(caller.getMethodName());
            }
        }
        return false;
    }

    /** "bt" 小磁贴只在移动数据样式下创建；WiFi 样式下 bt 来自卡片数组，不能动。 */
    private boolean isMobileTilesStyle(Method method, Object controller) {
        try {
            return Boolean.TRUE.equals(method.invoke(controller));
        } catch (Throwable t) {
            log(Log.WARN, TAG, "supportMobileTilesStyle failed", t);
            return false;
        }
    }

    private boolean readEnabled() {
        try {
            return getRemotePreferences(Prefs.GROUP).getBoolean(Prefs.ENABLED, true);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "read prefs failed, assume enabled", t);
            return true;
        }
    }
}
