package dev.deathcam;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;

/**
 * Reads the .avi clips this mod writes (an MJPEG file with a fixed layout), one frame at a time, so a long clip never
 * has to be loaded into memory whole.
 */
public final class ClipFile implements AutoCloseable {
    private static final int MOVI_TAG = 12 + 8 + 192 + 8; // position of the 'movi' tag in our own layout
    public final int width, height, fps, frames;
    private final RandomAccessFile file;
    private final long[] offset;
    private final int[] length;

    private ClipFile(RandomAccessFile file, int width, int height, int fps, int frames, long[] offset, int[] length) {
        this.file = file; this.width = width; this.height = height; this.fps = fps; this.frames = frames;
        this.offset = offset; this.length = length;
    }

    /** Duration in seconds, or -1 when the file is not one of ours. Reads only the header. */
    public static double duration(Path path) {
        try (RandomAccessFile f = new RandomAccessFile(path.toFile(), "r")) {
            byte[] h = new byte[64];
            f.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            if (b.getInt(0) != 0x46464952 || b.getInt(8) != 0x20495641) return -1;
            int micro = b.getInt(32), total = b.getInt(48);
            return micro <= 0 ? -1 : total * (micro / 1_000_000.0);
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    public static ClipFile open(Path path) throws IOException {
        RandomAccessFile f = new RandomAccessFile(path.toFile(), "r");
        try {
            byte[] h = new byte[220];
            f.readFully(h);
            ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            if (b.getInt(0) != 0x46464952 || b.getInt(8) != 0x20495641) throw new IOException("not an AVI file");
            int micro = b.getInt(32), n = b.getInt(48), w = b.getInt(64), hh = b.getInt(68);
            if (micro <= 0 || n <= 0 || n > 1_000_000 || w <= 0 || hh <= 0) throw new IOException("not a DeathCam clip");
            long idxPos = f.length() - (8L + 16L * n);
            if (idxPos < MOVI_TAG) throw new IOException("damaged clip");
            byte[] idx = new byte[16 * n];
            f.seek(idxPos + 8);
            f.readFully(idx);
            ByteBuffer ib = ByteBuffer.wrap(idx).order(ByteOrder.LITTLE_ENDIAN);
            long[] off = new long[n];
            int[] len = new int[n];
            for (int i = 0; i < n; i++) {
                off[i] = MOVI_TAG + (ib.getInt(i * 16 + 8) & 0xFFFFFFFFL) + 8; // data starts after the 8-byte chunk header
                len[i] = ib.getInt(i * 16 + 12);
                if (len[i] <= 0 || off[i] + len[i] > f.length()) throw new IOException("damaged clip");
            }
            return new ClipFile(f, w, hh, Math.max(1, Math.round(1_000_000f / micro)), n, off, len);
        } catch (IOException | RuntimeException e) {
            f.close();
            throw e instanceof IOException io ? io : new IOException(e);
        }
    }

    public synchronized BufferedImage frame(int i) throws IOException {
        int k = Math.max(0, Math.min(frames - 1, i));
        byte[] buf = new byte[length[k]];
        file.seek(offset[k]);
        file.readFully(buf);
        return ImageIO.read(new ByteArrayInputStream(buf));
    }

    /** The stored JPEG bytes of one frame, untouched (used to cut a clip without re-encoding it). */
    public synchronized byte[] raw(int i) throws IOException {
        int k = Math.max(0, Math.min(frames - 1, i));
        byte[] buf = new byte[length[k]];
        file.seek(offset[k]);
        file.readFully(buf);
        return buf;
    }

    @Override
    public void close() {
        try { file.close(); } catch (IOException ignored) { }
    }
}
