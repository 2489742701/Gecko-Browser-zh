package com.example.geckobrowser;

import android.net.Uri;
import android.os.Build;
import android.util.Base64;
import android.util.Log;

import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoWebExecutor;
import org.mozilla.geckoview.WebRequest;
import org.mozilla.geckoview.WebResponse;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Local HTTP server that lets the phone's own video players open HTTPS videos: old Android
 * versions lack current TLS and root certificates, so the bytes are fetched by Gecko (with
 * the page's cookies and referrer) and handed over as plain HTTP on 127.0.0.1.
 *
 * It is not an open proxy: it listens on the loopback address only and every address
 * carries a signature made with a random key, so other apps can only fetch what the
 * browser gave them.
 */
final class VideoProxy {

    /** What a video needs besides its address. */
    static final class Source {
        final String referrer;
        final boolean privateMode;

        Source(String referrer, boolean privateMode) {
            this.referrer = referrer;
            this.privateMode = privateMode;
        }
    }

    private static final String TAG = "GeckoVideoProxy";
    private static final int UPSTREAM_TIMEOUT_MS = 30000;
    private static final int MAX_PLAYLIST_BYTES = 4 * 1024 * 1024;
    private static final int MAX_SOURCES = 20;
    private static VideoProxy instance;

    private final GeckoWebExecutor web;
    private final ServerSocket server;
    private final byte[] key = PasswordVault.random(32);
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private int nextSource = 1;
    private volatile long lastUse = System.currentTimeMillis();

    static synchronized VideoProxy get(GeckoRuntime runtime) throws IOException {
        if (instance == null) {
            instance = new VideoProxy(runtime);
        }
        return instance;
    }

    /** Milliseconds since a player last asked for something, or -1 when never started. */
    static synchronized long idleMs() {
        return instance == null ? -1 : System.currentTimeMillis() - instance.lastUse;
    }

    private VideoProxy(GeckoRuntime runtime) throws IOException {
        web = new GeckoWebExecutor(runtime);
        server = new ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"));
        Thread accept = new Thread(() -> {
            while (true) {
                try {
                    final Socket socket = server.accept();
                    workers.execute(() -> serve(socket));
                } catch (IOException e) {
                    Log.w(TAG, "accept failed", e);
                    return;
                }
            }
        }, "video-proxy");
        accept.setDaemon(true);
        accept.start();
    }

    /** Local address under which a player can open {@code url}. */
    String localUrl(String url, Source source) {
        String id;
        synchronized (sources) {
            id = String.valueOf(nextSource++);
            sources.put(id, source);
            if (sources.size() > MAX_SOURCES) {
                sources.remove(sources.keySet().iterator().next());
            }
        }
        lastUse = System.currentTimeMillis();
        return localUrl(url, id);
    }

    private String localUrl(String url, String id) {
        String encoded = Base64.encodeToString(utf8(url),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        // The real file name goes last: old players pick the format from the extension.
        return "http://127.0.0.1:" + server.getLocalPort() + "/" + id + "/" + sign(id, encoded)
                + "/" + encoded + "/" + fileName(url);
    }

    static boolean looksLikePlaylist(String url) {
        String path = Uri.parse(url).getPath();
        return path != null && path.toLowerCase(Locale.ROOT).endsWith(".m3u8");
    }

    private static String fileName(String url) {
        if (url.startsWith(REPACKED_LIST)) {
            return "index.m3u8";
        } else if (url.startsWith(REPACKED_SEGMENT)) {
            return "video.ts";
        }
        String name = Uri.parse(url).getLastPathSegment();
        if (looksLikePlaylist(url)) {
            return "index.m3u8";
        }
        Matcher ext = Pattern.compile("\\.([A-Za-z0-9]{1,5})$").matcher(name == null ? "" : name);
        return ext.find() ? "video." + ext.group(1).toLowerCase(Locale.ROOT) : "video.mp4";
    }

    private String sign(String id, String encoded) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            StringBuilder hex = new StringBuilder();
            for (byte b : mac.doFinal(utf8(id + "/" + encoded))) {
                hex.append(String.format(Locale.ROOT, "%02x", b));
            }
            return hex.toString();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] utf8(String s) {
        return s.getBytes(java.nio.charset.Charset.forName("UTF-8"));
    }

    /* ---------------- Upstream ---------------- */

    private WebResponse fetch(String url, Source source, String range) throws IOException {
        WebRequest.Builder request = new WebRequest.Builder(url);
        request.header("Accept", "*/*");
        request.header("Accept-Encoding", "identity"); // lengths and ranges must stay exact
        if (range != null) {
            request.header("Range", range);
        }
        if (source.referrer != null && source.referrer.startsWith("http")) {
            request.referrer(source.referrer);
        }
        try {
            WebResponse response = web.fetch(request.build(), source.privateMode
                    ? GeckoWebExecutor.FETCH_FLAGS_PRIVATE
                    : GeckoWebExecutor.FETCH_FLAGS_NONE).poll(UPSTREAM_TIMEOUT_MS);
            if (response == null) {
                throw new IOException("no response");
            }
            response.setReadTimeoutMillis(UPSTREAM_TIMEOUT_MS);
            return response;
        } catch (IOException e) {
            throw e;
        } catch (Throwable e) {
            throw new IOException("Fetching the video failed: " + e);
        }
    }

    private static String header(WebResponse response, String name) {
        for (Map.Entry<String, String> h : response.headers.entrySet()) {
            if (name.equalsIgnoreCase(h.getKey())) {
                return h.getValue();
            }
        }
        return null;
    }

    private static byte[] readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
            if (out.size() > limit) {
                throw new IOException("too large");
            }
        }
        return out.toByteArray();
    }

    /**
     * Of several playlists a page loaded (newest first), the newest master playlist, or the
     * newest one that loads at all. Null when none does. Blocking.
     */
    String pickPlaylist(List<String> urls, Source source) {
        String usable = null;
        for (String url : urls) {
            WebResponse response = null;
            try {
                response = fetch(url, source, null);
                if (response.statusCode >= 400 || response.body == null) {
                    continue;
                }
                String text = new String(readAll(response.body, MAX_PLAYLIST_BYTES), "UTF-8");
                if (text.contains("#EXT-X-STREAM-INF")) {
                    return url;
                }
                if (usable == null && text.contains("#EXTINF")) {
                    usable = url;
                }
            } catch (IOException e) {
                Log.w(TAG, "playlist not usable: " + e.getMessage());
            } finally {
                close(response);
            }
        }
        return usable;
    }

    /* ---------------- Serving ---------------- */

    private void serve(Socket socket) {
        WebResponse upstream = null;
        try {
            socket.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null) {
                return;
            }
            String range = null;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (line.regionMatches(true, 0, "range:", 0, 6)) {
                    range = line.substring(6).trim();
                }
            }
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 32 * 1024);
            String[] request = requestLine.split(" ");
            String[] path = request.length > 1 ? request[1].split("/") : new String[0];
            boolean head = request[0].equals("HEAD");
            Source source = null;
            if (path.length >= 4 && (head || request[0].equals("GET"))
                    && java.security.MessageDigest.isEqual(utf8(sign(path[1], path[3])), utf8(path[2]))) {
                synchronized (sources) {
                    source = sources.get(path[1]);
                }
            }
            if (source == null) {
                respond(out, 404, "Not Found", new LinkedHashMap<>());
                return;
            }
            lastUse = System.currentTimeMillis();
            String url = new String(Base64.decode(path[3], Base64.URL_SAFE), "UTF-8");
            if (url.startsWith(REPACKED_LIST) || url.startsWith(REPACKED_SEGMENT)) {
                serveRepacked(url, path[1], source, head, out);
                return;
            }
            boolean playlist = looksLikePlaylist(url);
            upstream = fetch(url, source, playlist ? null : range);
            String type = header(upstream, "Content-Type");
            playlist |= type != null && type.toLowerCase(Locale.ROOT).contains("mpegurl");

            Map<String, String> headers = new LinkedHashMap<>();
            if (playlist && upstream.statusCode < 300 && upstream.body != null) {
                byte[] body = utf8(rewritePlaylist(
                        new String(readAll(upstream.body, MAX_PLAYLIST_BYTES), "UTF-8"),
                        upstream.uri == null ? url : upstream.uri, path[1], source));
                headers.put("Content-Type", "application/vnd.apple.mpegurl");
                headers.put("Content-Length", String.valueOf(body.length));
                respond(out, 200, "OK", headers);
                if (!head) {
                    out.write(body);
                    out.flush();
                }
                return;
            }
            headers.put("Content-Type", mediaType(type, url));
            for (String name : new String[] {"Content-Length", "Content-Range", "Accept-Ranges"}) {
                String value = header(upstream, name);
                if (value != null) {
                    headers.put(name, value);
                }
            }
            respond(out, upstream.statusCode, "Status", headers);
            if (head || upstream.body == null) {
                return;
            }
            socket.setSoTimeout(0);
            byte[] buffer = new byte[32 * 1024];
            int n;
            while ((n = upstream.body.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                lastUse = System.currentTimeMillis();
            }
            out.flush();
        } catch (IOException e) {
            // Players drop connections all the time (seeking, closing).
            Log.d(TAG, "connection ended: " + e.getMessage());
        } catch (RuntimeException e) {
            Log.w(TAG, "request failed", e);
        } finally {
            close(upstream);
            try {
                socket.close();
            } catch (IOException ignored) {
                // already closed
            }
        }
    }

    private static void close(WebResponse response) {
        if (response != null && response.body != null) {
            try {
                response.body.close();
            } catch (IOException ignored) {
                // nothing left to release
            }
        }
    }

    /** Servers often send videos as octet-stream, which old players refuse. */
    private static String mediaType(String type, String url) {
        String t = type == null ? "" : type.split(";")[0].trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("video/") || t.startsWith("audio/")) {
            return t;
        }
        String name = fileName(url);
        return name.endsWith(".ts") ? "video/mp2t"
                : name.endsWith(".webm") ? "video/webm"
                : name.endsWith(".aac") ? "audio/aac"
                : name.endsWith(".mp4") || name.endsWith(".m4v") ? "video/mp4"
                : t.isEmpty() ? "application/octet-stream" : t;
    }

    private static void respond(OutputStream out, int status, String reason,
            Map<String, String> headers) throws IOException {
        StringBuilder head = new StringBuilder("HTTP/1.1 " + status + " " + reason + "\r\n");
        for (Map.Entry<String, String> h : headers.entrySet()) {
            head.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
        }
        head.append("Connection: close\r\n\r\n");
        out.write(utf8(head.toString()));
        out.flush();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') {
                return line.toString("UTF-8").trim();
            }
            line.write(c);
            if (line.size() > 64 * 1024) {
                throw new IOException("request line too long");
            }
        }
        return line.size() == 0 ? null : line.toString("UTF-8").trim();
    }

    /* ---------------- HLS ---------------- */

    private static final Pattern URI_ATTRIBUTE = Pattern.compile("URI=\"([^\"]*)\"");
    private static final Pattern HEIGHT = Pattern.compile("RESOLUTION=\\d+x(\\d+)");

    /** Points every address in a playlist back at this proxy. */
    private String rewritePlaylist(String text, String base, String id, Source source) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\\r?\\n")) {
            lines.add(line.trim());
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            lines = dropUnplayable(lines);
        }
        List<String> repacked = repackPlaylist(lines, base, id, source);
        if (repacked != null) {
            return android.text.TextUtils.join("\n", repacked) + "\n";
        }
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            if (line.startsWith("#")) {
                Matcher m = URI_ATTRIBUTE.matcher(line);
                StringBuffer replaced = new StringBuffer();
                while (m.find()) {
                    m.appendReplacement(replaced, Matcher.quoteReplacement(
                            "URI=\"" + proxied(base, m.group(1), id) + "\""));
                }
                m.appendTail(replaced);
                out.append(replaced);
            } else if (!line.isEmpty()) {
                out.append(proxied(base, line, id));
            }
            out.append('\n');
        }
        return out.toString();
    }

    private String proxied(String base, String reference, String id) {
        try {
            String url = new java.net.URL(new java.net.URL(base), reference).toString();
            return localUrl(url, id);
        } catch (java.net.MalformedURLException e) {
            return reference; // data: and skd: addresses stay as they are
        }
    }

    /** Old phones: leave out variants they cannot decode or show smoothly. */
    static List<String> dropUnplayable(List<String> lines) {
        List<String> kept = new ArrayList<>();
        boolean any = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("#EXT-X-STREAM-INF") && i + 1 < lines.size()) {
                Matcher height = HEIGHT.matcher(line);
                boolean tooBig = height.find() && Integer.parseInt(height.group(1)) > 720;
                boolean codec = line.matches(".*CODECS=\"[^\"]*(hvc1|hev1|av01|vp09|dvh1)[^\"]*\".*");
                if (tooBig || codec) {
                    i++; // its address line
                    continue;
                }
                any = true;
            }
            kept.add(line);
        }
        return any ? kept : lines;
    }

    /* ---------------- HLS made of MP4 fragments ---------------- */

    // Addresses the proxy answers itself: the video playlist, the audio playlist (or
    // nothing) and, for segments, the segment's number, separated by line breaks.
    private static final String REPACKED_LIST = "repacked-list\n";
    private static final String REPACKED_SEGMENT = "repacked-segment\n";
    private static final int MAX_SEGMENT_BYTES = 48 * 1024 * 1024;
    private static final int MAX_STREAMS = 6;
    private static final int AUDIO_SEGMENTS_KEPT = 4;
    private static final Pattern BYTE_RANGE = Pattern.compile("(\\d+)(?:@(\\d+))?");
    private static final Pattern AUDIO_GROUP = Pattern.compile("[:,]AUDIO=\"([^\"]*)\"");
    private static final Pattern CODECS = Pattern.compile("CODECS=\"([^\"]*)\"");

    /** Part of a file; {@code length} is negative for a whole one. */
    private static final class Part {
        final String url;
        final long offset;
        final long length;

        Part(String url, long offset, long length) {
            this.url = url;
            this.offset = offset;
            this.length = length;
        }

        /** Reads "length@offset"; without an offset it follows {@code previous}. */
        static Part of(String url, String range, Part previous) {
            Matcher m = BYTE_RANGE.matcher(range == null ? "" : range);
            if (!m.find()) {
                return new Part(url, 0, -1);
            }
            long offset = m.group(2) != null ? Long.parseLong(m.group(2))
                    : previous != null && previous.url.equals(url) && previous.length > 0
                            ? previous.offset + previous.length : 0;
            return new Part(url, offset, Long.parseLong(m.group(1)));
        }
    }

    private static final class Segment {
        Part data;
        Part init;
        double start; // seconds since the start of the playlist
        String duration;
        boolean discontinuity;
    }

    /** One playlist of MP4 fragments, with what was read from it. */
    private static final class Stream {
        final List<Segment> segments = new ArrayList<>();
        final Map<Part, List<FragmentedMp4.Track>> tracks = new java.util.HashMap<>();
        final LinkedHashMap<Integer, List<FragmentedMp4.Sample>> samples = new LinkedHashMap<>();
        int firstNumber;
        String targetDuration = "10";
        boolean ended;
        boolean usable = true;
    }

    private final LinkedHashMap<String, Stream> streams = new LinkedHashMap<>();

    /**
     * Android's player cannot read HLS made of MP4 fragments. Returns a playlist whose
     * segments this proxy repacks as MPEG-TS, or null when the playlist can stay as it is
     * (ordinary TS) or cannot be repacked (encrypted, or not H.264).
     */
    private List<String> repackPlaylist(List<String> lines, String base, String id, Source source) {
        boolean master = false;
        for (String line : lines) {
            if (line.startsWith("#EXT-X-MAP")) {
                Stream stream = parseStream(lines, base);
                return stream.usable ? repackedList(stream, base, "", id) : null;
            }
            master |= line.startsWith("#EXT-X-STREAM-INF");
        }
        if (!master) {
            return null;
        }
        List<String> out = new ArrayList<>();
        out.add("#EXTM3U");
        boolean checked = false;
        for (int i = 0; i + 1 < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.startsWith("#EXT-X-STREAM-INF")) {
                continue;
            }
            Matcher codecs = CODECS.matcher(line);
            if (codecs.find() && !codecs.group(1).contains("avc")) {
                continue; // sound only, or a codec that does not fit
            }
            String video = absolute(base, lines.get(i + 1));
            if (!checked) {
                // All variants of a video are packed the same way: look at one.
                try {
                    Stream stream = stream(video, id, source, true);
                    if (!stream.usable) {
                        return null;
                    }
                } catch (IOException e) {
                    return null;
                }
                checked = true;
            }
            Matcher group = AUDIO_GROUP.matcher(line);
            String audio = group.find() ? audioOf(lines, group.group(1), base) : "";
            out.add(line.replaceAll(",(AUDIO|SUBTITLES|VIDEO|CLOSED-CAPTIONS)=(\"[^\"]*\"|[^,]*)", ""));
            out.add(localUrl(REPACKED_LIST + video + "\n" + audio, id));
        }
        return checked ? out : null;
    }

    private static String absolute(String base, String reference) {
        try {
            return new java.net.URL(new java.net.URL(base), reference).toString();
        } catch (java.net.MalformedURLException e) {
            return reference;
        }
    }

    /** The default sound track of a group, else its first; empty when inside the video. */
    private static String audioOf(List<String> lines, String group, String base) {
        String found = "";
        for (String line : lines) {
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")
                    && line.contains("GROUP-ID=\"" + group + "\"")) {
                Matcher uri = URI_ATTRIBUTE.matcher(line);
                String url = uri.find() ? absolute(base, uri.group(1)) : "";
                if (line.contains("DEFAULT=YES")) {
                    return url;
                }
                if (found.isEmpty()) {
                    found = url;
                }
            }
        }
        return found;
    }

    private static Stream parseStream(List<String> lines, String base) {
        Stream stream = new Stream();
        Part init = null;
        Part previous = null;
        String range = null;
        String duration = "0";
        double time = 0;
        boolean discontinuity = false;
        for (String line : lines) {
            if (line.startsWith("#EXT-X-MAP:")) {
                Matcher uri = URI_ATTRIBUTE.matcher(line);
                Matcher bytes = Pattern.compile("BYTERANGE=\"([^\"]*)\"").matcher(line);
                if (uri.find()) {
                    init = Part.of(absolute(base, uri.group(1)),
                            bytes.find() ? bytes.group(1) : null, null);
                }
            } else if (line.startsWith("#EXT-X-KEY") && !line.contains("METHOD=NONE")) {
                stream.usable = false;
            } else if (line.startsWith("#EXT-X-BYTERANGE:")) {
                range = line.substring(17);
            } else if (line.startsWith("#EXTINF:")) {
                duration = line.substring(8).split(",")[0].trim();
            } else if (line.startsWith("#EXT-X-TARGETDURATION:")) {
                stream.targetDuration = line.substring(22).trim();
            } else if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                try {
                    stream.firstNumber = Integer.parseInt(line.substring(22).trim());
                } catch (NumberFormatException e) {
                    stream.usable = false;
                }
            } else if (line.startsWith("#EXT-X-ENDLIST")) {
                stream.ended = true;
            } else if (line.equals("#EXT-X-DISCONTINUITY")) {
                discontinuity = true;
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                Segment segment = new Segment();
                segment.data = Part.of(absolute(base, line), range, previous);
                segment.init = init;
                segment.start = time;
                segment.duration = duration;
                segment.discontinuity = discontinuity;
                stream.segments.add(segment);
                stream.usable &= init != null;
                previous = segment.data;
                range = null;
                discontinuity = false;
                try {
                    time += Double.parseDouble(duration);
                } catch (NumberFormatException e) {
                    stream.usable = false;
                }
            }
        }
        stream.usable &= !stream.segments.isEmpty();
        return stream;
    }

    /** The playlist at {@code url}; read again when {@code refresh} is set and it is live. */
    private Stream stream(String url, String id, Source source, boolean refresh)
            throws IOException {
        String key = id + "\n" + url;
        Stream known;
        synchronized (streams) {
            known = streams.get(key);
        }
        if (known != null && (known.ended || !refresh)) {
            return known;
        }
        WebResponse response = fetch(url, source, null);
        try {
            if (response.statusCode >= 400 || response.body == null) {
                throw new IOException("playlist: HTTP " + response.statusCode);
            }
            String text = new String(readAll(response.body, MAX_PLAYLIST_BYTES), "UTF-8");
            List<String> lines = new ArrayList<>();
            for (String line : text.split("\\r?\\n")) {
                lines.add(line.trim());
            }
            Stream stream = parseStream(lines, response.uri == null ? url : response.uri);
            synchronized (streams) {
                streams.remove(key);
                streams.put(key, stream);
                if (streams.size() > MAX_STREAMS) {
                    streams.remove(streams.keySet().iterator().next());
                }
            }
            return stream;
        } finally {
            close(response);
        }
    }

    private List<String> repackedList(Stream stream, String video, String audio, String id) {
        List<String> out = new ArrayList<>();
        out.add("#EXTM3U");
        out.add("#EXT-X-VERSION:3");
        out.add("#EXT-X-TARGETDURATION:" + stream.targetDuration);
        out.add("#EXT-X-MEDIA-SEQUENCE:" + stream.firstNumber);
        for (int i = 0; i < stream.segments.size(); i++) {
            Segment segment = stream.segments.get(i);
            if (segment.discontinuity) {
                out.add("#EXT-X-DISCONTINUITY");
            }
            out.add("#EXTINF:" + segment.duration + ",");
            out.add(localUrl(REPACKED_SEGMENT + video + "\n" + audio + "\n"
                    + (stream.firstNumber + i), id));
        }
        if (stream.ended) {
            out.add("#EXT-X-ENDLIST");
        }
        return out;
    }

    private void serveRepacked(String address, String id, Source source, boolean head,
            OutputStream out) throws IOException {
        String[] parts = address.split("\n", -1);
        byte[] body;
        String type;
        try {
            if (address.startsWith(REPACKED_LIST)) {
                type = "application/vnd.apple.mpegurl";
                body = utf8(android.text.TextUtils.join("\n", repackedList(
                        stream(parts[1], id, source, true), parts[1], parts[2], id)) + "\n");
            } else {
                type = "video/mp2t";
                body = repack(parts[1], parts[2], Integer.parseInt(parts[3]), id, source);
            }
        } catch (IOException e) {
            Log.w(TAG, "repacking failed: " + e.getMessage());
            respond(out, 502, "Bad Gateway", new LinkedHashMap<>());
            return;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", type);
        headers.put("Content-Length", String.valueOf(body.length));
        respond(out, 200, "OK", headers);
        if (!head) {
            out.write(body);
            out.flush();
        }
        lastUse = System.currentTimeMillis();
    }

    private byte[] repack(String videoUrl, String audioUrl, int number, String id, Source source)
            throws IOException {
        Stream video = stream(videoUrl, id, source, false);
        int index = number - video.firstNumber;
        if (index < 0 || index >= video.segments.size()) {
            throw new IOException("no such segment");
        }
        List<FragmentedMp4.Sample> pictures = new ArrayList<>();
        List<FragmentedMp4.Sample> sound = new ArrayList<>();
        for (FragmentedMp4.Sample sample : load(video, index, source)) {
            (sample.track.video ? pictures : sound).add(sample);
        }
        if (pictures.isEmpty()) {
            throw new IOException("no H.264 video in the segment");
        }
        if (!audioUrl.isEmpty()) {
            long from = index == 0 ? Long.MIN_VALUE : pictures.get(0).decodeTime;
            long to = index == video.segments.size() - 1 && video.ended ? Long.MAX_VALUE
                    : pictures.get(pictures.size() - 1).endTime;
            sound = soundBetween(audioUrl, video.segments.get(index).start, from, to, id, source);
        }
        return FragmentedMp4.toTransportStream(pictures, sound);
    }

    /** Sound for a stretch of the video; its segments are cut at other places. */
    private List<FragmentedMp4.Sample> soundBetween(String url, double start, long from, long to,
            String id, Source source) throws IOException {
        Stream audio = stream(url, id, source, false);
        if (!audio.ended) {
            audio = stream(url, id, source, true);
        }
        int count = audio.segments.size();
        int index = 0;
        while (index + 1 < count && audio.segments.get(index + 1).start <= start) {
            index++;
        }
        synchronized (audio) {
            // The playlist's times are rounded; the frames' own times decide.
            while (index > 0 && first(load(audio, index, source)) > from) {
                index--;
            }
            List<FragmentedMp4.Sample> found = new ArrayList<>();
            for (; index < count; index++) {
                List<FragmentedMp4.Sample> samples = load(audio, index, source);
                for (FragmentedMp4.Sample sample : samples) {
                    if (!sample.track.video && sample.decodeTime >= from
                            && sample.decodeTime < to) {
                        found.add(sample);
                    }
                }
                if (!samples.isEmpty() && samples.get(samples.size() - 1).endTime >= to) {
                    break;
                }
            }
            return found;
        }
    }

    private static long first(List<FragmentedMp4.Sample> samples) {
        return samples.isEmpty() ? Long.MAX_VALUE : samples.get(0).decodeTime;
    }

    private List<FragmentedMp4.Sample> load(Stream stream, int index, Source source)
            throws IOException {
        int number = stream.firstNumber + index;
        List<FragmentedMp4.Sample> samples;
        List<FragmentedMp4.Track> tracks;
        Segment segment = stream.segments.get(index);
        synchronized (stream) {
            samples = stream.samples.get(number);
            tracks = stream.tracks.get(segment.init);
        }
        if (samples != null) {
            return samples;
        }
        if (tracks == null) {
            tracks = FragmentedMp4.parseInit(download(segment.init, source));
        }
        samples = FragmentedMp4.parseSegment(download(segment.data, source),
                segment.data.offset, tracks);
        synchronized (stream) {
            stream.tracks.put(segment.init, tracks);
            // Neighbouring video segments share sound; pictures are needed only once.
            if (!samples.isEmpty() && !samples.get(0).track.video) {
                stream.samples.put(number, samples);
                if (stream.samples.size() > AUDIO_SEGMENTS_KEPT) {
                    stream.samples.remove(stream.samples.keySet().iterator().next());
                }
            }
        }
        return samples;
    }

    private byte[] download(Part part, Source source) throws IOException {
        WebResponse response = fetch(part.url, source, part.length < 0 ? null
                : "bytes=" + part.offset + "-" + (part.offset + part.length - 1));
        try {
            if (response.statusCode >= 400 || response.body == null) {
                throw new IOException("segment: HTTP " + response.statusCode);
            }
            if (part.length >= 0 && response.statusCode != 206) {
                throw new IOException("the server ignores ranges");
            }
            byte[] data = readAll(response.body, MAX_SEGMENT_BYTES);
            if (part.length >= 0 && data.length != part.length) {
                throw new IOException("segment cut short");
            }
            return data;
        } finally {
            close(response);
        }
    }
}
