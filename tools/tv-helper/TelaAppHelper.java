import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class TelaAppHelper {
    private static final int ICON_SIZE = 256;

    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 2 || !arguments[0].matches("/data/local/tmp/tela-catalog-[a-f0-9]+\\.zip")
                || !(arguments[1].equals("metadata") || arguments[1].equals("icons"))) {
            throw new IllegalArgumentException("Expected Tela output path and metadata/icons mode");
        }
        boolean includeIcons = arguments[1].equals("icons");
        Looper.prepareMainLooper();
        Class<?> threadClass = Class.forName("android.app.ActivityThread");
        Object thread = threadClass.getMethod("systemMain").invoke(null);
        Context system = (Context) threadClass.getMethod("getSystemContext").invoke(thread);
        Context context = system.createPackageContext("com.android.shell", Context.CONTEXT_IGNORE_SECURITY);
        PackageManager manager = context.getPackageManager();
        Map<String, ResolveInfo> launchers = new HashMap<>();
        for (String category : new String[]{Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_LEANBACK_LAUNCHER}) {
            for (ResolveInfo result : manager.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(category), 0)) {
                launchers.put(result.activityInfo.packageName, result);
            }
        }
        JSONArray applications = new JSONArray();
        try (ZipOutputStream archive = new ZipOutputStream(new FileOutputStream(arguments[0]))) {
            for (ApplicationInfo application : manager.getInstalledApplications(0)) {
                JSONObject item = new JSONObject();
                item.put("packageName", application.packageName);
                item.put("system", (application.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
                item.put("enabled", application.enabled);
                ResolveInfo launcher = launchers.get(application.packageName);
                item.put("launchActivity", launcher == null ? JSONObject.NULL : launcher.activityInfo.name);
                try {
                    PackageInfo info = manager.getPackageInfo(application.packageName, 0);
                    item.put("versionCode", Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode);
                    item.put("lastUpdateTime", info.lastUpdateTime);
                    item.put("label", application.loadLabel(manager).toString());
                    if (includeIcons) {
                        Drawable icon = null;
                        int iconResource = launcher != null && launcher.activityInfo.icon != 0 ? launcher.activityInfo.icon : application.icon;
                        if (iconResource != 0) {
                            try {
                                icon = manager.getResourcesForApplication(application).getDrawableForDensity(
                                        iconResource, android.util.DisplayMetrics.DENSITY_XXXHIGH, null);
                            } catch (Exception unavailable) { /* Fall back to PackageManager defaults. */ }
                        }
                        if (icon == null) icon = launcher == null ? application.loadIcon(manager) : launcher.loadIcon(manager);
                        if (icon == null) throw new IllegalStateException("Missing icon");
                        Bitmap bitmap = Bitmap.createBitmap(ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888);
                        try {
                            icon.setBounds(0, 0, ICON_SIZE, ICON_SIZE);
                            icon.setFilterBitmap(true);
                            icon.draw(new Canvas(bitmap));
                            String name = "icons/" + application.packageName + ".png";
                            archive.putNextEntry(new ZipEntry(name));
                            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, archive)) {
                                throw new IllegalStateException("PNG encoding failed");
                            }
                            archive.closeEntry();
                            item.put("icon", name);
                        } finally {
                            bitmap.recycle();
                        }
                    }
                } catch (Exception error) {
                    item.put("error", error.toString());
                }
                applications.put(item);
            }
            JSONObject report = new JSONObject();
            report.put("protocol", 1);
            report.put("iconSize", ICON_SIZE);
            report.put("applications", applications);
            archive.putNextEntry(new ZipEntry("report.json"));
            archive.write(report.toString().getBytes("UTF-8"));
            archive.closeEntry();
        }
        System.out.println("TELA_OK " + applications.length());
        System.exit(0);
    }
}
