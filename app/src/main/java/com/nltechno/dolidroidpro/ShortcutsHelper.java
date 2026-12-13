package com.nltechno.dolidroidpro;

import java.util.ArrayList;
import java.util.List;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.util.Log;

/**
 * Helper to publish the saved URLs as launcher shortcuts (long press on the application icon)
 */
public class ShortcutsHelper {

    private static final String LOG_TAG = "DoliDroidLogShortcutsHelper";
    public static final String ACTION_OPEN_SHORTCUT = "com.nltechno.dolidroidpro.OPEN_SHORTCUT";
    public static final String EXTRA_SHORTCUT_KEY = "shortcutKey";
    private static final int MAX_SHORTCUTS = 10;    // Note: some launchers show no more than 4 shortcuts
    // Hosts of local networks (127.0.0.* and 192.168.0.*) are not published as shortcuts
    private static final String EXCLUDED_HOSTS_REGEX = "^(127\\.0\\.0|192\\.168\\.0)\\.\\d+([:/].*)?$";

    /**
     * Return the key of a saved URL. The password of a basic auth URL is never included, so it is not shared with the launcher.
     */
    public static String getShortcutKey(PredefinedUrl predefinedUrl) {
        String login = predefinedUrl.getBasicAuthLogin();
        return predefinedUrl.getScheme() + "://" + ("".equals(login) ? "" : login + "@") + predefinedUrl.getDomainUrl();
    }

    /**
     * Return the saved URL matching a shortcut key, or null if the URL is no more in the list.
     */
    public static PredefinedUrl findByShortcutKey(List<PredefinedUrl> listOfUrls, String shortcutKey) {
        if (listOfUrls == null || shortcutKey == null) {
            return null;
        }
        for (PredefinedUrl predefinedUrl : listOfUrls) {
            if (shortcutKey.equals(getShortcutKey(predefinedUrl))) {
                return predefinedUrl;
            }
        }
        return null;
    }

    /**
     * Replace the dynamic shortcuts of the application with the first saved URLs (local network hosts excluded).
     */
    public static void updateShortcuts(Context context, List<PredefinedUrl> listOfUrls) {
        ShortcutManager shortcutManager = context.getSystemService(ShortcutManager.class);
        if (shortcutManager == null || listOfUrls == null) {
            return;
        }
        try {
            int max = Math.min(MAX_SHORTCUTS, shortcutManager.getMaxShortcutCountPerActivity());
            List<ShortcutInfo> shortcuts = new ArrayList<>();
            for (int i = 0; i < listOfUrls.size() && shortcuts.size() < max; i++) {
                if (!isExcludedHost(listOfUrls.get(i))) {
                    shortcuts.add(buildShortcut(context, listOfUrls.get(i), shortcuts.size()));
                }
            }
            shortcutManager.setDynamicShortcuts(shortcuts);
            Log.d(LOG_TAG, "updateShortcuts nb of shortcuts=" + shortcuts.size());
        } catch (Exception e) {
            Log.d(LOG_TAG, "Can't update shortcuts " + e.getMessage());
        }
    }

    private static boolean isExcludedHost(PredefinedUrl predefinedUrl) {
        return predefinedUrl.getDomainUrl().matches(EXCLUDED_HOSTS_REGEX);
    }

    private static ShortcutInfo buildShortcut(Context context, PredefinedUrl predefinedUrl, int rank) {
        String key = getShortcutKey(predefinedUrl);
        String label = predefinedUrl.getDomainUrl().replaceAll("/+$", "");

        Intent intent = new Intent(context, MainActivity.class);
        intent.setAction(ACTION_OPEN_SHORTCUT);
        intent.putExtra(EXTRA_SHORTCUT_KEY, key);

        return new ShortcutInfo.Builder(context, key)
                .setShortLabel(label)
                .setLongLabel(label)
                .setIcon(Icon.createWithResource(context, R.drawable.ic_baseline_dns_24))
                .setRank(rank)
                .setIntent(intent)
                .build();
    }
}
