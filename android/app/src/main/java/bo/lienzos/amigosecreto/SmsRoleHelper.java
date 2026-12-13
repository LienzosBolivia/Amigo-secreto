package bo.lienzos.amigosecreto;

import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.provider.Telephony;

public final class SmsRoleHelper {

    private static final String PREFS_NAME = "amigo_role_prefs";
    private static final String KEY_PREV_SMS_PKG = "prev_sms_pkg";

    private SmsRoleHelper() {
    }

    public static boolean isDefaultSmsApp(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = context.getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                return roleManager.isRoleHeld(RoleManager.ROLE_SMS);
            }
        }
        String defaultPkg = Telephony.Sms.getDefaultSmsPackage(context);
        return context.getPackageName().equals(defaultPkg);
    }

    public static void rememberPreviousDefaultSmsApp(Context context) {
        String current = Telephony.Sms.getDefaultSmsPackage(context);
        if (current != null && !current.isEmpty() && !current.equals(context.getPackageName())) {
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            prefs.edit().putString(KEY_PREV_SMS_PKG, current).apply();
        }
    }

    public static String getPreviousSmsAppPackage(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_PREV_SMS_PKG, null);
    }

    public static String getPreviousSmsAppLabel(Context context) {
        String pkg = getPreviousSmsAppPackage(context);
        if (pkg == null || pkg.isEmpty()) {
            return null;
        }
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence label = pm.getApplicationLabel(info);
            return label != null ? label.toString() : null;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    public static Intent createRequestDefaultSmsIntent(Context context) {
        rememberPreviousDefaultSmsApp(context);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager roleManager = context.getSystemService(RoleManager.class);
            if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_SMS)) {
                return roleManager.createRequestRoleIntent(RoleManager.ROLE_SMS);
            }
        }
        Intent intent = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
        intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.getPackageName());
        return intent;
    }

    public static Intent createRestoreDefaultSmsIntent(Context context) {
        PackageManager pm = context.getPackageManager();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent defaultAppsIntent = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
            if (defaultAppsIntent.resolveActivity(pm) != null) {
                return defaultAppsIntent;
            }
        } else {
            String prevPkg = getPreviousSmsAppPackage(context);
            if (prevPkg != null && !prevPkg.isEmpty()) {
                Intent changeIntent = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
                changeIntent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, prevPkg);
                if (changeIntent.resolveActivity(pm) != null) {
                    return changeIntent;
                }
            }
            Intent defaultAppsIntent = new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS);
            if (defaultAppsIntent.resolveActivity(pm) != null) {
                return defaultAppsIntent;
            }
        }
        return new Intent(Settings.ACTION_SETTINGS);
    }

    public static Intent createAppDetailsIntent(Context context) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.fromParts("package", context.getPackageName(), null));
        return intent;
    }
}
