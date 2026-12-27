package com.example.geckobrowser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Repacks fragmented MP4 segments (H.264 and AAC) as MPEG-TS. Android's own player only
 * understands HLS made of TS segments, while many sites serve HLS made of MP4 fragments,
 * with the sound in separate files. Nothing is decoded: the frames are copied.
 */
final class FragmentedMp4 {

    private static final int CLOCK = 90000;
    /** Keeps all time stamps positive. */
    private static final long TIME_OFFSET = CLOCK;
    private static final int PMT_PID = 0x1000;
    private static final int VIDEO_PID = 0x100;
    private static final int AUDIO_PID = 0x101;
    private static final int AUDIO_FRAMES_PER_PACKET = 6;

    private FragmentedMp4() {
    }

    /** One track, as described by an initialization segment. */
    static final class Track {
        int id;
        boolean video;
        long timescale;
        int defaultDuration;
        int defaultSize;
        // Video: SPS and PPS with start codes, and the size of the NAL length fields.
        byte[] parameterSets;
        int lengthSize;
        // Audio: what the ADTS headers need.
        int profile;
        int frequencyIndex;
        int channels;
    }

    /** A frame inside a downloaded segment. Times in 90 kHz units. */
    static final class Sample {
        Track track;
        byte[] data;
        int offset;
        int size;
        long decodeTime;
        long showTime;
        long endTime;
    }

    /* ---------------- Reading ---------------- */

    private static int u8(byte[] d, int o) {
        return d[o] & 0xFF;
    }

    private static int u16(byte[] d, int o) {
        return u8(d, o) << 8 | u8(d, o + 1);
    }

    private static long u32(byte[] d, int o) {
        return (long) u16(d, o) << 16 | u16(d, o + 2);
    }

    private static long u64(byte[] d, int o) {
        return u32(d, o) << 32 | u32(d, o + 4);
    }

    /** The boxes between {@code from} and {@code to}: {type, start of content, end}. */
    private static List<int[]> boxes(byte[] d, int from, int to) {
        List<int[]> found = new ArrayList<>();
        int at = from;
        while (at + 8 <= to) {
            long size = u32(d, at);
            int header = 8;
            if (size == 1 && at + 16 <= to) {
                size = u64(d, at + 8);
                header = 16;
            } else if (size == 0) {
                size = to - at;
            }
            if (size < header || size > to - at) {
                break;
            }
            found.add(new int[] {(int) u32(d, at + 4), at + header, at + (int) size});
            at += (int) size;
        }
        return found;
    }

    private static int type(String name) {
        return name.charAt(0) << 24 | name.charAt(1) << 16 | name.charAt(2) << 8 | name.charAt(3);
    }

    private static int[] child(byte[] d, int[] parent, String name) {
        if (parent != null) {
            for (int[] box : boxes(d, parent[1], parent[2])) {
                if (box[0] == type(name)) {
                    return box;
                }
            }
        }
        return null;
    }

