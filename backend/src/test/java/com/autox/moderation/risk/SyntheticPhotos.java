package com.autox.moderation.risk;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Random;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;

/**
 * Pictures for S2's tests: each seed draws its own « photo » (a sky-to-ground gradient and a few
 * shapes, as a car on a forecourt has), and a copy is what a scammer makes of one: smaller,
 * re-encoded, a little cropped.
 */
final class SyntheticPhotos {

    private SyntheticPhotos() {
    }

    /**
     * A 960 × 720 picture of its own for each seed: light that varies smoothly across the frame
     * (a few broad waves, as sky, ground and bodywork make), a few shapes, and grain. Never flat, as
     * a photograph never is.
     */
    static BufferedImage photo(long seed) {
        Random random = new Random(seed);
        int width = 960;
        int height = 720;
        double[][] waves = new double[5][5];
        for (double[] wave : waves) {
            wave[0] = 0.5 + random.nextDouble() * 3.0;
            wave[1] = 0.5 + random.nextDouble() * 3.0;
            wave[2] = random.nextDouble() * Math.PI * 2;
            wave[3] = 25 + random.nextDouble() * 45;
            wave[4] = random.nextDouble();
        }
        int[] tint = {random.nextInt(60), random.nextInt(60), random.nextInt(60)};
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double light = 128;
                for (double[] wave : waves) {
                    light += wave[3] * Math.cos(wave[0] * Math.PI * x / width + wave[1] * Math.PI * y / height * wave[4]
                            + wave[2]);
                }
                int grain = random.nextInt(17) - 8;
                image.setRGB(x, y, rgb(light + tint[0] + grain, light + tint[1] + grain, light + tint[2] + grain));
            }
        }
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (int i = 0; i < 4; i++) {
                int x = random.nextInt(780);
                int y = random.nextInt(540);
                int w = 120 + random.nextInt(360);
                int h = 70 + random.nextInt(240);
                g.setPaint(new GradientPaint(x, y, colour(random), x + w, y + h, colour(random)));
                if (random.nextBoolean()) {
                    g.fillOval(x, y, w, h);
                } else {
                    g.fillRoundRect(x, y, w, h, 60, 60);
                }
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static int rgb(double r, double g, double b) {
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    private static int clamp(double value) {
        return (int) Math.max(0, Math.min(255, Math.round(value)));
    }

    /** The photo as a scammer re-posts it: cropped by {@code cropPercent} each side, scaled, JPEG at 70 %. */
    static BufferedImage copy(BufferedImage photo, int cropPercent, double scale) {
        int dx = photo.getWidth() * cropPercent / 100;
        int dy = photo.getHeight() * cropPercent / 100;
        BufferedImage cropped = photo.getSubimage(dx, dy, photo.getWidth() - 2 * dx, photo.getHeight() - 2 * dy);
        int width = (int) Math.round(cropped.getWidth() * scale);
        int height = (int) Math.round(cropped.getHeight() * scale);
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(cropped, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return decode(jpeg(scaled, 0.7f));
    }

    static byte[] jpeg(BufferedImage image, float quality) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    static BufferedImage decode(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Color colour(Random random) {
        return new Color(random.nextInt(256), random.nextInt(256), random.nextInt(256));
    }
}
