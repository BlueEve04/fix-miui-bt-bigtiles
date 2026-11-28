package io.github.blueeve04.hotspottile;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * BT 磁贴修复 —— LSPosed 入口（libxposed API 101）。
 *
 * 静态类替换方案：
 * 模块 assets 里带一个只含修改后 DetailPanelTilesDelegate 类的 patch.dex；
 * 在宿主创建插件 Context 时，把这个 dex 插到插件 ClassLoader 的 DexPathList
 * 最前面，让插件直接加载修改后的字节码（bt → hotspot）。
 *
 * 不 hook createTiles / createTile 等任何 tile 方法，避免运行时插桩影响
 * 二级详情面板的展开动画。
 */
public class HotspotTileModule extends XposedModule {

    private static final String TAG = "BtTileFix";

    private static final String PKG_HOST = "com.android.systemui";
    private static final String PKG_PLUGIN = "miui.systemui.plugin";

    private static final String CLS_PLUGIN_FACTORY =
            "com.android.systemui.shared.plugins.PluginInstance$PluginFactory";
    private static final String ASSET_DEX = "assets/patch.dex";
    private static final String CACHE_DEX = "btfix_patch.dex";

    private final Set<ClassLoader> injected =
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
            // 兼容插件运行在独立进程的 ROM
            injectPatch(loader, null);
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
                            if (result instanceof ContextWrapper) {
                                ClassLoader pluginLoader =
                                        ((ContextWrapper) result).getClassLoader();
                                injectPatch(pluginLoader, chain.getThisObject());
                            }
                        } catch (Throwable t) {
                            log(Log.WARN, TAG, "inject plugin dex failed", t);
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

    private synchronized void injectPatch(ClassLoader loader, Object factory) {
        if (loader == null) {
            return;
        }
        synchronized (injected) {
            if (injected.contains(loader)) {
                return;
            }
        }
        try {
            File patch = extractPatchDex(factory);
            if (patch == null) {
                return;
            }
            Object dexFile = loadDexFile(patch);
            if (dexFile == null) {
                return;
            }
            Object element = makeElement(dexFile);
            if (element == null) {
                log(Log.ERROR, TAG, "cannot build DexPathList.Element");
                return;
            }
            Object pathList = getPathList(loader);
            if (pathList == null) {
                log(Log.ERROR, TAG, "loader has no pathList: " + loader.getClass().getName());
                return;
            }
            Field elementsField = pathList.getClass().getDeclaredField("dexElements");
            elementsField.setAccessible(true);
            Object[] old = (Object[]) elementsField.get(pathList);
            Object[] elements = (Object[]) Array.newInstance(
                    old.getClass().getComponentType(), old.length + 1);
            elements[0] = element;
            System.arraycopy(old, 0, elements, 1, old.length);
            elementsField.set(pathList, elements);

            synchronized (injected) {
                injected.add(loader);
            }
            log(Log.INFO, TAG, "patched dex injected (elements=" + elements.length + ")");
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "inject patch dex failed", t);
        }
    }

    /** 从模块 APK 的 assets/patch.dex 解出到可写缓存目录。 */
    private File extractPatchDex(Object factory) throws Exception {
        ApplicationInfo info = getModuleApplicationInfo();
        if (info == null || info.sourceDir == null) {
            log(Log.ERROR, TAG, "module sourceDir is null");
            return null;
        }
        File cache = findWritableCacheDir(factory);
        if (cache == null) {
            log(Log.ERROR, TAG, "no writable cache dir");
            return null;
        }
        File out = new File(cache, CACHE_DEX);
        if (out.exists() && !out.delete()) {
            log(Log.WARN, TAG, "cannot delete old patch dex");
        }
        try (ZipFile zip = new ZipFile(info.sourceDir)) {
            ZipEntry entry = zip.getEntry(ASSET_DEX);
            if (entry == null) {
                log(Log.ERROR, TAG, "asset missing: " + ASSET_DEX);
                return null;
            }
            try (InputStream in = zip.getInputStream(entry);
                 FileOutputStream fos = new FileOutputStream(out)) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    fos.write(buffer, 0, n);
                }
            }
        }
        // ART 拒绝加载可写 dex：必须设为只读
        if (!out.setReadOnly() || out.canWrite()) {
            log(Log.WARN, TAG, "patch dex still writable, trying chmod");
            try {
                android.system.Os.chmod(out.getAbsolutePath(), 0444);
            } catch (Throwable t) {
                log(Log.WARN, TAG, "chmod patch dex failed", t);
            }
        }
        if (out.canWrite()) {
            log(Log.ERROR, TAG, "patch dex is still writable: " + out);
            return null;
        }
        return out;
    }

    private File findWritableCacheDir(Object factory) {
        // 1) 插件工厂对象里持有的宿主 Context
        if (factory != null) {
            try {
                for (Field field : factory.getClass().getDeclaredFields()) {
                    if (!Context.class.isAssignableFrom(field.getType())) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(factory);
                    if (value instanceof Context) {
                        File dir = ((Context) value).getCacheDir();
                        if (isWritable(dir)) {
                            return dir;
                        }
                    }
                }
            } catch (Throwable t) {
                log(Log.WARN, TAG, "scan factory context failed", t);
            }
        }
        // 2) 当前进程的 Application
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method current = activityThread.getDeclaredMethod("currentApplication");
            current.setAccessible(true);
            Application app = (Application) current.invoke(null);
            if (app != null && isWritable(app.getCacheDir())) {
                return app.getCacheDir();
            }
        } catch (Throwable t) {
            log(Log.WARN, TAG, "currentApplication failed", t);
        }
        return null;
    }

    private static boolean isWritable(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return false;
        }
        try {
            File probe = File.createTempFile("btfix", ".tmp", dir);
            //noinspection ResultOfMethodCallIgnored
            probe.delete();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private Object loadDexFile(File file) throws Exception {
        Class<?> dexFileClass = Class.forName("dalvik.system.DexFile");
        try {
            Constructor<?> constructor = dexFileClass.getDeclaredConstructor(File.class);
            constructor.setAccessible(true);
            return constructor.newInstance(file);
        } catch (NoSuchMethodException ignored) {
            Method loadDex = dexFileClass.getDeclaredMethod(
                    "loadDex", String.class, String.class, int.class);
            loadDex.setAccessible(true);
            return loadDex.invoke(null, file.getAbsolutePath(),
                    file.getAbsolutePath() + ".odex", 0);
        }
    }

    private Object makeElement(Object dexFile) throws Exception {
        Class<?> elementClass = Class.forName("dalvik.system.DexPathList$Element");
        // 优先找单参数 (DexFile) 构造器
        for (Constructor<?> constructor : elementClass.getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length == 1
                    && "dalvik.system.DexFile".equals(types[0].getName())) {
                constructor.setAccessible(true);
                return constructor.newInstance(dexFile);
            }
        }
        // 其他版本：找到带 DexFile 的多参数构造器，其余参数填默认值
        for (Constructor<?> constructor : elementClass.getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            Object[] args = new Object[types.length];
            boolean hasDex = false;
            boolean supported = true;
            for (int i = 0; i < types.length; i++) {
                String name = types[i].getName();
                if ("dalvik.system.DexFile".equals(name)) {
                    args[i] = dexFile;
                    hasDex = true;
                } else if (types[i] == boolean.class) {
                    args[i] = false;
                } else if (types[i] == int.class) {
                    args[i] = 0;
                } else if (types[i] == long.class) {
                    args[i] = 0L;
                } else if (!types[i].isPrimitive()) {
                    args[i] = null;
                } else {
                    supported = false;
                    break;
                }
            }
            if (supported && hasDex) {
                try {
                    constructor.setAccessible(true);
                    return constructor.newInstance(args);
                } catch (Throwable ignored) {
                    // 继续尝试下一个
                }
            }
        }
        return null;
    }

    private Object getPathList(ClassLoader loader) throws Exception {
        Class<?> type = loader.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField("pathList");
                field.setAccessible(true);
                return field.get(loader);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        return null;
    }
}
