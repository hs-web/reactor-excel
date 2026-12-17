package org.hswebframework.reactor.excel;

import lombok.SneakyThrows;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.util.IOUtils;
import org.apache.poi.util.StringUtil;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.concurrent.Callable;

/**
 * An image stream source with an optional declared Apache POI {@link PictureType}.
 *
 * <p>The source is opened only when its data is consumed. Each call to {@link #openStream()}
 * must return a fresh stream, which the consumer closes. This allows an image to be reused
 * across cells and export subscriptions. Byte-array sources are not copied on construction;
 * callers must not modify the array while an export is in progress.</p>
 */
public final class ImageData {

    private final Callable<? extends InputStream> source;

    private final PictureType pictureType;

    public ImageData(byte[] bytes, PictureType pictureType) {
        this(() -> new ByteArrayInputStream(bytes), requireSupportedPictureType(pictureType));
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0) {
            throw new IllegalArgumentException("Image bytes can not be empty");
        }
    }

    public static ImageData of(byte[] bytes, PictureType pictureType) {
        return new ImageData(bytes, pictureType);
    }

    /**
     * Immediately read an image stream without closing it; the caller retains ownership.
     * Use {@link #fromStream(Callable, PictureType)} to defer opening and reading the stream.
     */
    public static ImageData of(InputStream input) throws IOException {
        return of(IOUtils.toByteArray(input));
    }

    /**
     * Detect the image's format from its contents, independently of a file name or MIME type.
     */
    public static ImageData of(byte[] bytes) {
        PictureType type = PictureType.valueOf(FileMagic.valueOf(bytes));
        return new ImageData(bytes, type);
    }

    /**
     * Create an image without opening or reading its source. The factory must return a fresh
     * stream on every call, including when adapting a reactive source to an InputStream.
     * Consumers close each stream after reading it.
     */
    public static ImageData fromStream(Callable<? extends InputStream> source, PictureType pictureType) {
        return new ImageData(source, requireSupportedPictureType(pictureType));
    }

    public static ImageData fromStreamAndExtension(Callable<? extends InputStream> input, String extension) {
        return new ImageData(input, toPictureTypeByExtension(extension));
    }

    public static ImageData fromStreamAndContentType(Callable<? extends InputStream> input, String contentType) {
        return new ImageData(input, toPictureTypeByContentType(contentType));
    }

    /**
     * Defer opening the source and detecting its picture type until the image is consumed.
     * The factory must return a fresh stream on every call.
     */
    public static ImageData fromStream(Callable<? extends InputStream> source) {
        return new ImageData(source, null);
    }

    private ImageData(Callable<? extends InputStream> source, PictureType pictureType) {
        this.source = Objects.requireNonNull(source, "source");
        this.pictureType = pictureType;
    }

    /**
     * Open a fresh image stream with mark/reset support for picture type detection.
     * A null result from the source is represented by an empty stream, which writers skip.
     * The caller owns and must close the returned stream.
     *
     * @throws Exception if the source factory fails to open the stream
     */
    public InputStream openStream() throws Exception {
        InputStream input = source.call();
        return input == null
            ? new ByteArrayInputStream(new byte[0])
            : FileMagic.prepareToCheckMagic(input);
    }

    /**
     * Return the declared type, or open and close a stream to inspect its header.
     * Automatic detection performs blocking reads; consumers with an open stream should use
     * {@link #getPictureType(InputStream)} to avoid opening the source a second time.
     */
    @SneakyThrows
    public PictureType getPictureType() {
        if (pictureType != null) {
            return pictureType;
        }
        try (InputStream input = openStream()) {
            return getPictureType(input);
        }
    }

    /**
     * Resolve the type using a stream returned by {@link #openStream()} without consuming its header.
     * The caller retains ownership of the stream and can continue reading the complete image.
     */
    public PictureType getPictureType(InputStream input) throws IOException {
        if (pictureType != null) {
            return pictureType;
        }
        return requireSupportedPictureType(PictureType.valueOf(FileMagic.valueOf(input)));
    }

    private static PictureType requireSupportedPictureType(PictureType pictureType) {
        Objects.requireNonNull(pictureType, "pictureType");
        if (!isSupportedPictureType(pictureType)) {
            throw new IllegalArgumentException("Unsupported picture type: " + pictureType);
        }
        return pictureType;
    }

    /** Return a supported type for the extension, or {@code null} to detect it from the contents. */
    public static PictureType toPictureTypeByExtension(String extension) {
        if (StringUtil.isBlank(extension)) {
            return null;
        }
        if (!extension.startsWith(".")) {
            extension = "." + extension;
        }
        if (".jpeg".equalsIgnoreCase(extension)) {
            return PictureType.JPEG;
        }
        for (PictureType value : PictureType.values()) {
            if (value.getExtension().equalsIgnoreCase(extension)) {
                return isSupportedPictureType(value) ? value : null;
            }
        }
        return null;
    }

    /** Return a supported type for the MIME type, or {@code null} to detect it from the contents. */
    public static PictureType toPictureTypeByContentType(String contentType) {
        if (StringUtil.isBlank(contentType)) {
            return null;
        }
        for (PictureType value : PictureType.values()) {
            if (value.getContentType().equalsIgnoreCase(contentType)) {
                return isSupportedPictureType(value) ? value : null;
            }
        }
        return null;
    }

    private static boolean isSupportedPictureType(PictureType pictureType) {
        // POI 5.x XSSFPictureData has image relationships for the OOXML picture IDs 2 through 12.
        return pictureType.ooxmlId >= PictureType.EMF.ooxmlId && pictureType.ooxmlId <= PictureType.WPG.ooxmlId;
    }
}
