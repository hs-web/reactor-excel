package org.hswebframework.reactor.excel;

import org.apache.poi.util.IOUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** Image fixtures shared by parsing, serialization and round-trip tests. */
public final class ImageTestSupport {

    private ImageTestSupport() {
    }

    public static byte[] readBytes(ImageData image) {
        return assertDoesNotThrow(() -> {
            try (InputStream input = image.openStream()) {
                return IOUtils.toByteArray(input);
            }
        });
    }

    public static byte[] resource(String name) throws IOException {
        try (InputStream input = ImageTestSupport.class.getResourceAsStream(name)) {
            if (input == null) {
                throw new IOException("Missing test resource: " + name);
            }
            return IOUtils.toByteArray(input);
        }
    }

    public static byte[] image(int width, int height, String format) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0x12AB34);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, output)) {
            throw new IOException("No ImageIO writer for " + format);
        }
        return output.toByteArray();
    }
}
