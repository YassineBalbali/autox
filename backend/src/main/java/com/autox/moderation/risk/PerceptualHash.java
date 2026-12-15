package com.autox.moderation.risk;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * S2's fingerprint of a photo: a difference hash (dHash) of 64 bits. The photo is reduced to 9 × 8
 * pixels of grey, and each bit says whether a pixel is brighter than its right-hand neighbour. A
 * copy that was resized, re-encoded or lightly cropped keeps nearly the same bits; another photo
 * differs in about half of them. Two photos are « the same » within {@link #SAME_AT_MOST} bits.
 *
 * <p>Computed in Java while the image pipeline already holds the decoded photo: no library, a few
 * milliseconds.
 */
public final class PerceptualHash {

    /** Hamming distance at or under which two photos are the same picture (docs/trust-safety-plan.md §1.1). */
    public static final int SAME_AT_MOST = 6;

    private static final int WIDTH = 9;
    private static final int HEIGHT = 8;

    private PerceptualHash() {
    }

    /** The photo's 64-bit difference hash. */
    public static long of(BufferedImage image) {
        double[][] cells = cells(reduced(image));
        long hash = 0;
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH - 1; x++) {
                hash = (hash << 1) | (cells[y][x] > cells[y][x + 1] ? 1 : 0);
            }
        }
        return hash;
    }

    /**
     * The mean grey of each of the 9 × 8 cells, each pixel weighed by the share of it inside the
     * cell: every pixel counts, so a picture resized or shifted by a pixel keeps its means.
     */
    private static double[][] cells(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        double[][] sums = new double[HEIGHT][WIDTH];
        double[][] weights = new double[HEIGHT][WIDTH];
        double cellWidth = (double) width / WIDTH;
        double cellHeight = (double) height / HEIGHT;
        for (int py = 0; py < height; py++) {
            int cy0 = (int) Math.floor(py / cellHeight);
            int cy1 = Math.min(HEIGHT - 1, (int) Math.floor((py + 1) / cellHeight - 1e-9));
            for (int px = 0; px < width; px++) {
                int cx0 = (int) Math.floor(px / cellWidth);
                int cx1 = Math.min(WIDTH - 1, (int) Math.floor((px + 1) / cellWidth - 1e-9));
                double grey = grey(image.getRGB(px, py));
                for (int cy = cy0; cy <= cy1; cy++) {
                    double wy = Math.min(py + 1, (cy + 1) * cellHeight) - Math.max(py, cy * cellHeight);
                    for (int cx = cx0; cx <= cx1; cx++) {
                        double wx = Math.min(px + 1, (cx + 1) * cellWidth) - Math.max(px, cx * cellWidth);
                        double w = wx * wy;
                        sums[cy][cx] += grey * w;
                        weights[cy][cx] += w;
                    }
                }
            }
        }
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                sums[y][x] /= weights[y][x];
            }
        }
        return sums;
    }

    /** How many of the 64 bits differ. */
    public static int distance(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    /**
     * Halves the image until it is under 288 pixels wide, averaging as it goes, so the cells are
     * averaged over a few thousand pixels, quickly.
     */
    private static BufferedImage reduced(BufferedImage image) {
        BufferedImage current = image;
        while (current.getWidth() > 288 && current.getHeight() > 256) {
            int width = current.getWidth() / 2;
            int height = current.getHeight() / 2;
            BufferedImage half = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            var graphics = half.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(current, 0, 0, width, height, null);
            } finally {
                graphics.dispose();
            }
            current = half;
        }
        return current;
    }

    private static double grey(int rgb) {
        int r = (rgb >> 16) & 0xff;
        int g = (rgb >> 8) & 0xff;
        int b = rgb & 0xff;
        return (r * 299 + g * 587 + b * 114) / 1000.0;
    }
}
