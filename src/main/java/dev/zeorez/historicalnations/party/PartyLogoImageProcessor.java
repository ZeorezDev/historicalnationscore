package dev.zeorez.historicalnations.party;

import dev.zeorez.historicalnations.core.PoliticsConfig;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;

/**
 * Pure Java 17 image validation, security inspection, aspect-preserving crop/fit adjustment,
 * metadata-stripping RGBA normalization, and SHA-256 content hashing for custom party logos.
 *
 * Safe on BOTH Dedicated Server and Client (zero client-only / LWJGL / OpenGL imports).
 */
public final class PartyLogoImageProcessor {
    public enum ImageFormat {
        PNG,
        JPEG
    }

    public enum RejectReason {
        EMPTY_DATA("hn.party.logo.err.empty"),
        FILE_TOO_LARGE("hn.party.logo.err.too_large"),
        EXECUTABLE_OR_SCRIPT("hn.party.logo.err.executable_or_script"),
        ANIMATED_IMAGE("hn.party.logo.err.animated"),
        UNSUPPORTED_FORMAT("hn.party.logo.err.unsupported_format"),
        FORMAT_DISABLED("hn.party.logo.err.format_disabled"),
        DIMENSIONS_INVALID("hn.party.logo.err.dimensions_invalid"),
        DIMENSIONS_TOO_LARGE("hn.party.logo.err.dimensions_too_large"),
        MALFORMED_IMAGE("hn.party.logo.err.malformed");

        private final String translationKey;

        RejectReason(String translationKey) {
            this.translationKey = translationKey;
        }

        public String translationKey() {
            return translationKey;
        }
    }

    public static final class LogoValidationException extends Exception {
        private final RejectReason reason;
        private final String detail;

        public LogoValidationException(RejectReason reason, String detail) {
            super(reason.name() + ": " + detail);
            this.reason = reason;
            this.detail = detail == null ? "" : detail;
        }

        public RejectReason reason() {
            return reason;
        }

        public String detail() {
            return detail;
        }
    }

    /**
     * Aspect-ratio-preserving adjustment parameters:
     * - {@code zoom}: [0.25 .. 4.0], 1.0 = default fit/crop
     * - {@code panX}, {@code panY}: [-1.5 .. +1.5] normalized fraction of target canvas width/height
     * - {@code fitEntireImage}: {@code true} = CONTAIN (fit whole image inside square with transparent margins);
     *                           {@code false} = COVER (square crop filling canvas without stretching)
     */
    public record CropParams(float zoom, float panX, float panY, boolean fitEntireImage) {
        public static final CropParams DEFAULT_FIT = new CropParams(1.0F, 0.0F, 0.0F, true);
        public static final CropParams DEFAULT_SQUARE_CROP = new CropParams(1.0F, 0.0F, 0.0F, false);

        public CropParams clamped() {
            float z = Float.isFinite(zoom) ? Math.max(0.25F, Math.min(4.0F, zoom)) : 1.0F;
            float px = Float.isFinite(panX) ? Math.max(-1.5F, Math.min(1.5F, panX)) : 0.0F;
            float py = Float.isFinite(panY) ? Math.max(-1.5F, Math.min(1.5F, panY)) : 0.0F;
            return new CropParams(z, px, py, fitEntireImage);
        }
    }

    public record DecodedSource(
            ImageFormat format,
            int width,
            int height,
            int rawBytesLength,
            BufferedImage image
    ) {}

    public record NormalizedLogo(
            ImageFormat sourceFormat,
            int sourceWidth,
            int sourceHeight,
            int normalizedSize,
            byte[] pngBytes,
            String sha256Hex,
            BufferedImage image
    ) {}

    private PartyLogoImageProcessor() {}

    /**
     * Inspects raw bytes for magic headers, forbidden executable/SVG/animated signatures,
     * validates dimensions BEFORE pixel allocation to prevent decompression bombs, and decodes
     * the static single-frame source image.
     */
    public static DecodedSource validateAndDecodeSource(byte[] rawBytes) throws LogoValidationException {
        return validateAndDecodeSource(
                rawBytes,
                PoliticsConfig.maxLogoUploadBytes(),
                PoliticsConfig.maxSourceImageWidth(),
                PoliticsConfig.maxSourceImageHeight(),
                PoliticsConfig.allowLogoPng(),
                PoliticsConfig.allowLogoJpeg()
        );
    }

