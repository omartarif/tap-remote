package app.tapremote.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns a YouTube link shared on the phone into one that SmartTube, or the YouTube app, opens on the TV.
 * The TV gets a vnd.youtube link: with an https link it would first ask which app or browser to use.
 */
public final class YouTubeLink {
    private static final Pattern LINK = Pattern.compile(
            "(?:https?://|\\b)(?:[a-z]+\\.)?(youtu\\.be|youtube\\.com|youtube-nocookie\\.com)/(\\S+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHORT = Pattern.compile("^([\\w-]{11})(?![\\w-])");
    private static final Pattern PATH = Pattern.compile("^(?:shorts|live|embed|v)/([\\w-]{11})(?![\\w-])");
    private static final Pattern QUERY = Pattern.compile("[?&]v=([\\w-]{11})(?![\\w-])");
    private static final Pattern TIME = Pattern.compile("[?&#](?:t|start|time_continue)=(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s?)?(?![\\w])");
    private static final Pattern LIST = Pattern.compile("^playlist/?\\?(?:\\S*&)?list=([\\w-]+)");
    private static final Pattern CHANNEL = Pattern.compile("^(@[^/?#\\s]+|channel/UC[\\w-]+)");

    private YouTubeLink() {}

    /** The link for the TV, or null if the text has no YouTube video, playlist or channel in it. */
    public static String forTv(String text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text);
        while (m.find()) {
            String rest = m.group(2);
            Matcher id = m.group(1).equalsIgnoreCase("youtu.be") ? SHORT.matcher(rest) : PATH.matcher(rest);
            boolean video = id.find();
            if (!video) {
                id = QUERY.matcher(rest);
                video = id.find();
            }
            // Only the video, even when it was shared from a playlist: with both, SmartTube shows the list instead.
            if (video) {
                long start = seconds(rest);
                return "vnd.youtube://" + id.group(1) + (start > 0 ? "?t=" + start : "");
            }
            Matcher list = LIST.matcher(rest);
            if (list.find()) return "vnd.youtube://www.youtube.com/playlist?list=" + list.group(1);
            Matcher channel = CHANNEL.matcher(rest);
            if (channel.find()) return "vnd.youtube://www.youtube.com/" + channel.group(1);
        }
        return null;
    }

    private static long seconds(String rest) {
        Matcher t = TIME.matcher(rest);
        if (!t.find()) return 0;
        long total = 0;
        for (int i = 1; i <= 3; i++) {
            String part = t.group(i);
            total = total * 60 + (part == null || part.length() > 6 ? 0 : Long.parseLong(part));
        }
        return total;
    }
}
