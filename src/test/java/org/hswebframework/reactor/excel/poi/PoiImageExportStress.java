package org.hswebframework.reactor.excel.poi;

import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.openxml4j.opc.ZipPackage;
import org.apache.poi.util.IOUtils;
import org.hswebframework.reactor.excel.CellDataType;
import org.hswebframework.reactor.excel.ImageData;
import org.hswebframework.reactor.excel.ImageValue;
import org.hswebframework.reactor.excel.WritableCell;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Run explicitly with -Xmx160m. The exported ZIP must be larger than the test JVM's heap.
 * <br>
 * run
 * {@code
 * JAVA_TOOL_OPTIONS=-Xmx160m MAVEN_OPTS=-Xmx512m mvn -Dtest=PoiImageExportStress test
 * }
 *
 * */
class PoiImageExportStress {

    @Disabled
    @Test
    void shouldWriteAndCloseWorkbookLargerThanHeap(@TempDir Path directory) throws IOException {
        // Random pixels keep the PNG incompressible. Reuse one source so the input stays small.
        BufferedImage image = new BufferedImage(256, 256, BufferedImage.TYPE_3BYTE_BGR);
        DataBufferByte pixels = (DataBufferByte) image
            .getRaster()
            .getDataBuffer();
        new Random(42).nextBytes(pixels.getData());
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", buffer));
        byte[] png = buffer.toByteArray();
        int rows = 200;
        int imagesPerRow = 5;
        ImageData picture = ImageData.of(png, PictureType.PNG);
        ImageValue pictures = ImageValue.of(Collections.nCopies(imagesPerRow, picture));
        Flux<WritableCell> cells = Flux
            .range(0, rows)
            .map(row -> WritableCell.of(0, row, 0, CellDataType.IMAGE, pictures, true));
        Path file = directory.resolve("pictures.xlsx");

        boolean previous = ZipPackage.useTempFilePackageParts();
        try {
            ZipPackage.setUseTempFilePackageParts(true);
            new PoiExcelWriter()
                .write(cells, Files.newOutputStream(file))
                .block(Duration.ofMinutes(2));
        } finally {
            ZipPackage.setUseTempFilePackageParts(previous);
        }

        long maxHeap = Runtime
            .getRuntime()
            .maxMemory();
        assertTrue(Files.size(file) > maxHeap, "Run PoiImageExportStress with -Xmx160m");
        // Verify one entry at a time without loading the whole workbook back into memory.
        int count = 0;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("xl/media/")) {
                    continue;
                }
                try (InputStream input = zip.getInputStream(entry)) {
                    assertArrayEquals(png, IOUtils.toByteArray(input), name);
                }
                count++;
            }
        }
        assertEquals(rows * imagesPerRow, count);
    }
}