    public static DecodedSource validateAndDecodeSource(
            byte[] rawBytes,
            int maxUploadBytes,
            int maxWidth,
            int maxHeight,
            boolean allowPng,
            boolean allowJpeg
    ) throws LogoValidationException {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new LogoValidationException(RejectReason.EMPTY_DATA, "Empty file");
        }
        if (rawBytes.length > maxUploadBytes) {
            throw new LogoValidationException(RejectReason.FILE_TOO_LARGE,
                    rawBytes.length + " bytes > " + maxUploadBytes + " bytes");
        }
        if (rawBytes.length < 12) {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Truncated header");
        }

        // 1. Magic-byte detection (never trust file extensions)
        detectForbiddenPayloads(rawBytes);
        ImageFormat magicFormat = detectMagicFormat(rawBytes);
        if (magicFormat == ImageFormat.PNG && !allowPng) {
            throw new LogoValidationException(RejectReason.FORMAT_DISABLED, "PNG uploads disabled");
        }
        if (magicFormat == ImageFormat.JPEG && !allowJpeg) {
            throw new LogoValidationException(RejectReason.FORMAT_DISABLED, "JPEG uploads disabled");
        }

        // 2. For PNG: pre-inspect IHDR dimensions and scan chunks for animated APNG (acTL) BEFORE ImageIO
        if (magicFormat == ImageFormat.PNG) {
            inspectPngStructure(rawBytes, maxWidth, maxHeight);
        }

