package site.openlist.player;

import android.content.Context;

final class PlaybackEngine {
    static final int MEDIA3 = 0, VLC = 1, VLC_SOFTWARE = 2, AUTO = 3;
    static int valid(int value) { return value >= MEDIA3 && value <= AUTO ? value : AUTO; }
    static int preferred(Context context) {
        return valid(context.getSharedPreferences("playback", Context.MODE_PRIVATE).getInt("engine", AUTO));
    }
    static void save(Context context, int engine) {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit().putInt("engine", valid(engine)).apply();
    }
    static String[] labels(Context context) {
        return new String[]{context.getString(R.string.engine_media3), context.getString(R.string.engine_vlc),
                context.getString(R.string.engine_vlc_software), context.getString(R.string.engine_auto)};
    }
    static boolean progressive(String title) {
        return MediaType.progressive(title);
    }
    static int forFile(int engine, String title) { return progressive(title) ? valid(engine) : MEDIA3; }
    static int initial(int selection, String title) { return initial(selection, title, MEDIA3); }
    static int initial(int selection, String title, int remembered) {
        int engine = valid(selection) == AUTO ? (remembered >= MEDIA3 && remembered <= VLC_SOFTWARE ? remembered : MEDIA3) : valid(selection);
        return forFile(engine, title);
    }
    static int initial(Context context, int selection, String title) {
        return initial(selection, title, context.getSharedPreferences("playback", Context.MODE_PRIVATE)
                .getInt("ready_" + MediaType.extension(title), MEDIA3));
    }
    static void ready(Context context, String title, int engine) {
        if (progressive(title) && engine >= MEDIA3 && engine <= VLC_SOFTWARE)
            context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit()
                    .putInt("ready_" + MediaType.extension(title), engine).apply();
    }
    static int next(int active, String title) {
        return progressive(title) && active >= MEDIA3 && active < VLC_SOFTWARE ? active + 1 : -1;
    }
}
