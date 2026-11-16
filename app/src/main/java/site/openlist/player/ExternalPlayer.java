package site.openlist.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ExternalPlayer {
    static AlertDialog show(Activity activity, String url, String title, Runnable launched) {
        if (!Policy.mediaUrl(url) || activity.isFinishing() || activity.isDestroyed()) return null;
        Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), "video/*")
                .putExtra(Intent.EXTRA_TITLE, title);
        List<ComponentName> targets = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        Set<ComponentName> seen = new HashSet<>();
        for (ResolveInfo match : activity.getPackageManager().queryIntentActivities(view, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)) {
            if (match.activityInfo == null || !match.activityInfo.exported
                    || activity.getPackageName().equals(match.activityInfo.packageName)) continue;
            ComponentName component = new ComponentName(match.activityInfo.packageName, match.activityInfo.name);
            if (!seen.add(component)) continue;
            targets.add(component);
            labels.add(match.loadLabel(activity.getPackageManager()).toString());
        }
        if (targets.isEmpty()) {
            Toast.makeText(activity, R.string.install_player, Toast.LENGTH_LONG).show();
            return null;
        }
        return TvChoiceDialog.show(activity, activity.getString(R.string.choose_player), labels.toArray(new String[0]), index -> {
            try {
                // Only the user-selected component receives the URL, never the OpenList session.
                activity.startActivity(new Intent(view).setComponent(targets.get(index)));
                if (launched != null) launched.run();
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(activity, R.string.external_player_unavailable, Toast.LENGTH_LONG).show();
            }
        });
    }
}
