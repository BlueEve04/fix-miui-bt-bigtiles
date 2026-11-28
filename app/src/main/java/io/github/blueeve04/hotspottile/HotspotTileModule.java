package io.github.blueeve04.hotspottile;

import android.content.Context;
import android.content.ContextWrapper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.NonNull;

import java.lang.reflect.Method;
import java.util.Map;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * BT 磁贴修复 —— LSPosed 入口（libxposed API 101）。
 *
 * 目标：DetailPanelTilesDelegate.createTiles() 里硬编码创建的那张 "bt" 小磁贴。
 * 为了尽量不干扰面板的展开动画，这里不再 hook 全局的 QSController.createTile，
 * 只在 createTiles() 执行完之后，从 tiles/views map 里移除那张 bt 小磁贴。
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
    private static final String CLS_DETAIL_TILES =
            "miui.systemui.controlcenter.panel.secondary.detail.DetailPanelTilesDelegate";
    private static final String CLS_SMALL_TILE_VIEW =
            "miui.systemui.controlcenter.qs.tileview.QSTileItemIconView";

    private volatile boolean factoryHookInstalled;
    private volatile boolean installed;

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

    private synchronized void tryInstall(ClassLoader loader) {
        if (installed || loader == null) {
            return;
        }
        Class<?> detailTiles;
        try {
            detailTiles = Class.forName(CLS_DETAIL_TILES, false, loader);
        } catch (Throwable ignored) {
            return; // 不是控制中心插件的类加载器
        }
        try {
            final Method getTiles = detailTiles.getDeclaredMethod("getTiles");
            final Method getViews = detailTiles.getDeclaredMethod("getViews");
            getTiles.setAccessible(true);
            getViews.setAccessible(true);

            Method createTiles = detailTiles.getDeclaredMethod("createTiles");
            hook(createTiles).intercept(new XposedInterface.Hooker() {
                @Override
                public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
                    Object result = chain.proceed();
                    try {
                        dropBtSmallTile(chain.getThisObject(), getTiles, getViews);
                    } catch (Throwable t) {
                        log(Log.WARN, TAG, "drop bt tile failed", t);
                    }
                    return result;
                }
            });
            installed = true;
            log(Log.INFO, TAG, "hooks installed");
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install hooks failed", t);
        }
    }

    /**
     * 只移除 createTiles() 里硬编码创建的那张 bt 小磁贴。
     * WiFi 样式下 bt 是 QSCardItemView 大卡片，不能动。
     */
    private void dropBtSmallTile(Object delegate, Method getTiles, Method getViews) throws Exception {
        Map<?, ?> views = (Map<?, ?>) getViews.invoke(delegate);
        Object view = views.get("bt");
        if (view == null) {
            return;
        }
        if (!CLS_SMALL_TILE_VIEW.equals(view.getClass().getName())) {
            return;
        }
        Map<?, ?> tiles = (Map<?, ?>) getTiles.invoke(delegate);
        views.remove("bt");
        tiles.remove("bt");
        if (view instanceof View) {
            ViewParent parent = ((View) view).getParent();
            if (parent instanceof ViewGroup) {
                ((ViewGroup) parent).removeView((View) view);
            }
        }
        log(Log.INFO, TAG, "dropped bt small tile");
    }
}