    /** Tracks of an initialization segment that can be repacked. */
    static List<Track> parseInit(byte[] d) throws IOException {
        List<Track> tracks = new ArrayList<>();
        try {
            int[] moov = child(d, new int[] {0, 0, d.length}, "moov");
            if (moov == null) {
                throw new IOException("no moov box");
            }
            for (int[] trak : boxes(d, moov[1], moov[2])) {
                if (trak[0] == type("trak")) {
                    Track track = parseTrack(d, trak);
                    if (track != null) {
                        tracks.add(track);
                    }
                }
            }
            int[] mvex = child(d, moov, "mvex");
            for (int[] trex : mvex == null ? new ArrayList<int[]>() : boxes(d, mvex[1], mvex[2])) {
                for (Track track : tracks) {
                    if (trex[0] == type("trex") && u32(d, trex[1] + 4) == track.id) {
                        track.defaultDuration = (int) u32(d, trex[1] + 12);
                        track.defaultSize = (int) u32(d, trex[1] + 16);
                    }
                }
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("broken initialization segment");
        }
        return tracks;
    }

    private static Track parseTrack(byte[] d, int[] trak) {
        int[] tkhd = child(d, trak, "tkhd");
        int[] mdia = child(d, trak, "mdia");
        int[] mdhd = child(d, mdia, "mdhd");
        int[] stsd = child(d, child(d, child(d, mdia, "minf"), "stbl"), "stsd");
        if (tkhd == null || mdhd == null || stsd == null) {
            return null;
        }
        Track track = new Track();
        track.id = (int) u32(d, tkhd[1] + (u8(d, tkhd[1]) == 1 ? 20 : 12));
        track.timescale = u32(d, mdhd[1] + (u8(d, mdhd[1]) == 1 ? 20 : 12));
        if (track.timescale <= 0) {
            return null;
        }
        for (int[] entry : boxes(d, stsd[1] + 8, stsd[2])) {
            if (entry[0] == type("avc1") || entry[0] == type("avc3")) {
                int[] avcC = child(d, new int[] {0, entry[1] + 78, entry[2]}, "avcC");
                if (avcC != null) {
                    track.video = true;
                    readAvcConfig(d, avcC[1], track);
                    return track;
                }
            } else if (entry[0] == type("mp4a")) {
                int[] esds = child(d, new int[] {0, entry[1] + 28, entry[2]}, "esds");
                if (esds != null && readAacConfig(d, esds[1] + 4, esds[2], track)) {
                    return track;
                }
            }
        }
        return null; // another codec, or encrypted
    }

    private static void readAvcConfig(byte[] d, int at, Track track) {
        track.lengthSize = (u8(d, at + 4) & 3) + 1;
        ByteArrayOutputStream sets = new ByteArrayOutputStream();
        int pos = at + 5;
        for (int kind = 0; kind < 2; kind++) { // SPS, then PPS
            int count = u8(d, pos++) & (kind == 0 ? 0x1F : 0xFF);
            for (int i = 0; i < count; i++) {
                int size = u16(d, pos);
                sets.write(START_CODE, 0, START_CODE.length);
                sets.write(d, pos + 2, size);
                pos += 2 + size;
            }
        }
        track.parameterSets = sets.toByteArray();
    }

    /** Finds the AudioSpecificConfig in the MPEG-4 descriptors. */
    private static boolean readAacConfig(byte[] d, int at, int end, Track track) {
        while (at + 2 <= end) {
            int tag = u8(d, at++);
            int size = 0;
            int b;
            do {
                b = u8(d, at++);
                size = size << 7 | b & 0x7F;
            } while ((b & 0x80) != 0);
            if (tag == 3) { // elementary stream: look inside
                int flags = u8(d, at + 2);
                at += 3 + ((flags & 0x80) != 0 ? 2 : 0) + ((flags & 0x20) != 0 ? 2 : 0);
                if ((flags & 0x40) != 0) {
                    at += 1 + u8(d, at);
                }
            } else if (tag == 4) { // decoder configuration: look inside
                int codec = u8(d, at);
                if (codec != 0x40 && codec != 0x66 && codec != 0x67 && codec != 0x68) {
                    return false; // MP3, AC-3...
                }
                at += 13;
            } else if (tag == 5) {
                int bits = u16(d, at) << 16 | (size > 2 ? u16(d, at + 2) : 0);
                int object = bits >>> 27;
                track.frequencyIndex = bits >>> 23 & 15;
                track.channels = bits >>> 19 & 15;
                if (object == 5 || object == 29) {
                    object = 2; // HE-AAC: the header describes its AAC-LC core
                }
                if (object < 1 || object > 4 || track.frequencyIndex > 12
                        || track.channels < 1 || track.channels > 7) {
                    return false;
                }
                track.profile = object - 1;
                return true;
            } else {
                at += size;
            }
        }
        return false;
    }

    /**
     * Frames of the given tracks in one media segment, which starts at byte
     * {@code fileOffset} of its file.
     */
    static List<Sample> parseSegment(byte[] d, long fileOffset, List<Track> tracks)
            throws IOException {
        List<Sample> samples = new ArrayList<>();
        try {
            int boxStart = 0;
            for (int[] moof : boxes(d, 0, d.length)) {
                if (moof[0] == type("moof")) {
                    for (int[] traf : boxes(d, moof[1], moof[2])) {
                        if (traf[0] == type("traf")) {
                            parseFragment(d, traf, boxStart, fileOffset, tracks, samples);
                        }
                    }
                }
                boxStart = moof[2];
            }
        } catch (IndexOutOfBoundsException e) {
            throw new IOException("broken segment");
        }
        return samples;
    }

    private static void parseFragment(byte[] d, int[] traf, int moofStart, long fileOffset,
            List<Track> tracks, List<Sample> samples) throws IOException {
        int[] tfhd = child(d, traf, "tfhd");
        int[] tfdt = child(d, traf, "tfdt");
        if (tfhd == null) {
            throw new IOException("no fragment header");
        }
        Track track = null;
        for (Track t : tracks) {
            if (t.id == u32(d, tfhd[1] + 4)) {
                track = t;
            }
        }
        if (track == null) {
            return;
        }
        if (tfdt == null) {
            throw new IOException("no fragment time");
        }
        int flags = (int) u32(d, tfhd[1]);
        int at = tfhd[1] + 8;
        long base = moofStart;
        if ((flags & 0x1) != 0) {
            base = u64(d, at) - fileOffset;
            at += 8;
        }
        at += (flags & 0x2) != 0 ? 4 : 0;
        long defaultDuration = track.defaultDuration;
        long defaultSize = track.defaultSize;
        if ((flags & 0x8) != 0) {
            defaultDuration = u32(d, at);
            at += 4;
        }
        if ((flags & 0x10) != 0) {
            defaultSize = u32(d, at);
        }
        long time = u8(d, tfdt[1]) == 1 ? u64(d, tfdt[1] + 4) : u32(d, tfdt[1] + 4);
        long dataAt = base;
        for (int[] trun : boxes(d, traf[1], traf[2])) {
            if (trun[0] != type("trun")) {
                continue;
            }
            int run = (int) u32(d, trun[1]);
            int count = (int) u32(d, trun[1] + 4);
            at = trun[1] + 8;
            if ((run & 0x1) != 0) {
                dataAt = base + (int) u32(d, at);
                at += 4;
            }
            at += (run & 0x4) != 0 ? 4 : 0;
            for (int i = 0; i < count; i++) {
                long duration = defaultDuration;
                long size = defaultSize;
                long delay = 0;
                if ((run & 0x100) != 0) {
                    duration = u32(d, at);
                    at += 4;
                }
                if ((run & 0x200) != 0) {
                    size = u32(d, at);
                    at += 4;
                }
                at += (run & 0x400) != 0 ? 4 : 0;
                if ((run & 0x800) != 0) {
                    delay = (int) u32(d, at); // version 0 is unsigned, but never this large
                    at += 4;
                }
                if (dataAt < 0 || size < 0 || dataAt + size > d.length) {
                    throw new IOException("frame outside its segment");
                }
                Sample sample = new Sample();
                sample.track = track;
                sample.data = d;
                sample.offset = (int) dataAt;
                sample.size = (int) size;
                sample.decodeTime = time * CLOCK / track.timescale;
                sample.showTime = (time + delay) * CLOCK / track.timescale;
                time += duration;
                sample.endTime = time * CLOCK / track.timescale;
                samples.add(sample);
                dataAt += size;
            }
        }
    }

    /* ---------------- Writing ---------------- */

    private static final byte[] START_CODE = {0, 0, 0, 1};
    private static final byte[] FRAME_DELIMITER = {0, 0, 0, 1, 9, (byte) 0xF0};

    /** One TS segment with these frames; each list in decoding order. */
    static byte[] toTransportStream(List<Sample> video, List<Sample> audio) throws IOException {
        int size = 0;
        for (Sample s : video) {
            size += s.size + 600;
        }
        for (Sample s : audio) {
            size += s.size + 100;
        }
        TsWriter ts = new TsWriter(size + size / 30 + 16 * 1024);
        ts.tables(!audio.isEmpty());
        int nextAudio = 0;
        for (int i = 0; i < video.size(); i++) {
            Sample frame = video.get(i);
            while (nextAudio < audio.size()
                    && audio.get(nextAudio).decodeTime <= frame.decodeTime) {
                nextAudio = writeAudio(ts, audio, nextAudio);
            }
            long decodeTime = Math.min(frame.decodeTime, frame.showTime);
            byte[] data = annexB(frame, i == 0);
            ts.packet(VIDEO_PID, 0xE0, data, data.length, frame.showTime, decodeTime,
                    i == video.size() - 1);
        }
        while (nextAudio < audio.size()) {
            nextAudio = writeAudio(ts, audio, nextAudio);
        }
        return ts.out.toByteArray();
    }

    /** H.264 frame with start codes instead of lengths. */
    private static byte[] annexB(Sample s, boolean first) throws IOException {
        ByteArrayOutputStream nals = new ByteArrayOutputStream(s.size + 64);
        int at = s.offset;
        int end = s.offset + s.size;
        boolean key = first;
        int lengthSize = s.track.lengthSize;
        while (at + lengthSize < end) {
            long length = 0;
            for (int i = 0; i < lengthSize; i++) {
                length = length << 8 | u8(s.data, at++);
            }
            if (length > end - at) {
                throw new IOException("broken video frame");
            }
            int kind = length == 0 ? 9 : u8(s.data, at) & 0x1F;
            if (kind != 9) { // the delimiter is written below, exactly once
                key |= kind == 5;
                nals.write(START_CODE, 0, START_CODE.length);
                nals.write(s.data, at, (int) length);
            }
            at += (int) length;
        }
        byte[] sets = key ? s.track.parameterSets : new byte[0];
        byte[] body = nals.toByteArray();
        byte[] frame = new byte[FRAME_DELIMITER.length + sets.length + body.length];
        System.arraycopy(FRAME_DELIMITER, 0, frame, 0, FRAME_DELIMITER.length);
        System.arraycopy(sets, 0, frame, FRAME_DELIMITER.length, sets.length);
        System.arraycopy(body, 0, frame, FRAME_DELIMITER.length + sets.length, body.length);
        return frame;
    }

    /** Writes a few AAC frames as one packet; returns the index of the next frame. */
    private static int writeAudio(TsWriter ts, List<Sample> audio, int from) throws IOException {
        int to = Math.min(audio.size(), from + AUDIO_FRAMES_PER_PACKET);
        ByteArrayOutputStream frames = new ByteArrayOutputStream(4096);
        for (Sample s : audio.subList(from, to)) {
            Track t = s.track;
            int length = s.size + 7;
            if (length > 0x1FFF) {
                throw new IOException("AAC frame too large");
            }
            frames.write(0xFF);
            frames.write(0xF1);
            frames.write(t.profile << 6 | t.frequencyIndex << 2 | t.channels >> 2);
            frames.write((t.channels & 3) << 6 | length >> 11);
            frames.write(length >> 3);
            frames.write((length & 7) << 5 | 0x1F);
            frames.write(0xFC);
            frames.write(s.data, s.offset, s.size);
        }
        byte[] data = frames.toByteArray();
        long time = audio.get(from).showTime;
        ts.packet(AUDIO_PID, 0xC0, data, data.length, time, time, to == audio.size());
        return to;
    }

    private static final class TsWriter {
        final ByteArrayOutputStream out;
        private final int[] counters = new int[2]; // video, audio

        TsWriter(int size) {
            out = new ByteArrayOutputStream(size);
        }

        void tables(boolean withAudio) {
            table(0, new byte[] {0, 0, (byte) 0xB0, 13, 0, 1, (byte) 0xC1, 0, 0, 0, 1,
                    (byte) (0xE0 | PMT_PID >> 8), (byte) PMT_PID});
            byte[] pmt = {0, 2, (byte) 0xB0, (byte) (withAudio ? 23 : 18), 0, 1, (byte) 0xC1, 0, 0,
                    (byte) (0xE0 | VIDEO_PID >> 8), (byte) VIDEO_PID, (byte) 0xF0, 0,
                    0x1B, (byte) (0xE0 | VIDEO_PID >> 8), (byte) VIDEO_PID, (byte) 0xF0, 0,
                    0x0F, (byte) (0xE0 | AUDIO_PID >> 8), (byte) AUDIO_PID, (byte) 0xF0, 0};
            table(PMT_PID, withAudio ? pmt : Arrays.copyOf(pmt, pmt.length - 5));
        }

        /** {@code section} starts with the pointer field, which the checksum leaves out. */
        private void table(int pid, byte[] section) {
            byte[] packet = new byte[188];
            Arrays.fill(packet, (byte) 0xFF);
            packet[0] = 0x47;
            packet[1] = (byte) (0x40 | pid >> 8);
            packet[2] = (byte) pid;
            packet[3] = 0x10;
            System.arraycopy(section, 0, packet, 4, section.length);
            int crc = -1;
            for (int i = 1; i < section.length; i++) {
                crc ^= section[i] << 24;
                for (int bit = 0; bit < 8; bit++) {
                    crc = crc < 0 ? crc << 1 ^ 0x04C11DB7 : crc << 1;
                }
            }
            for (int i = 0; i < 4; i++) {
                packet[4 + section.length + i] = (byte) (crc >> 24 - 8 * i);
            }
            out.write(packet, 0, packet.length);
        }

        private static void time(byte[] d, int at, int prefix, long t) {
            d[at] = (byte) (prefix << 4 | (t >> 30 & 7) << 1 | 1);
            d[at + 1] = (byte) (t >> 22);
            d[at + 2] = (byte) (t >> 14 | 1);
            d[at + 3] = (byte) (t >> 7);
            d[at + 4] = (byte) (t << 1 | 1);
        }

        /**
         * One frame (PES packet). The last one of a stream is spread over more TS packets, so
         * that their number is a multiple of 16: every segment then starts with counter 0
         * without a jump, at which players would throw away the frame before it.
         */
        void packet(int pid, int streamId, byte[] data, int length, long showTime,
                long decodeTime, boolean last) {
            boolean isVideo = pid == VIDEO_PID;
            boolean both = decodeTime != showTime;
            byte[] pes = new byte[(both ? 19 : 14) + length];
            pes[2] = 1;
            pes[3] = (byte) streamId;
            int size = pes.length - 6;
            if (!isVideo && size <= 0xFFFF) {
                pes[4] = (byte) (size >> 8);
                pes[5] = (byte) size;
            }
            pes[6] = (byte) 0x84; // the data starts with a frame
            pes[7] = (byte) (both ? 0xC0 : 0x80);
            pes[8] = (byte) (both ? 10 : 5);
            time(pes, 9, both ? 3 : 2, showTime + TIME_OFFSET);
            if (both) {
                time(pes, 14, 1, decodeTime + TIME_OFFSET);
            }
            System.arraycopy(data, 0, pes, both ? 19 : 14, length);

            int stream = isVideo ? 0 : 1;
            int clockSize = isVideo ? 8 : 0;
            int packets = (pes.length + clockSize + 183) / 184;
            if (last) {
                packets += (16 - (counters[stream] + packets) % 16) % 16;
            }
            int at = 0;
            byte[] ts = new byte[188];
            for (int left = packets; left > 0; left--) {
                boolean start = at == 0;
                int adaptation = start ? clockSize : 0; // including its length byte
                int payload = Math.min(184 - adaptation, pes.length - at - (left - 1));
                adaptation = 184 - payload;
                ts[0] = 0x47;
                ts[1] = (byte) ((start ? 0x40 : 0) | pid >> 8);
                ts[2] = (byte) pid;
                ts[3] = (byte) ((adaptation > 0 ? 0x30 : 0x10) | counters[stream]);
                counters[stream] = counters[stream] + 1 & 15;
                if (adaptation > 0) {
                    ts[4] = (byte) (adaptation - 1);
                    if (adaptation > 1) {
                        Arrays.fill(ts, 5, 4 + adaptation, (byte) 0xFF);
                        ts[5] = 0;
                        if (start && isVideo) {
                            long clock = decodeTime + TIME_OFFSET - CLOCK / 5;
                            ts[5] = 0x10;
                            ts[6] = (byte) (clock >> 25);
                            ts[7] = (byte) (clock >> 17);
                            ts[8] = (byte) (clock >> 9);
                            ts[9] = (byte) (clock >> 1);
                            ts[10] = (byte) (clock << 7 | 0x7E);
                            ts[11] = 0;
                        }
                    }
                }
                System.arraycopy(pes, at, ts, 4 + adaptation, payload);
                at += payload;
                out.write(ts, 0, ts.length);
            }
        }
    }
}
