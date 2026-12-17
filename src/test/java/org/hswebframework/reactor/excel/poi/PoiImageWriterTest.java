package org.hswebframework.reactor.excel.poi;

import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.Picture;
import org.apache.poi.ss.usermodel.Shape;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hswebframework.reactor.excel.BlockHoundTestSupport;
import org.hswebframework.reactor.excel.Cell;
import org.hswebframework.reactor.excel.CellDataType;
import org.hswebframework.reactor.excel.ExcelHeader;
import org.hswebframework.reactor.excel.ImageData;
import org.hswebframework.reactor.excel.ImageTestSupport;
import org.hswebframework.reactor.excel.ImageValue;
import org.hswebframework.reactor.excel.ReactorExcel;
import org.hswebframework.reactor.excel.WritableCell;
import org.hswebframework.reactor.excel.poi.options.CellOption;
import org.hswebframework.reactor.excel.poi.options.PoiWriteOptions;
import org.hswebframework.reactor.excel.utils.StreamUtils;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.drawingml.x2006.spreadsheetDrawing.CTDrawing;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PoiImageWriterTest {

    @BeforeAll
    static void installBlockHound() {
        BlockHoundTestSupport.install();
    }

    @Test
    void shouldWriteResourceImagesToFileWithTextHeaders() throws IOException {
        byte[] wide = ImageTestSupport.resource("/images/wide.png");
        byte[] tall = ImageTestSupport.resource("/images/tall.jpg");
        ImageData first = ImageData.of(wide, PictureType.PNG);
        ImageData second = ImageData.of(tall, PictureType.JPEG);
        Path file = Paths.get("target", "images.xlsx");
        Files.createDirectories(file.getParent());
        Map<String, Object> one = new HashMap<>();
        one.put("name", "single");
        one.put("pictures", ImageValue.of(first));
        Map<String, Object> many = new HashMap<>();
        many.put("name", "multiple");
        many.put("pictures", ImageValue.of(Arrays.asList(first, second)));

        ReactorExcel
            .xlsxWriter()
            .justWrite()
            .sheet(sheet -> sheet
                .name("Images")
                .firstRowIndex(2)
                .header("name", "Name")
                .header(new ExcelHeader("pictures", "Pictures", CellDataType.IMAGE))
                .rows(Flux.just(one, many)))
            .write(Files.newOutputStream(file))
            .block(Duration.ofSeconds(10));

        try (XSSFWorkbook workbook = new XSSFWorkbook(Files.newInputStream(file))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("Pictures", sheet.getRow(2)
                .getCell(1)
                .getStringCellValue());
            assertEquals(CellType.BLANK, sheet.getRow(3)
                .getCell(1)
                .getCellType());
            assertEquals(CellType.BLANK, sheet.getRow(4)
                .getCell(1)
                .getCellType());
            List<Picture> pictures = pictures(sheet);
            assertEquals(3, pictures.size());
            assertArrayEquals(wide, pictures.get(0)
                .getPictureData()
                .getData());
            assertArrayEquals(wide, pictures.get(1)
                .getPictureData()
                .getData());
            assertArrayEquals(tall, pictures.get(2)
                .getPictureData()
                .getData());
            CTDrawing drawing = workbook
                .getSheetAt(0)
                .getDrawingPatriarch()
                .getCTDrawing();
            for (int i = 0; i < pictures.size(); i++) {
                ClientAnchor anchor = pictures.get(i)
                    .getClientAnchor();
                int row = i == 0 ? 3 : 4;
                assertEquals(row, anchor.getRow1());
                assertEquals(row, anchor.getRow2());
                assertEquals(1, anchor.getCol1());
                assertEquals(1, anchor.getCol2());
                // POI 5.2.3 does not restore editAs into getAnchorType() when re-opening a file.
                assertEquals("oneCell", drawing.getTwoCellAnchorArray(i)
                    .getEditAs()
                    .toString());
                assertTrue(anchor.getDx1() >= 0);
                assertTrue(anchor.getDx2() <= sheet.getColumnWidthInPixels(1) * Units.EMU_PER_PIXEL);
                assertTrue(anchor.getDy1() >= 0);
                assertTrue(anchor.getDy2() <= sheet.getRow(row)
                    .getHeightInPoints() * Units.EMU_PER_POINT);
            }
            ClientAnchor left = pictures.get(1)
                .getClientAnchor();
            ClientAnchor right = pictures.get(2)
                .getClientAnchor();
            ClientAnchor single = pictures.get(0)
                .getClientAnchor();
            assertEquals(80 * Units.EMU_PER_PIXEL, single.getDx2() - single.getDx1(),
                         "a later wider image row stretched the first row's picture");
            assertTrue(left.getDx2() < right.getDx1(), "pictures overlap");
            assertEquals(2D, (double) (left.getDx2() - left.getDx1()) / (left.getDy2() - left.getDy1()), 0.001);
            assertEquals(1D / 3, (double) (right.getDx2() - right.getDx1()) / (right.getDy2() - right.getDy1()), 0.001);
        }
    }

    @Test
    void shouldSupportLegacyWriterHeaderOptionsAndImageValues() throws IOException {
        byte[] bytes = ImageTestSupport.resource("/images/wide.png");
        ExcelHeader header = new ExcelHeader("pictures", "Pictures", CellDataType.IMAGE)
            .options(options -> options.option(PoiWriteOptions.images(120, 60, 6)));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ReactorExcel
            .<Map<String, Object>>writer("xlsx")
            .header(header)
            .option(PoiWriteOptions.images(30, 30, 2))
            .write(Flux.just(Collections.<String, Object>singletonMap(
                "pictures", ImageValue.of(new ImageData[]{ImageData.of(bytes), ImageData.of(bytes)}))), output)
            .block(Duration.ofSeconds(10));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("Pictures", sheet.getRow(0)
                .getCell(0)
                .getStringCellValue());
            assertEquals(2, pictures(sheet)
                .size());
            ClientAnchor anchor = pictures(sheet)
                .get(0)
                .getClientAnchor();
            assertEquals(120 * Units.EMU_PER_PIXEL, anchor.getDx2() - anchor.getDx1());
            assertEquals(60 * Units.EMU_PER_PIXEL, anchor.getDy2() - anchor.getDy1());
        }
    }

    @Test
    void shouldApplyGlobalImageLayoutOnceAfterOrdinaryOptions() throws IOException {
        byte[] bytes = ImageTestSupport.resource("/images/wide.png");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new PoiExcelWriter()
            .write(Flux.just(
                WritableCell.of(0, 0, 0, CellDataType.STRING, "Pictures", true),
                WritableCell.of(0, 1, 0, CellDataType.IMAGE, ImageValue.of(ImageData.of(bytes)), true)
            ), output,
                   PoiWriteOptions.images(20, 20, 1),
                   PoiWriteOptions.images(100, 50, 4),
                   CellOption.of((poi, cell) -> {
                       poi
                           .getSheet()
                           .setColumnWidth(0, 256);
                       poi
                           .getRow()
                           .setHeightInPoints(15);
                   }))
            .block(Duration.ofSeconds(10));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("Pictures", sheet.getRow(0)
                .getCell(0)
                .getStringCellValue());
            List<Picture> pictures = pictures(sheet);
            assertEquals(1, pictures.size());
            ClientAnchor anchor = pictures.get(0)
                .getClientAnchor();
            assertEquals(100 * Units.EMU_PER_PIXEL, anchor.getDx2() - anchor.getDx1());
            assertEquals(50 * Units.EMU_PER_PIXEL, anchor.getDy2() - anchor.getDy1());
            assertTrue(anchor.getDx2() <= sheet.getColumnWidthInPixels(0) * Units.EMU_PER_PIXEL);
            assertTrue(anchor.getDy2() <= sheet.getRow(1)
                .getHeightInPoints() * Units.EMU_PER_POINT);
        }
    }

    @Test
    void shouldKeepImageRowHeightWhenLaterColumnsApplySmallerStyles() throws IOException {
        byte[] bytes = ImageTestSupport.resource("/images/tall.jpg");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new PoiExcelWriter()
            .write(Flux.just(
                WritableCell.of(0, 0, 0, CellDataType.IMAGE, ImageValue.of(ImageData.of(bytes)), false),
                WritableCell.of(0, 0, 1, CellDataType.STRING, "text", true)
            ), output, CellOption.of((poi, cell) -> poi.getRow()
                .setHeightInPoints(15)))
            .block(Duration.ofSeconds(10));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            ClientAnchor anchor = pictures(sheet)
                .get(0)
                .getClientAnchor();
            assertTrue(anchor.getDy2() <= sheet.getRow(0)
                .getHeightInPoints() * Units.EMU_PER_POINT);
        }
    }

    @Test
    void shouldKeepImageRowHeightsWhenDataRowsRevisitFixedCells() throws IOException {
        ImageValue image = ImageValue.of(ImageData.of(ImageTestSupport.resource("/images/tall.jpg")));
        WritableCell tall = WritableCell.of(0, 1, 1, CellDataType.IMAGE, image, false);
        tall.options()
            .option(PoiWriteOptions.images(80, 120, 4));
        WritableCell shortImage = WritableCell.of(0, 1, 2, CellDataType.IMAGE, image, true);
        shortImage.options()
            .option(PoiWriteOptions.images(80, 40, 4));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ReactorExcel
            .xlsxWriter()
            .justWrite()
            .sheet(sheet -> sheet
                .header("name", "Name")
                .rows(Flux.just(
                    Collections.<String, Object>singletonMap("name", "first"),
                    Collections.<String, Object>singletonMap("name", "second"),
                    Collections.<String, Object>singletonMap("name", "without image")))
                .cell(tall)
                .cell(shortImage)
                .cell(Cell.of(2, 1, true, image, CellDataType.IMAGE)))
            .option(CellOption.of((poi, cell) -> poi
                .getRow()
                .setHeightInPoints(15)))
            .write(output)
            .block(Duration.ofSeconds(10));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals((float) Units.pixelToPoints(128), sheet.getRow(1)
                .getHeightInPoints());
            assertEquals((float) Units.pixelToPoints(88), sheet.getRow(2)
                .getHeightInPoints());
            assertEquals(15F, sheet.getRow(3)
                .getHeightInPoints());
            assertEquals("first", sheet.getRow(1)
                .getCell(0)
                .getStringCellValue());
            assertEquals("second", sheet.getRow(2)
                .getCell(0)
                .getStringCellValue());
            List<Picture> pictures = pictures(sheet);
            assertEquals(3, pictures.size());
            for (Picture picture : pictures) {
                ClientAnchor anchor = picture.getClientAnchor();
                assertTrue(anchor.getDy2() <= sheet.getRow(anchor.getRow1())
                    .getHeightInPoints() * Units.EMU_PER_POINT);
            }
        }
    }

    @Test
    void shouldKeepImageRowHeightsIndependentWhenRevisitingSheets() throws IOException {
        ImageValue image = ImageValue.of(ImageData.of(ImageTestSupport.resource("/images/tall.jpg")));
        WritableCell tall = WritableCell.of(0, 0, 0, CellDataType.IMAGE, image, false);
        tall.options()
            .option(PoiWriteOptions.images(80, 120, 4));
        WritableCell shortImage = WritableCell.of(1, 0, 0, CellDataType.IMAGE, image, false);
        shortImage.options()
            .option(PoiWriteOptions.images(80, 40, 4));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new PoiExcelWriter()
            .write(Flux.just(
                tall,
                shortImage,
                WritableCell.of(0, 0, 1, CellDataType.STRING, "first", true),
                WritableCell.of(1, 0, 1, CellDataType.STRING, "second", true)
            ), output, CellOption.of((poi, cell) -> poi
                .getRow()
                .setHeightInPoints(15)))
            .block(Duration.ofSeconds(10));

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            assertEquals((float) Units.pixelToPoints(128), workbook.getSheetAt(0)
                .getRow(0)
                .getHeightInPoints());
            assertEquals((float) Units.pixelToPoints(48), workbook.getSheetAt(1)
                .getRow(0)
                .getHeightInPoints());
        }
    }

    @Test
    void shouldHandleEmptyImagesAndIndependentSheets() throws IOException {
        ImageData image = ImageData.of(ImageTestSupport.resource("/images/wide.png"));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ReactorExcel
            .xlsxWriter()
            .multiSheet()
            .cellSheet(0, sheet -> sheet
                .cell(Cell.of(0, 0, true, null, CellDataType.IMAGE))
                .cell(Cell.of(1, 0, true, ImageValue.of(), CellDataType.IMAGE))
                .cell(Cell.of(2, 0, true, ImageValue.of(image), CellDataType.IMAGE)))
            .cellSheet(1, sheet -> sheet
                .cell(Cell.of(0, 1, true, ImageValue.of(image, image), CellDataType.IMAGE)))
            .write(output)
            .block(Duration.ofSeconds(10));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            assertEquals(1, pictures(workbook.getSheetAt(0))
                .size());
            assertEquals(2, pictures(workbook.getSheetAt(1))
                .size());
            assertEquals(2, pictures(workbook.getSheetAt(0))
                .get(0)
                .getClientAnchor()
                .getRow1());
            assertEquals(1, pictures(workbook.getSheetAt(1))
                .get(0)
                .getClientAnchor()
                .getCol1());
        }
    }

    @Test
    void shouldPreservePicturesAcrossTheStreamingRowWindow() throws IOException {
        ImageData image = ImageData.of(ImageTestSupport.resource("/images/wide.png"));
        ImageValue value = ImageValue.of(image);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new PoiExcelWriter()
            .write(Flux.range(0, 125)
                       .map(row -> WritableCell.of(0, row, 0, CellDataType.IMAGE, value, true)), output)
            .block(Duration.ofSeconds(10));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            List<Picture> pictures = pictures(sheet);
            assertEquals(125, pictures.size());
            assertEquals(0, pictures.get(0)
                .getClientAnchor()
                .getRow1());
            assertEquals(124, pictures.get(124)
                .getClientAnchor()
                .getRow1());
            assertEquals(CellType.BLANK, sheet.getRow(0)
                .getCell(0)
                .getCellType());
            assertArrayEquals(ImageTestSupport.readBytes(image), pictures.get(124)
                .getPictureData()
                .getData());
        }
    }

    @Test
    void shouldFitLargeImageListsWithinTheExcelColumnWidthLimit() throws IOException {
        ImageData image = ImageData.of(ImageTestSupport.resource("/images/wide.png"));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        new PoiExcelWriter()
            .write(Flux.just(WritableCell.of(0, 0, 0, CellDataType.IMAGE,
                                            ImageValue.of(Collections.nCopies(30, image)), true)), output)
            .block(Duration.ofSeconds(10));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(output.toByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals(255 * 256, sheet.getColumnWidth(0));
            List<Picture> pictures = pictures(sheet);
            assertEquals(30, pictures.size());
            for (int i = 0; i < pictures.size(); i++) {
                ClientAnchor anchor = pictures.get(i)
                    .getClientAnchor();
                assertTrue(anchor.getDx2() <= sheet.getColumnWidthInPixels(0) * Units.EMU_PER_PIXEL);
                if (i > 0) {
                    assertTrue(pictures.get(i - 1)
                        .getClientAnchor()
                        .getDx2() < anchor.getDx1());
                }
            }
        }
    }

    @Test
    void shouldWritePreparedImagesOnBlockingSchedulerAndSupportResubscription() throws IOException {
        byte[] bytes = ImageTestSupport.resource("/images/tall.jpg");
        ImageValue value = ImageValue.of(ImageData.of(bytes));
        AtomicInteger subscriptions = new AtomicInteger();
        AtomicBoolean nonBlocking = new AtomicBoolean(true);
        PoiExcelWriter writer = new PoiExcelWriter() {
            @Override
            protected void wrapCell(org.apache.poi.ss.usermodel.Cell poi, WritableCell cell) {
                nonBlocking.set(Schedulers.isInNonBlockingThread());
                super.wrapCell(poi, cell);
            }
        };
        Flux<WritableCell> source = Flux
            .defer(() -> {
                subscriptions.incrementAndGet();
                return Flux.just(WritableCell.of(0, 0, 0, CellDataType.IMAGE, value, true));
            })
            .subscribeOn(Schedulers.parallel());
        Flux<byte[]> export = writer
            .write(source)
            .map(StreamUtils::releaseToByteArray);
        assertEquals(0, subscriptions.get());
        ByteArrayOutputStream file = export
            .collect(ByteArrayOutputStream::new, (output, chunk) -> output.write(chunk, 0, chunk.length))
            .block(Duration.ofSeconds(10));
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(file.toByteArray()))) {
            assertArrayEquals(bytes, pictures(workbook.getSheetAt(0))
                .get(0)
                .getPictureData()
                .getData());
        }
        export
            .then()
            .block(Duration.ofSeconds(10));
        assertEquals(2, subscriptions.get());
        assertFalse(nonBlocking.get());
    }

    @Test
    void stringImageShouldFailAndCleanUpWithoutSerializing() {
        AtomicInteger cleanups = new AtomicInteger();
        AtomicInteger writes = new AtomicInteger();
        AtomicInteger closes = new AtomicInteger();
        PoiExcelWriter writer = new PoiExcelWriter() {
            @Override
            protected void writeAndClose(Workbook workbook, OutputStream stream) {
                writes.incrementAndGet();
                super.writeAndClose(workbook, stream);
            }

            @Override
            protected void closeResources(Workbook workbook, OutputStream stream) {
                cleanups.incrementAndGet();
                super.closeResources(workbook, stream);
            }
        };
        OutputStream output = new ByteArrayOutputStream() {
            @Override
            public void close() {
                closes.incrementAndGet();
            }
        };
        StepVerifier
            .create(writer.write(Flux.just(WritableCell.of(0, 0, 0, CellDataType.IMAGE,
                                                          "https://example.com/photo.png", true)), output))
            .expectError(IllegalArgumentException.class)
            .verify(Duration.ofSeconds(10));
        assertEquals(0, writes.get());
        assertEquals(1, cleanups.get());
        assertEquals(1, closes.get());
    }

    private static List<Picture> pictures(Sheet sheet) {
        List<Picture> pictures = new ArrayList<>();
        Drawing<?> drawing = sheet.getDrawingPatriarch();
        if (drawing != null) {
            for (Shape shape : drawing) {
                if (shape instanceof Picture) {
                    pictures.add((Picture) shape);
                }
            }
        }
        return pictures;
    }
}
