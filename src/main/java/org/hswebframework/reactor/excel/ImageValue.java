package org.hswebframework.reactor.excel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Value of an IMAGE cell, shared by readers and writers for both single and multiple images.
 * The image list is copied and exposed as an unmodifiable snapshot; image bytes are not copied.
 */
public final class ImageValue {

    private final List<ImageData> images;

    private ImageValue(List<ImageData> images) {
        this.images = Collections.unmodifiableList(new ArrayList<>(images));
    }

    public static ImageValue of(ImageData... images) {
        return of(Arrays.asList(images));
    }

    public static ImageValue of(List<ImageData> images) {
        return new ImageValue(images);
    }

    public List<ImageData> getImages() {
        return images;
    }
}
