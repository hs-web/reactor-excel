package org.hswebframework.reactor.excel.poi;

import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFRelation;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hswebframework.reactor.excel.BoundedCell;
import org.hswebframework.reactor.excel.CellDataType;
import org.hswebframework.reactor.excel.ExcelFile;
import org.hswebframework.reactor.excel.ExcelHeader;
import org.hswebframework.reactor.excel.ImageData;
import org.hswebframework.reactor.excel.ImageTestSupport;
import org.hswebframework.reactor.excel.ImageValue;
import org.hswebframework.reactor.excel.ReactorExcel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class PoiImageReaderTest {

    @Test
    void shouldReopenFileImagesAfterScanUntilFileIsClosed(@TempDir Path directory) throws IOException {
        Path path = directory.resolve("pictures.xlsx");
        Files.write(path, ImageTestSupport.resource("/images/fixed-cells.xlsx"));
        byte[] png = ImageTestSupport.resource("/images/wide.png");
        byte[] jpeg = ImageTestSupport.resource("/images/tall.jpg");
        ImageData first;
        try (ExcelFile file = new ExcelFile(path.toFile())) {
            List<Map<String, Object>> rows = ReactorExcel
                .<Map<String, Object>>xlsxReader(HashMap::new)
                .justReadByHeader()
                .wrapper(ReactorExcel.mapWrapper())
                .readFile(file)
                .collectList()
                .block(Duration.ofSeconds(10));

            assertEquals(2, rows.size());
            ImageValue pictures = (ImageValue) rows
                .get(1)
                .get("Pictures");
            List<ImageData> images = pictures.getImages();
            assertEquals(2, images.size());
            first = images.get(0);
            ImageData second = images.get(1);
            assertEquals(PictureType.PNG, first.getPictureType());
            assertEquals(PictureType.JPEG, second.getPictureType());
            assertArrayEquals(png, ImageTestSupport.readBytes(first));
            assertArrayEquals(jpeg, ImageTestSupport.readBytes(second));
            assertArrayEquals(png, ImageTestSupport.readBytes(first));
        }
        // A byte-array snapshot would still be readable here.
        assertThrows(IOException.class, first::openStream);
        assertTrue(Files.exists(path));
    }

    @Test
    void shouldReadSingleAndMultipleImagesFromFixedCellsInXlsAndXlsx() throws IOException {
        byte[] first = ImageTestSupport.resource("/images/wide.png");
        byte[] second = ImageTestSupport.resource("/images/tall.jpg");
        for (boolean xlsx : new boolean[]{true, false}) {
            byte[] file;
            if (xlsx) {
                file = ImageTestSupport.resource("/images/fixed-cells.xlsx");
            } else {
                file = xlsImages(first, second);
            }
            List<BoundedCell> cells = new PoiExcelReader()
                .read(new ByteArrayInputStream(file))
                .collectList()
                .block(Duration.ofSeconds(10));
            for (BoundedCell cell : cells) {
                assertEquals(3, cell.getNumberOfRows());
                assertEquals(3, cell.getNumberOfColumns());
                assertEquals("Pictures", cell.getSheetName());
            }
            List<BoundedCell> images = cells
                .stream()
                .filter(cell -> cell.getType() == CellDataType.IMAGE)
                .collect(Collectors.toList());

            assertEquals(2, images.size());
            BoundedCell single = images.get(0);
            BoundedCell multiple = images.get(1);
            assertEquals(1, single.getRowIndex());
            assertEquals(1, single.getColumnIndex());
            assertEquals("Pictures", single.getSheetName());
            assertEquals(2, multiple.getRowIndex());
            assertEquals(2, multiple.getColumnIndex());
            assertTrue(multiple.isEndOfRow());
            assertTrue(multiple.isLastRow());
            assertEquals(3, multiple.getNumberOfRows());
            assertEquals(3, multiple.getNumberOfColumns());
            assertArrayEquals(first, ImageTestSupport.readBytes(images(single)
                .get(0)));
            assertEquals(2, images(multiple)
                .size());
            assertEquals(PictureType.PNG, images(multiple)
                .get(0)
                .getPictureType());
            assertEquals(PictureType.JPEG, images(multiple)
                .get(1)
                .getPictureType());
            assertArrayEquals(first, ImageTestSupport.readBytes(images(multiple)
                .get(0)));
            assertArrayEquals(second, ImageTestSupport.readBytes(images(multiple)
                .get(1)));
        }
    }

    private static byte[] xlsImages(byte[] first, byte[] second) throws IOException {
        try (Workbook workbook = new HSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Pictures");
            Row header = sheet.createRow(0);
            header
                .createCell(0)
                .setCellValue("Name");
            header
                .createCell(1)
                .setCellValue("Picture");
            header
                .createCell(2)
                .setCellValue("Pictures");
            for (int rowIndex = 1; rowIndex < 3; rowIndex++) {
                Row row = sheet.createRow(rowIndex);
                for (int column = 0; column < 3; column++) {
                    row.createCell(column);
                }
            }
            Drawing<?> drawing = sheet.createDrawingPatriarch();
            picture(workbook, drawing, first, 1, 1);
            picture(workbook, drawing, first, 2, 2);
            picture(workbook, drawing, second, 2, 2);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            workbook.write(output);
            return output.toByteArray();
        }
    }

    @Test
    void shouldSkipLinkedPicturesAndKeepOrdinaryCellsAndEmbeddedPictures() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (XSSFWorkbook workbook = new XSSFWorkbook(
            new ByteArrayInputStream(ImageTestSupport.resource("/images/fixed-cells.xlsx")))) {
            XSSFDrawing drawing = workbook
                .getSheetAt(0)
                .getDrawingPatriarch();
            XSSFPicture picture = (XSSFPicture) drawing
                .getShapes()
                .get(0);
            String relationship = drawing
                .getPackagePart()
                .addExternalRelationship("https://example.com/picture.png", XSSFRelation.IMAGE_PNG.getRelation())
                .getId();
            picture
                .getCTPicture()
                .getBlipFill()
                .getBlip()
                .unsetEmbed();
            picture
                .getCTPicture()
                .getBlipFill()
                .getBlip()
                .setLink(relationship);
            workbook
                .getSheetAt(0)
                .getRow(1)
                .getCell(1)
                .setCellValue("ordinary text");
            workbook.write(output);
        }

        List<BoundedCell> cells = new PoiExcelReader()
            .read(new ByteArrayInputStream(output.toByteArray()))
            .collectList()
            .block(Duration.ofSeconds(10));
        assertEquals(9, cells.size());
        BoundedCell ordinary = cells.get(4);
        assertEquals(CellDataType.STRING, ordinary.getType());
        assertEquals("ordinary text", ordinary
            .value()
            .get());
        BoundedCell embedded = cells.get(8);
        assertEquals(CellDataType.IMAGE, embedded.getType());
        assertEquals(2, images(embedded)
            .size());
        assertArrayEquals(ImageTestSupport.resource("/images/wide.png"), ImageTestSupport.readBytes(images(embedded)
            .get(0)));
        assertArrayEquals(ImageTestSupport.resource("/images/tall.jpg"), ImageTestSupport.readBytes(images(embedded)
            .get(1)));
    }

    @Test
    void shouldKeepPhysicalCountsForOrdinaryCells() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (Workbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Counts");
            Row header = sheet.createRow(0);
            header.createCell(0);
            header.createCell(1);
            header.createCell(2);
            sheet
                .createRow(1)
                .createCell(0)
                .setCellValue("text");
            workbook.write(output);
        }
        StepVerifier
            .create(new PoiExcelReader()
                .read(new ByteArrayInputStream(output.toByteArray()))
                .filter(cell -> cell.getRowIndex() == 1 && cell.getColumnIndex() == 0))
            .assertNext(cell -> {
                assertEquals(2, cell.getNumberOfRows());
                assertEquals(1, cell.getNumberOfColumns());
                assertEquals(CellDataType.STRING, cell.getType());
                assertEquals("text", cell
                    .value()
                    .get());
            })
            .verifyComplete();
    }

    @Test
    void shouldRoundTripImageColumnsThroughReadToMapAndKeepSheetsIndependent(@TempDir Path directory) throws IOException {
        byte[] first = ImageTestSupport.resource("/images/wide.png");
        byte[] second = ImageTestSupport.resource("/images/tall.jpg");
        ExcelHeader header = new ExcelHeader("pictures", "Pictures", CellDataType.IMAGE);
        Map<String, Object> data = new HashMap<>();
        data.put("name", "example");
        data.put("pictures", ImageValue.of(ImageData.of(first), ImageData.of(second)));
        Path file = directory.resolve("round-trip.xlsx");
        ReactorExcel
            .xlsxWriter()
            .multiSheet()
            .sheet(0, sheet -> sheet
                .name("First")
                .header("name", "Name")
                .header(header)
                .rows(Flux.just(data)))
            .sheet(1, sheet -> sheet
                .name("Second")
                .header("name", "Name")
                .header(header)
                .rows(Flux.just(data)))
            .write(Files.newOutputStream(file))
            .block(Duration.ofSeconds(10));
        try (InputStream input = Files.newInputStream(file)) {
            StepVerifier
                .create(ReactorExcel.readToMap(input, "xlsx"))
                .assertNext(row -> assertRow(row, first, second))
                .assertNext(row -> assertRow(row, first, second))
                .verifyComplete();
        }
    }

    @Test
    void shouldReadNamedSheetsWithFixedImageCells() throws IOException {
        byte[] png = ImageTestSupport.resource("/images/wide.png");
        try (InputStream input = PoiImageReaderTest.class.getResourceAsStream("/images/named-sheets.xlsx")) {
            StepVerifier
                .create(ReactorExcel
                    .<Map<String, Object>>xlsxReader(HashMap::new)
                    .multiSheetByHeader()
                    .oneInstanceEachSheet()
                    .sheet("First", ReactorExcel.mapWrapper()::accept)
                    .sheet("Second", ReactorExcel.mapWrapper()::accept)
                    .read(input))
                .assertNext(row -> assertNamedSheet(row, png, "First"))
                .assertNext(row -> assertNamedSheet(row, png, "Second"))
                .verifyComplete();
        }
    }

    private static void assertNamedSheet(Map<String, Object> row, byte[] png, String name) {
        assertEquals(name, row.get("Tail"));
        ImageValue value = (ImageValue) row.get("Picture");
        List<ImageData> images = value.getImages();
        assertArrayEquals(png, ImageTestSupport.readBytes(images.get(0)));
    }

    private static void picture(Workbook workbook, Drawing<?> drawing, byte[] bytes, int row, int column) {
        ClientAnchor anchor = workbook
            .getCreationHelper()
            .createClientAnchor();
        anchor.setRow1(row);
        anchor.setCol1(column);
        anchor.setRow2(row + 1);
        anchor.setCol2(column + 1);
        ImageData image = ImageData.of(bytes);
        PictureType pictureType = image.getPictureType();
        drawing.createPicture(anchor, workbook.addPicture(bytes, pictureType.ooxmlId));
    }

    private static void assertRow(Map<String, Object> row, byte[] first, byte[] second) {
        assertEquals("example", row.get("Name"));
        ImageValue value = (ImageValue) row.get("Pictures");
        List<ImageData> images = value.getImages();
        assertEquals(2, images.size());
        assertArrayEquals(first, ImageTestSupport.readBytes(images.get(0)));
        assertArrayEquals(second, ImageTestSupport.readBytes(images.get(1)));
    }

    private static List<ImageData> images(BoundedCell cell) {
        Object value = cell
            .value()
            .get();
        assertTrue(value instanceof ImageValue, "IMAGE cell value must be ImageValue");
        return ((ImageValue) value).getImages();
    }
}