        // 3. Header-only ImageReader dimension inspection BEFORE allocating pixel buffers
        try (MemoryCacheImageInputStream iis = new MemoryCacheImageInputStream(new ByteArrayInputStream(rawBytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new LogoValidationException(RejectReason.UNSUPPORTED_FORMAT, "No compatible ImageReader");
            }
            ImageReader reader = readers.next();
            try {
                String fmt = reader.getFormatName() == null ? "" : reader.getFormatName().toLowerCase(Locale.ROOT);
                boolean readerMatches = (magicFormat == ImageFormat.PNG && fmt.contains("png"))
                        || (magicFormat == ImageFormat.JPEG && (fmt.contains("jpeg") || fmt.contains("jpg")));
                if (!readerMatches) {
                    throw new LogoValidationException(RejectReason.UNSUPPORTED_FORMAT, "Mismatched stream format: " + fmt);
                }

                reader.setInput(iis, false, true);

                int width;
                int height;
                try {
                    width = reader.getWidth(0);
                    height = reader.getHeight(0);
                } catch (Exception e) {
                    throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Corrupt image header");
                }

                if (width <= 0 || height <= 0) {
                    throw new LogoValidationException(RejectReason.DIMENSIONS_INVALID, width + "x" + height);
                }
                long maxPixels = (long) maxWidth * (long) maxHeight;
                if (width > maxWidth || height > maxHeight || ((long) width * (long) height) > maxPixels) {
                    throw new LogoValidationException(RejectReason.DIMENSIONS_TOO_LARGE,
                            width + "x" + height + " exceeds " + maxWidth + "x" + maxHeight);
                }

                // Multi-frame / animated check
                try {
                    int num = reader.getNumImages(false);
                    if (num > 1) {
                        throw new LogoValidationException(RejectReason.ANIMATED_IMAGE, "Multi-frame image (" + num + ")");
                    }
                } catch (LogoValidationException lve) {
                    throw lve;
                } catch (Exception ignored) {}

                BufferedImage decoded;
                try {
                    decoded = reader.read(0);
                } catch (Exception | OutOfMemoryError e) {
                    throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Failed to decode pixel stream");
                }
                if (decoded == null || decoded.getWidth() != width || decoded.getHeight() != height) {
                    throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Decoded dimensions mismatch");
                }

                // Ensure no second frame exists even when getNumImages(false) returned -1
                try {
                    reader.getWidth(1);
                    throw new LogoValidationException(RejectReason.ANIMATED_IMAGE, "Multi-frame stream rejected");
                } catch (IndexOutOfBoundsException expectedSingleFrame) {
                    // Good: strictly single-frame static image
                } catch (LogoValidationException lve) {
                    throw lve;
                } catch (Exception ignored) {
                    // Stream ended cleanly after frame 0
                }

                return new DecodedSource(magicFormat, width, height, rawBytes.length, decoded);
            } finally {
                reader.dispose();
            }
        } catch (LogoValidationException lve) {
            throw lve;
        } catch (IOException ioe) {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, ioe.getMessage());
        }
    }

    /**
     * Renders an already-validated {@link DecodedSource} into a metadata-free {@code targetSize x targetSize}
     * RGBA PNG preserving alpha transparency and original aspect ratio (never stretching or recoloring!).
     */
    public static NormalizedLogo renderNormalized(DecodedSource source, CropParams rawParams, int targetSize)
            throws LogoValidationException {
        if (source == null || source.image() == null) {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Missing decoded source");
        }
        int size = Math.max(64, Math.min(512, targetSize));
        return renderCanvas(source, rawParams, size, size);
    }

    public static NormalizedLogo renderFlag(DecodedSource source, CropParams crop, int longestEdge)
            throws LogoValidationException {
        double scale = Math.min(1, Math.max(64, Math.min(512, longestEdge)) /
                (double)Math.max(source.width(), source.height()));
        return renderCanvas(source, crop, Math.max(1, (int)Math.round(source.width() * scale)),
                Math.max(1, (int)Math.round(source.height() * scale)));
    }

    private static NormalizedLogo renderCanvas(DecodedSource source, CropParams rawParams, int width, int height)
            throws LogoValidationException {
        CropParams params = (rawParams == null ? CropParams.DEFAULT_FIT : rawParams).clamped();

        int srcW = source.width();
        int srcH = source.height();

        // Preserve original aspect ratio strictly: uniform scale in X and Y!
        double baseScale = params.fitEntireImage()
                ? Math.min((double) width / (double) srcW, (double) height / (double) srcH)
                : Math.max((double) width / (double) srcW, (double) height / (double) srcH);
        double finalScale = baseScale * params.zoom();
        double drawW = srcW * finalScale;
        double drawH = srcH * finalScale;

        double centerX = (width / 2.0) + (params.panX() * width);
        double centerY = (height / 2.0) + (params.panY() * height);
        int dx = (int) Math.round(centerX - (drawW / 2.0));
        int dy = (int) Math.round(centerY - (drawH / 2.0));
        int dw = Math.max(1, (int) Math.round(drawW));
        int dh = Math.max(1, (int) Math.round(drawH));

        // Fresh TYPE_INT_ARGB canvas guarantees 0 ancillary metadata chunks and full 8-bit alpha preservation
        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = canvas.createGraphics();
        try {
            g2.setComposite(AlphaComposite.Clear);
            g2.fillRect(0, 0, width, height);
            g2.setComposite(AlphaComposite.SrcOver);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.drawImage(source.image(), dx, dy, dw, dh, null);
        } finally {
            g2.dispose();
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream(32_768);
        try {
            if (!ImageIO.write(canvas, "PNG", baos)) {
                throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "PNG encoder unavailable");
            }
        } catch (IOException e) {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Failed to encode normalized PNG");
        }
        byte[] pngBytes = baos.toByteArray();
        String sha256 = sha256Hex(pngBytes);
        return new NormalizedLogo(source.format(), srcW, srcH, Math.max(width, height), pngBytes, sha256, canvas);
    }

    /** Full server-side / one-shot validation + normalization pipeline. */
    public static NormalizedLogo validateAndNormalize(byte[] rawBytes, CropParams params) throws LogoValidationException {
        DecodedSource src = validateAndDecodeSource(rawBytes);
        return renderNormalized(src, params, PoliticsConfig.normalizedLogoSize());
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static boolean isValidSha256Hex(String hash) {
        if (hash == null || hash.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = hash.charAt(i);
            boolean lowerHex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!lowerHex) return false;
        }
        return true;
    }

    private static void detectForbiddenPayloads(byte[] b) throws LogoValidationException {
        // Windows PE (MZ), ELF (0x7F ELF), Mach-O, Java class (CAFEBABE), ZIP/JAR (PK\x03\x04), shell shebang (#!)
        if ((b[0] == 'M' && b[1] == 'Z')
                || (b[0] == 0x7F && b[1] == 'E' && b[2] == 'L' && b[3] == 'F')
                || ((b[0] & 0xFF) == 0xCA && (b[1] & 0xFF) == 0xFE && (b[2] & 0xFF) == 0xBA && (b[3] & 0xFF) == 0xBE)
                || (b[0] == 'P' && b[1] == 'K' && b[2] == 0x03 && b[3] == 0x04)
                || (b[0] == '#' && b[1] == '!')) {
            throw new LogoValidationException(RejectReason.EXECUTABLE_OR_SCRIPT, "Executable or archive signature rejected");
        }

        // GIF87a / GIF89a -> reject animated / unsupported GIF
        if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') {
            throw new LogoValidationException(RejectReason.ANIMATED_IMAGE, "GIF format is not supported");
        }

        // SVG / XML / HTML / script text check (skip leading UTF-8 BOM / whitespace)
        int idx = 0;
        if ((b[0] & 0xFF) == 0xEF && (b[1] & 0xFF) == 0xBB && (b[2] & 0xFF) == 0xBF) {
            idx = 3;
        }
        while (idx < Math.min(b.length, 64) && Character.isWhitespace(b[idx] & 0xFF)) {
            idx++;
        }
        if (idx < b.length && b[idx] == '<') {
            String head = new String(b, idx, Math.min(128, b.length - idx), StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT);
            if (head.startsWith("<svg") || head.startsWith("<?xml") || head.startsWith("<!doctype")
                    || head.startsWith("<html") || head.startsWith("<script")) {
                throw new LogoValidationException(RejectReason.EXECUTABLE_OR_SCRIPT, "SVG/XML/HTML script payload rejected");
            }
        }
    }

    private static ImageFormat detectMagicFormat(byte[] b) throws LogoValidationException {
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((b[0] & 0xFF) == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47
                && b[4] == 0x0D && b[5] == 0x0A && b[6] == 0x1A && b[7] == 0x0A) {
            return ImageFormat.PNG;
        }
        // JPEG: FF D8 FF
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return ImageFormat.JPEG;
        }
        throw new LogoValidationException(RejectReason.UNSUPPORTED_FORMAT, "Supported formats: PNG, JPG, JPEG");
    }

    private static void inspectPngStructure(byte[] b, int maxWidth, int maxHeight) throws LogoValidationException {
        if (b.length < 33) {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Truncated PNG IHDR");
        }
        // First chunk after 8-byte signature MUST be 13-byte IHDR
        int ihdrLen = readIntBE(b, 8);
        if (ihdrLen != 13 || b[12] != 'I' || b[13] != 'H' || b[14] != 'D' || b[15] != 'R') {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Invalid PNG IHDR chunk");
        }
        int width = readIntBE(b, 16);
        int height = readIntBE(b, 20);
        if (width <= 0 || height <= 0) {
            throw new LogoValidationException(RejectReason.DIMENSIONS_INVALID, width + "x" + height);
        }
        if (width > maxWidth || height > maxHeight || ((long) width * (long) height) > ((long) maxWidth * (long) maxHeight)) {
            throw new LogoValidationException(RejectReason.DIMENSIONS_TOO_LARGE,
                    width + "x" + height + " exceeds " + maxWidth + "x" + maxHeight);
        }

        // Walk PNG chunks before decoding to reject APNG (acTL / fcTL / fdAT) and corrupt chunk lengths
        int pos = 8;
        boolean sawIend = false;
        while (pos + 12 <= b.length) {
            int len = readIntBE(b, pos);
            if (len < 0 || pos + 12L + len > b.length) {
                throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Corrupt PNG chunk length");
            }
            String type = new String(b, pos + 4, 4, StandardCharsets.US_ASCII);
            if ("acTL".equals(type) || "fcTL".equals(type) || "fdAT".equals(type)) {
                throw new LogoValidationException(RejectReason.ANIMATED_IMAGE, "Animated PNG (APNG) is not allowed");
            }
            pos += 12 + len;
            if ("IEND".equals(type)) {
                sawIend = true;
                break;
            }
        }
        if (!sawIend) {
            throw new LogoValidationException(RejectReason.MALFORMED_IMAGE, "Missing PNG IEND chunk");
        }
    }

    private static int readIntBE(byte[] b, int offset) {
        return ((b[offset] & 0xFF) << 24)
                | ((b[offset + 1] & 0xFF) << 16)
                | ((b[offset + 2] & 0xFF) << 8)
                | (b[offset + 3] & 0xFF);
    }
}
