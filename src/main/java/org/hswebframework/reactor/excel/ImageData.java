package org.hswebframework.reactor.excel;

import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.poifs.filesystem.FileMagic;
import org.apache.poi.util.IOUtils;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/**
 * Prepared image bytes and an explicit Apache POI {@link PictureType}.
 *
 * <p>The image is materialized as a byte array because POI's picture API consumes bytes and a
 * cell can outlive the source signal that produced it. Reference-counted buffers should be
 * copied into this type before the cell is emitted. The byte array is not copied; callers must
 * not modify it while an export is in progress.</p>
 */
public final class ImageData {

    private final byte[] bytes;

    private final PictureType pictureType;

    public ImageData(byte[] bytes, PictureType pictureType) {
        this.bytes = Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0) {
            throw new IllegalArgumentException("Image bytes can not be empty");
        }
        Objects.requireNonNull(pictureType, "pictureType");
        // POI 5.x XSSFPictureData has image relationships for the OOXML picture IDs 2 through 12.
        if (pictureType.ooxmlId < PictureType.EMF.ooxmlId || pictureType.ooxmlId > PictureType.WPG.ooxmlId) {
            throw new IllegalArgumentException("Unsupported picture type: " + pictureType);
        }
        this.pictureType = pictureType;
    }

    public static ImageData of(byte[] bytes, PictureType pictureType) {
        return new ImageData(bytes, pictureType);
    }

    /** Read an image stream without closing it; the caller retains ownership of the stream. */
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

    public byte[] getBytes() {
        return bytes;
    }

    public PictureType getPictureType() {
        return pictureType;
    }
}
