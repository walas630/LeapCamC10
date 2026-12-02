package com.plai.leapcam;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;

/**
 * Minimal offline Annex-B H.264 -> MP4 remuxer for Leapmotor C10's 2x2 AVM file.
 * No video re-encoding, third-party codec, internet connection, or native library.
 * The 25-fps default is based on reported C10 dashcam files; user can override.
 * Experimental: may require refinement after testing a real C10 USB sample.
 */
public final class H264ToMp4 {
    private H264ToMp4() { }
    public interface Progress { void update(int percent); }

    private static final class Nal {
        final int dataStart, end;
        final int type;
        Nal(int dataStart, int end, int type) {
            this.dataStart = dataStart;
            this.end = end;
            this.type = type;
        }
    }

    private static ArrayList<Nal> findNals(MappedByteBuffer buf) {
        final int size = buf.limit();
        ArrayList<Nal> result = new ArrayList<>();
        int currentDataStart = -1;
        int i = 0;
        while (i + 3 < size) {
            int prefix = 0;
            if (buf.get(i) == 0 && buf.get(i + 1) == 0) {
                if (buf.get(i + 2) == 1) prefix = 3;
                else if (buf.get(i + 2) == 0 && buf.get(i + 3) == 1) prefix = 4;
            }
            if (prefix > 0) {
                if (currentDataStart >= 0 && i > currentDataStart) {
                    int type = buf.get(currentDataStart) & 0x1F;
                    result.add(new Nal(currentDataStart, i, type));
                }
                currentDataStart = i + prefix;
                i += prefix;
            } else {
                i++;
            }
        }
        if (currentDataStart >= 0 && currentDataStart < size) {
            result.add(new Nal(currentDataStart, size, buf.get(currentDataStart) & 0x1F));
        }
        return result;
    }

    private static byte[] readNal(MappedByteBuffer source, Nal nal) {
        byte[] data = new byte[nal.end - nal.dataStart];
        ByteBuffer copy = source.asReadOnlyBuffer();
        copy.position(nal.dataStart);
        copy.get(data);
        return data;
    }

    private static ByteBuffer csd(MappedByteBuffer source, Nal nal) {
        byte[] data = readNal(source, nal);
        ByteBuffer csd = ByteBuffer.allocate(4 + data.length);
        csd.put(new byte[] {0, 0, 0, 1});
        csd.put(data);
        csd.flip();
        return csd;
    }

    /** True for an H.264 slice beginning at macroblock 0 (ue(v) = 0 -> first bit 1). */
    private static boolean firstMbIsZero(MappedByteBuffer source, Nal n) {
        int i = n.dataStart + 1; // skip 1-byte NAL header
        return i < n.end && (source.get(i) & 0x80) != 0;
    }

    private static void appendNal(ByteArrayOutputStream packet, MappedByteBuffer src, Nal n) {
        packet.write(0); packet.write(0); packet.write(0); packet.write(1);
        byte[] data = readNal(src, n);
        packet.write(data, 0, data.length);
    }

    private static void writeFrame(MediaMuxer muxer, int track, ByteArrayOutputStream packet,
                                   boolean keyFrame, long frameNumber, int fps) {
        byte[] bytes = packet.toByteArray();
        if (bytes.length == 0) return;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        info.set(0, bytes.length, frameNumber * 1_000_000L / fps,
                keyFrame ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
        muxer.writeSampleData(track, ByteBuffer.wrap(bytes), info);
    }

    public static void convert(File input, File output, int fps, Progress progress) throws IOException {
        if (fps < 1 || fps > 120) throw new IOException("FPS fuera de rango");
        if (input.length() < 100) throw new IOException("El archivo está vacío o es demasiado pequeño");
        if (input.length() >= Integer.MAX_VALUE)
            throw new IOException("Archivo superior a 2 GB: aún no admitido");

        try (FileInputStream in = new FileInputStream(input);
             FileChannel channel = in.getChannel()) {
            MappedByteBuffer source = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size());
            ArrayList<Nal> nals = findNals(source);
            Nal sps = null, pps = null;
            for (Nal n : nals) {
                if (n.type == 7 && sps == null) sps = n;
                if (n.type == 8 && pps == null) pps = n;
                if (sps != null && pps != null) break;
            }
            if (sps == null || pps == null)
                throw new IOException("No se detectó SPS/PPS. Puede no ser H.264 Annex-B estándar.");
            // Leapmotor C10 documented composite frame size; each quadrant 640x480.
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1280, 960);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            format.setByteBuffer("csd-0", csd(source, sps));
            format.setByteBuffer("csd-1", csd(source, pps));
            MediaMuxer muxer = null;
            boolean started = false;
            boolean success = false;
            try {
                muxer = new MediaMuxer(output.getAbsolutePath(),
                        MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                int track = muxer.addTrack(format);
                muxer.start();
                started = true;

                ByteArrayOutputStream frame = new ByteArrayOutputStream(512 * 1024);
                boolean hasSlice = false;
                boolean keyFrame = false;
                boolean foundFirstIdr = false;
                long frameNo = 0;
                int previousPercent = -1;
                for (int idx = 0; idx < nals.size(); idx++) {
                    Nal n = nals.get(idx);
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Operación cancelada");
                    int pct = (int) ((long) idx * 100 / Math.max(1, nals.size()));
                    if (pct > previousPercent && progress != null) {
                        progress.update(pct);
                        previousPercent = pct;
                    }
                    if (n.type == 9 || n.type == 7 || n.type == 8) {
                        if (hasSlice) {
                            if (foundFirstIdr) { writeFrame(muxer, track, frame, keyFrame, frameNo++, fps); }
                            frame.reset(); hasSlice = false; keyFrame = false;
                        }
                        // SPS/PPS already in the codec configuration; omit AUD and all headers.
                        continue;
                    }
                    boolean vcl = n.type == 1 || n.type == 5;
                    if (vcl && hasSlice && firstMbIsZero(source, n)) {
                        if (foundFirstIdr) { writeFrame(muxer, track, frame, keyFrame, frameNo++, fps); }
                        frame.reset(); hasSlice = false; keyFrame = false;
                    }
                    if (vcl && n.type == 5) foundFirstIdr = true;
                    if (!foundFirstIdr) continue;
                    // Other types such as SEI are allowed as part of the current access unit.
                    if (vcl || n.type == 6) appendNal(frame, source, n);
                    if (vcl) { hasSlice = true; if (n.type == 5) keyFrame = true; }
                }
                if (hasSlice && foundFirstIdr) writeFrame(muxer, track, frame, keyFrame, frameNo++, fps);
                if (frameNo == 0) throw new IOException("No se han encontrado fotogramas IDR reproducibles");
                if (progress != null) progress.update(100);
                success = true;
            } finally {
                if (muxer != null) {
                    if (started) {
                        try { muxer.stop(); } catch (RuntimeException ignored) { success = false; }
                    }
                    muxer.release();
                }
                if (!success) output.delete();
            }
        }
    }
}
