package com.pixforge;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * 最小 JPEG EXIF 解析：只读取 Orientation(0x0112)，并按 EXIF 语义转正。
 * <p>
 * 不引入任何第三方库；非 JPEG 或没有 EXIF 时返回 0。
 */
final class Exif {

    private Exif() {
    }

    /** EXIF 头通常位于 JPEG 前 1 MB；只读文件头，避免为解析方向把整张图读入内存。 */
    private static final int HEADER_LIMIT = 1 << 20;

    /** 返回 EXIF Orientation(1..8)，没有则返回 0。 */
    static int orientation(File file) {
        try (var in = Files.newInputStream(file.toPath())) {
            byte[] head = in.readNBytes(2);
            if (head.length < 2 || (head[0] & 0xFF) != 0xFF || (head[1] & 0xFF) != 0xD8) {
                return 0;   // 非 JPEG，避免为 EXIF 多读 1 MB
            }
            byte[] data = new byte[HEADER_LIMIT];
            data[0] = head[0];
            data[1] = head[1];
            in.readNBytes(data, 2, HEADER_LIMIT - 2);
            return orientation(data);
        } catch (IOException e) {
            return 0;
        }
    }

    static int orientation(byte[] jpeg) {
        if (jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            return 0;
        }
        int pos = 2;
        while (pos + 4 <= jpeg.length) {
            if ((jpeg[pos] & 0xFF) != 0xFF) {
                pos++;
                continue;
            }
            // JPEG 允许 marker 前出现多个 0xFF 填充字节。
            int markerPos = pos;
            while (markerPos + 1 < jpeg.length && (jpeg[markerPos + 1] & 0xFF) == 0xFF) {
                markerPos++;
            }
            if (markerPos + 1 >= jpeg.length) {
                break;
            }
            int marker = jpeg[markerPos + 1] & 0xFF;
            if (marker == 0x00) {
                pos = markerPos + 2;
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                pos = markerPos + 2;
                continue;
            }
            if (marker == 0xDA) {
                break;   // SOS，后面是压缩数据
            }
            int len = u16(jpeg, markerPos + 2, false);
            if (len < 2 || markerPos + 2 + len > jpeg.length) {
                break;
            }
            if (marker == 0xE1) {
                int start = markerPos + 4;
                int end = markerPos + 2 + len;
                if (end - start >= 6 && jpeg[start] == 'E' && jpeg[start + 1] == 'x'
                        && jpeg[start + 2] == 'i' && jpeg[start + 3] == 'f'
                        && jpeg[start + 4] == 0 && jpeg[start + 5] == 0) {
                    int orientation = parseTiff(jpeg, start + 6, end);
                    if (orientation >= 1 && orientation <= 8) {
                        return orientation;
                    }
                }
            }
            pos = markerPos + 2 + len;
        }
        return 0;
    }

    private static int parseTiff(byte[] data, int base, int end) {
        if (base + 8 > end) {
            return 0;
        }
        boolean little;
        if (data[base] == 'I' && data[base + 1] == 'I') {
            little = true;
        } else if (data[base] == 'M' && data[base + 1] == 'M') {
            little = false;
        } else {
            return 0;
        }
        if (u16(data, base + 2, little) != 42) {
            return 0;
        }
        long ifdOffset = u32(data, base + 4, little);
        long ifd = base + ifdOffset;
        if (ifd < 0 || ifd + 2 > end) {
            return 0;
        }
        int count = u16(data, (int) ifd, little);
        for (int i = 0; i < count; i++) {
            int entry = (int) ifd + 2 + i * 12;
            if (entry + 12 > end) {
                break;
            }
            int tag = u16(data, entry, little);
            if (tag == 0x0112) {
                int type = u16(data, entry + 2, little);
                long countValue = u32(data, entry + 4, little);
                if (type == 3 && countValue >= 1) {   // SHORT
                    return u16(data, entry + 8, little);
                }
                return 0;
            }
        }
        return 0;
    }

    private static int u16(byte[] d, int p, boolean little) {
        if (p < 0 || p + 1 >= d.length) {
            return 0;
        }
        int a = d[p] & 0xFF, b = d[p + 1] & 0xFF;
        return little ? (a | (b << 8)) : ((a << 8) | b);
    }

    private static long u32(byte[] d, int p, boolean little) {
        if (p < 0 || p + 3 >= d.length) {
            return 0;
        }
        long a = d[p] & 0xFF, b = d[p + 1] & 0xFF, c = d[p + 2] & 0xFF, e = d[p + 3] & 0xFF;
        return little ? (a | (b << 8) | (c << 16) | (e << 24))
                : ((a << 24) | (b << 16) | (c << 8) | e);
    }

    /** 按 EXIF Orientation 把存储图转成视觉正立图。 */
    static BufferedImage apply(BufferedImage img, int orientation) {
        return switch (orientation) {
            case 2 -> Geometry.flipHorizontal(img);
            case 3 -> Geometry.rotate180(img);
            case 4 -> Geometry.flipVertical(img);
            case 5 -> Geometry.transpose(img);
            case 6 -> Geometry.rotate90(img);
            case 7 -> Geometry.rotate180(Geometry.transpose(img));
            case 8 -> Geometry.rotate270(img);
            default -> img;
        };
    }
}
