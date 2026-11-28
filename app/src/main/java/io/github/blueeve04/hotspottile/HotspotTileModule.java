package io.github.blueeve04.hotspottile;

import android.content.Context;
import android.content.ContextWrapper;
import android.util.Log;

import androidx.annotation.NonNull;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * BT 磁贴修复 —— LSPosed 入口（libxposed API 101）。
 *
 * 作用：DetailPanelTilesDelegate.createTiles() 里硬编码创建了一张 "bt" 小磁贴，
 * 这张磁贴会让二级详情面板的过渡动画出问题。这里在 createTiles() 执行期间拦截
 * QSController.createTile("bt")，把 spec 改成 "hotspot"（任意非 "bt" 的值都行），
 * 让 tiles map 里不再有 "bt"，动画路径随之跳过。
 *
 * 关键：控制中心插件虽然来自 miui.systemui.plugin，但运行在 com.android.systemui
 * 进程，由宿主通过 createPackageContext 加载。插件类加载器要从宿主的
 * PluginInstance$PluginFactory.createPluginContext 返回值里取（与 HyperCeiler 相同）。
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

    /** 当前线程是否正处于 DetailPanelTilesDelegate.createTiles() 调用内。 */
    private final ThreadLocal<Boolean> inCreateTiles = new ThreadLocal<>();

    private final Set<ClassLoader> hookedLoaders =
            Collections.newSetFromMap(new WeakHashMap<>());

    private volatile boolean factoryHookInstalled;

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

    /**
     * 在 SystemUI 宿主进程里 hook 插件工厂，拿每个插件 ContextWrapper 的类加载器。
     */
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
            installHooks(qsController, loader);
            synchronized (hookedLoaders) {
                hookedLoaders.add(loader);
            }
            log(Log.INFO, TAG, "hooks installed");
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install hooks failed", t);
        }
    }

    private void installHooks(Class<?> qsController, ClassLoader loader) throws Throwable {
        final Method supportMobileTilesStyle =
                qsController.getDeclaredMethod("supportMobileTilesStyle");
        Method createTile = qsController.getDeclaredMethod("createTile", String.class);

        hook(createTile).intercept(new XposedInterface.Hooker() {
            @Override
            public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
                Object spec = chain.getArg(0);
                if ("bt".equals(spec)
                        && Boolean.TRUE.equals(inCreateTiles.get())
                        && isEnabled()
                        && isMobileTilesStyle(supportMobileTilesStyle, chain.getThisObject())) {
                    // 把 spec 换掉，tiles map 里就不会再有 "bt"
                    log(Log.DEBUG, TAG, "detail panel: bt -> hotspot");
                    return chain.proceed(new Object[]{"hotspot"});
                }
                return chain.proceed();
            }
        });

        Class<?> detailTiles = Class.forName(CLS_DETAIL_TILES, false, loader);
        Method createTiles = detailTiles.getDeclaredMethod("createTiles");
        hook(createTiles).intercept(new XposedInterface.Hooker() {
            @Override
            public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
                inCreateTiles.set(Boolean.TRUE);
                try {
                    return chain.proceed();
                } finally {
                    inCreateTiles.remove();
                }
            }
        });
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

    private boolean isEnabled() {
        try {
            return getRemotePreferences(Prefs.GROUP).getBoolean(Prefs.ENABLED, true);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "read prefs failed, assume enabled", t);
            return true;
        }
    }
}
