package cc.linho.pudding.nativeshare;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.libxposed.api.XposedModule;

public final class NativeShare extends XposedModule {
    private static final String TARGET = "com.wibo.bigbang.ocr";
    private static final String UTILS = TARGET + ".file.utils.";
    private static final String TAG = "PuddingNativeShare";

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!TARGET.equals(param.getPackageName())) return;
        ClassLoader loader = param.getClassLoader();
        try {
            Class<?> handler = loader.loadClass(UTILS + "c1");
            Field context = field(handler, "a");
            Method fileUri = handler.getDeclaredMethod("n", String.class);
            Method closeOptions = handler.getDeclaredMethod("h");
            installFileHook(loader, context, fileUri, closeOptions);
            installImageHook(loader, context, fileUri, closeOptions);
        } catch (ReflectiveOperationException | RuntimeException error) {
            log(Log.ERROR, TAG, "无法安装分享入口，请核对布丁扫描版本", error);
        }
    }

    private void installFileHook(ClassLoader loader, Field context, Method fileUri,
                                 Method closeOptions) throws ReflectiveOperationException {
        // Both branches of i0.run() show the file-target sheet after export.
        Class<?> task = loader.loadClass(UTILS + "i0");
        Field owner = field(task, "s");
        Field mime = field(task, "t");
        Field path = field(task, "u");
        hook(task.getDeclaredMethod("run")).intercept(chain -> {
            Object handler;
            try {
                Object runnable = chain.getThisObject();
                handler = owner.get(runnable);
                String filename = (String) path.get(runnable);
                ArrayList<Uri> streams = new ArrayList<>(1);
                streams.add(toUri(fileUri, filename));
                launch((Context) context.get(handler), streams, fileType(filename, (String) mime.get(runnable)));
            } catch (ReflectiveOperationException | RuntimeException error) {
                log(Log.WARN, TAG, "文件分享失败，使用应用面板", error);
                return chain.proceed();
            }
            finishShare(closeOptions, handler);
            return null;
        });
    }

    private void installImageHook(ClassLoader loader, Field context, Method fileUri,
                                  Method closeOptions) throws ReflectiveOperationException {
        // Only case 0 opens the target sheet. Other cases perform export or save.
        Class<?> task = loader.loadClass(UTILS + "f0");
        Field branch = field(task, "r");
        Field owner = field(task, "s");
        Field selection = field(task, "t");
        Class<?> scanFile = loader.loadClass(TARGET + ".file.bean.ScanFile");
        Method imagePath = loader.loadClass("be.d").getDeclaredMethod("j", scanFile);
        hook(task.getDeclaredMethod("run")).intercept(chain -> {
            Object runnable = chain.getThisObject();
            if (branch.getInt(runnable) != 0) return chain.proceed();
            Object handler;
            try {
                handler = owner.get(runnable);
                List<?> pages = (List<?>) selection.get(runnable);
                ArrayList<Uri> streams = new ArrayList<>(pages.size());
                String mime = null;
                for (Object page : pages) {
                    String path = (String) imagePath.invoke(null, page);
                    streams.add(toUri(fileUri, path));
                    String type = fileType(path, "image/*");
                    mime = mime == null || mime.equals(type) ? type : "image/*";
                }
                launch((Context) context.get(handler), streams, mime);
            } catch (ReflectiveOperationException | RuntimeException error) {
                log(Log.WARN, TAG, "图片分享失败，使用应用面板", error);
                return chain.proceed();
            }
            finishShare(closeOptions, handler);
            return null;
        });
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Uri toUri(Method fileUri, String path) throws ReflectiveOperationException {
        if (path == null || !new File(path).isFile()) {
            throw new IllegalArgumentException("导出文件不存在");
        }
        return (Uri) fileUri.invoke(null, path);
    }

    private static String fileType(String path, String fallback) {
        String name = new File(path).getName();
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String extension = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
            if (type != null) return type;
        }
        if ("image/jpg".equals(fallback)) return "image/jpeg";
        if ("application/pdf*".equals(fallback)) return "application/pdf";
        if ("application/zip*".equals(fallback)) return "application/zip";
        return fallback == null ? "application/octet-stream" : fallback;
    }

    private static void launch(Context context, ArrayList<Uri> streams, String mime) {
        if (streams.isEmpty()) throw new IllegalArgumentException("没有可分享的文件");
        Intent send;
        if (streams.size() == 1) {
            send = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, streams.get(0));
        } else {
            send = new Intent(Intent.ACTION_SEND_MULTIPLE)
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams);
        }
        ClipData clips = new ClipData(null, new String[]{mime}, new ClipData.Item(streams.get(0)));
        for (int i = 1; i < streams.size(); i++) clips.addItem(new ClipData.Item(streams.get(i)));
        send.setType(mime);
        send.setClipData(clips);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent chooser = Intent.createChooser(send, null);
        if (!(context instanceof Activity)) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(chooser);
    }

    private void finishShare(Method closeOptions, Object handler) {
        // The original target-click callback closes the underlying export options.
        try {
            closeOptions.invoke(handler);
        } catch (ReflectiveOperationException | RuntimeException error) {
            log(Log.WARN, TAG, "系统分享已打开，关闭导出选项失败", error);
        }
    }
}
