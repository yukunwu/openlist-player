package site.openlist.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Own the focus chain instead of relying on an OEM resolver's touch-only layout. */
final class TvChoiceDialog {
    interface Selection { void choose(int index); }

    static AlertDialog show(Activity activity, String title, String[] labels, Selection selection) {
        return show(activity, title, labels, -1, selection);
    }

    static AlertDialog show(Activity activity, String title, String[] labels, int selected, Selection selection) {
        if (labels.length == 0) throw new IllegalArgumentException("Empty choices");
        LinearLayout rows = new LinearLayout(activity);
        rows.setOrientation(LinearLayout.VERTICAL);
        int pad = TvStyle.dp(activity, 12);
        rows.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.addView(rows);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setView(scroll).create();
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean checked = i == selected;
            Button row = TvStyle.button(activity, (checked ? "\u2713  " : "") + labels[i], v -> {
                dialog.dismiss();
                selection.choose(index);
            });
            row.setContentDescription(labels[i]);
            row.setSelected(checked);
            row.setBackground(TvStyle.browserFocus(true, checked));
            row.setId(View.generateViewId());
            row.setFocusableInTouchMode(true);
            row.setOnKeyListener((v, key, event) -> {
                if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) return true;
                if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        int next = (index + (key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : labels.length - 1)) % labels.length;
                        rows.getChildAt(next).requestFocus();
                    }
                    return true;
                }
                return false;
            });
            rows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        int initialFocus = selected >= 0 && selected < labels.length ? selected : 0;
        dialog.setOnShowListener(ignored -> rows.getChildAt(initialFocus).requestFocus());
        dialog.show();
        return dialog;
    }
}
