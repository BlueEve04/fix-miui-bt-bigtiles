package io.github.blueeve04.hotspottile;

import android.util.Log;

import androidx.annotation.NonNull;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 热点磁贴 —— LSPosed 入口（libxposed API 101）。
 *
 * 作用：在系统界面组件（miui.systemui.plugin）的二级详情面板里，把 createTiles() 中
 * 硬编码创建的那一张 "bt" 小磁贴换成 "hotspot"。
 *
 * 只在该方法执行期间生效：createTile 在其它调用方（主面板卡片、WiFi 样式的 bt 卡片）
 * 仍然保持 "bt"，不会误伤。
 */
public class HotspotTileModule extends XposedModule {

    private static final String TAG = "HotspotTile";

    private static final String PKG_PLUGIN = "miui.systemui.plugin";
    private static final String CLS_QS_CONTROLLER =
            "miui.systemui.controlcenter.qs.QSController";
    private static final String CLS_DETAIL_TILES =
            "miui.systemui.controlcenter.panel.secondary.detail.DetailPanelTilesDelegate";

    /** 当前线程是否正处于 DetailPanelTilesDelegate.createTiles() 调用内。 */
    private final ThreadLocal<Boolean> inCreateTiles = new ThreadLocal<>();

    private Method supportMobileTilesStyle;
    private boolean installed;

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        if (!PKG_PLUGIN.equals(param.getPackageName())) {
            return;
        }
        synchronized (this) {
            if (installed) {
                return;
            }
            try {
                installHooks(param);
                installed = true;
                log(Log.INFO, TAG, "hooks installed (" + param.getPackageName() + ")");
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "install hooks failed", t);
            }
        }
    }

    private void installHooks(@NonNull PackageReadyParam param) throws Throwable {
        ClassLoader loader = param.getClassLoader();
        Class<?> qsController;
        try {
            qsController = Class.forName(CLS_QS_CONTROLLER, false, loader);
        } catch (Throwable primary) {
            // 个别版本的自定义 AppComponentFactory 会把默认类加载器与插件类加载器分开
            ClassLoader fallback = param.getDefaultClassLoader();
            if (fallback == null || fallback == loader) {
                throw primary;
            }
            qsController = Class.forName(CLS_QS_CONTROLLER, false, fallback);
        }

        supportMobileTilesStyle = qsController.getDeclaredMethod("supportMobileTilesStyle");
        Method createTile = qsController.getDeclaredMethod("createTile", String.class);

        hook(createTile).intercept(new XposedInterface.Hooker() {
            @Override
            public Object intercept(@NonNull XposedInterface.Chain chain) throws Throwable {
                Object spec = chain.getArg(0);
                if ("bt".equals(spec)
                        && Boolean.TRUE.equals(inCreateTiles.get())
                        && isEnabled()
                        && isMobileTilesStyle(chain.getThisObject())) {
                    log(Log.DEBUG, TAG, "detail panel: bt -> hotspot");
                    return chain.proceed(new Object[]{"hotspot"});
                }
                return chain.proceed();
            }
        });

        Class<?> detailTiles = Class.forName(CLS_DETAIL_TILES, false, qsController.getClassLoader());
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

    /** "bt" 小磁贴只在移动数据样式下创建；WiFi 样式下 bt 来自卡片数组，不能替换。 */
    private boolean isMobileTilesStyle(Object controller) {
        try {
            return Boolean.TRUE.equals(supportMobileTilesStyle.invoke(controller));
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
