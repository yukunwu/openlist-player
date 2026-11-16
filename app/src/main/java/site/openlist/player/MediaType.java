package site.openlist.player;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** File-name rules shared by browsing and both playback engines. */
final class MediaType {
    private static final Pattern EXTENSION = Pattern.compile("\\.([a-z0-9]+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PROGRESSIVE = Pattern.compile("mp4|mkv|m4v|webm|mov|avi|ts|m2ts|flv|wmv");

    static String extension(String title) {
        Matcher match = EXTENSION.matcher(title == null ? "" : title);
        return match.find() ? match.group(1).toLowerCase(java.util.Locale.ROOT) : "";
    }
    static boolean video(String title) { return progressive(title) || mime(title) != null; }
    static boolean progressive(String title) { return PROGRESSIVE.matcher(extension(title)).matches(); }
    static String mime(String title) {
        switch (extension(title)) {
            case "m3u8": return "application/x-mpegURL";
            case "mpd": return "application/dash+xml";
            default: return null;
        }
    }
    static String demux(String title) {
        switch (extension(title)) {
            case "mkv": case "webm": return "mkv";
            case "mp4": case "m4v": case "mov": return "mp4";
            case "ts": case "m2ts": return "ts";
            case "avi": return "avi";
            case "wmv": return "asf";
            default: return "avformat";
        }
    }
}
