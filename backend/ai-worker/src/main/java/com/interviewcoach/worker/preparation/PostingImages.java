package com.interviewcoach.worker.preparation;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * 공고 캡처를 모델이 줄이지 않는 크기의 조각으로 자른다.
 * <p>
 * Claude Haiku 4.5(표준 해상도)는 긴 변 1568px 또는 28px 칸 1568개를 넘는 이미지를 통째로 줄여서 본다
 * (platform.claude.com/docs/en/build-with-claude/vision, 2026-12-21 확인). 1425x1888 공고를 그대로 보내면 약
 * 960x1270 으로 줄어 작은 글자가 뭉개진다. 그래서 폭은 1568px 까지만 줄이고, 위에서 아래로 칸 수 한도에 맞춘
 * 높이로 자르며 이웃 조각은 몇 줄 겹친다(줄이 잘려 사라지지 않게). 작은 이미지는 키우지 않는다.
 */
final class PostingImages {
    static final int PATCH = 28;
    static final int MAX_EDGE = 1568;
    static final int MAX_PATCHES = 1568;
    static final int OVERLAP = 56;
    /** 한 요청에 보내는 조각 수 상한(입력 토큰·지연 상한). 넘으면 전체를 더 줄인다. */
    static final int MAX_TILES = 8;
    static final int MAX_SOURCE_EDGE = 10_000;
    static final long MAX_SOURCE_PIXELS = 40_000_000L;
    /**
     * 풀어 둘 수 있는 픽셀 수(약 48 MiB, 4바이트/픽셀). 어차피 폭 1568px 로 줄이므로 큰 그림은 읽을 때부터 솎아 읽고,
     * 그래도 넘으면 거절한다. 조각은 한 장씩 만들고 원본은 바로 버리므로 동시에 하나만 메모리에 있다.
     */
    static final long MAX_DECODED_PIXELS = 12_000_000L;

    record Tile(int y, int height) {}

    record Layout(int width, int height, List<Tile> tiles) {}

    private PostingImages() {
    }

    /** 폭 width, 높이 height 인 그림을 몇 조각으로 나눌지 정한다. budget 은 쓸 수 있는 조각 수다. */
    static Layout layout(int width, int height, int budget) {
        if (width < 1 || height < 1 || budget < 1) throw new IllegalArgumentException("이미지 크기를 확인할 수 없다");
        double scale = Math.min(1.0, (double) MAX_EDGE / width);
        while (true) {
            int w = Math.max(1, (int) Math.round(width * scale));
            int h = Math.max(1, (int) Math.round(height * scale));
            int columns = (w + PATCH - 1) / PATCH;
            int tileHeight = Math.min(MAX_EDGE, (MAX_PATCHES / columns) * PATCH);
            List<Tile> tiles = new ArrayList<>();
            if (h <= tileHeight) {
                tiles.add(new Tile(0, h));
            } else {
                int step = tileHeight - OVERLAP;
                for (int y = 0; ; y += step) {
                    int end = Math.min(h, y + tileHeight);
                    tiles.add(new Tile(Math.max(0, end - tileHeight), end - Math.max(0, end - tileHeight)));
                    if (end >= h) break;
                }
            }
            if (tiles.size() <= budget) return new Layout(w, h, tiles);
            scale *= 0.9;
        }
    }

    /** 받은 PNG·JPEG 를 조각 PNG 로 바꾼다. 형식·크기가 맞지 않으면 IllegalArgumentException. */
    static List<byte[]> tiles(List<byte[]> sources) {
        List<byte[]> out = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            int left = MAX_TILES - out.size();
            // 남은 이미지마다 적어도 한 조각은 남긴다
            int budget = left - (sources.size() - 1 - i);
            if (budget < 1) throw new IllegalArgumentException("이미지가 너무 많다");
            BufferedImage image = read(sources.get(i));
            Layout layout = layout(image.getWidth(), image.getHeight(), budget);
            BufferedImage scaled = scale(image, layout.width(), layout.height());
            for (Tile tile : layout.tiles()) {
                out.add(png(scaled.getSubimage(0, tile.y(), layout.width(), tile.height())));
            }
        }
        return out;
    }

    static BufferedImage read(byte[] bytes) {
        ImageInputStream stream;
        try {
            stream = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new IllegalArgumentException("이미지를 읽을 수 없다", e);
        }
        if (stream == null) throw new IllegalArgumentException("이미지를 읽을 수 없다");
        try (ImageInputStream input = stream) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IllegalArgumentException("PNG·JPEG 이미지가 아니다");
            ImageReader reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase();
                if (!format.equals("png") && !format.equals("jpeg")) throw new IllegalArgumentException("PNG·JPEG 이미지가 아니다");
                reader.setInput(input, true, true);
                var param = reader.getDefaultReadParam();
                // 압축 폭탄 방지: 다 풀기 전에 머리의 크기부터 본다
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width > MAX_SOURCE_EDGE || height > MAX_SOURCE_EDGE || (long) width * height > MAX_SOURCE_PIXELS) {
                    throw new IllegalArgumentException("이미지가 너무 크다");
                }
                // 폭이 1568px 아래로 내려가지 않는 만큼만 솎는다(글자 해상도는 모델이 보는 크기와 같다)
                int step = Math.max(1, width / MAX_EDGE);
                if (step > 1) param.setSourceSubsampling(step, step, 0, 0);
                long decoded = (long) ((width + step - 1) / step) * ((height + step - 1) / step);
                if (decoded > MAX_DECODED_PIXELS) throw new IllegalArgumentException("이미지가 너무 크다");
                BufferedImage image = reader.read(0, param);
                if (image == null) throw new IllegalArgumentException("이미지를 읽을 수 없다");
                return image;
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("이미지를 읽을 수 없다", e);
        }
    }

    private static BufferedImage scale(BufferedImage source, int width, int height) {
        // 투명 PNG 는 흰 바탕에 그린다(캡처 공고는 대개 흰 바탕이다)
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static byte[] png(BufferedImage image) {
        try {
            var out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
