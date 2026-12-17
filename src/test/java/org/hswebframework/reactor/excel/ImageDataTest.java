package org.hswebframework.reactor.excel;

import org.apache.poi.common.usermodel.PictureType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ImageDataTest {

    @Test
    void shouldDetectRasterFormatsFromBytes() throws IOException {
        String[] formats = {"png", "jpeg", "gif", "bmp"};
        PictureType[] types = {PictureType.PNG, PictureType.JPEG, PictureType.GIF, PictureType.BMP};
        for (int i = 0; i < formats.length; i++) {
            byte[] bytes = ImageTestSupport.image(8, 4, formats[i]);
            ImageData image = ImageData.of(bytes);
            assertArrayEquals(bytes, ImageTestSupport.readBytes(image));
            assertEquals(types[i], image.getPictureType());
        }
    }

    @Test
    void shouldAcceptAnExplicitPictureTypeEnum() throws IOException {
        byte[] bytes = ImageTestSupport.image(8, 4, "png");
        ImageData image = ImageData.of(bytes, PictureType.PNG);
        assertEquals(PictureType.PNG, image.getPictureType());
        assertArrayEquals(bytes, ImageTestSupport.readBytes(image));
    }

    @Test
    void shouldReadStreamsWithoutClosingCallerOwnedInput() throws IOException {
        byte[] bytes = ImageTestSupport.image(8, 4, "png");
        AtomicBoolean closed = new AtomicBoolean();
        try (ByteArrayInputStream input = new ByteArrayInputStream(bytes) {
            @Override
            public void close() {
                closed.set(true);
            }
        }) {
            assertArrayEquals(bytes, ImageTestSupport.readBytes(ImageData.of(input)));
            assertFalse(closed.get());
        }
        assertTrue(closed.get());
    }

    @Test
    void shouldRejectEmptyBytesUnsupportedTypesAndUnrecognizedImages() {
        assertThrows(IllegalArgumentException.class, () -> ImageData.of(new byte[0], PictureType.PNG));
        assertThrows(IllegalArgumentException.class, () -> ImageData.of(new byte[]{1}, PictureType.UNKNOWN));
        assertThrows(IllegalArgumentException.class,
                     () -> ImageData.of("not an image".getBytes(StandardCharsets.UTF_8)));
    }
}
