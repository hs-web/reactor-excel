package org.hswebframework.reactor.excel;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ImageValueTest {

    @Test
    void callerChangesShouldNotChangeTheCellImageList() throws IOException {
        ImageData image = ImageData.of(ImageTestSupport.image(8, 4, "png"));
        List<ImageData> images = new ArrayList<>();
        images.add(image);
        ImageValue value = ImageValue.of(images);
        images.clear();

        assertEquals(1, value
            .getImages()
            .size());
        assertSame(image, value
            .getImages()
            .get(0));
        assertThrows(UnsupportedOperationException.class, () -> value
            .getImages()
            .clear());

        ImageData[] array = {image};
        ImageValue fromArray = ImageValue.of(array);
        array[0] = null;
        assertSame(image, fromArray
            .getImages()
            .get(0));
    }
}
