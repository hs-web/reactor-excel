package org.hswebframework.reactor.excel.poi.options;

import lombok.Getter;
import lombok.SneakyThrows;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.util.IOUtils;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hswebframework.reactor.excel.CellDataType;
import org.hswebframework.reactor.excel.ImageData;
import org.hswebframework.reactor.excel.ImageValue;
import org.hswebframework.reactor.excel.WritableCell;
import org.hswebframework.reactor.excel.context.Context;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.List;

/**
 * Writes IMAGE values inside their cells using maximum thumbnail dimensions and spacing in pixels.
 * Multiple images are arranged horizontally. The writer selects one cell/header or global layout,
 * using {@link #DEFAULT} when absent, and invokes it once after ordinary cell options.
 */
@Getter
public final class ImageLayoutOption implements CellOption {

    public static final ImageLayoutOption DEFAULT = new ImageLayoutOption(80, 80, 4);

    private final int width;

    private final int height;

    private final int gap;

    public ImageLayoutOption(int width, int height, int gap) {
        // Excel rows are limited to 409 points; the gap also serves as outer padding.
        if (width <= 0 || height <= 0 || gap < 0
            || height + 2L * gap > Units.pointsToPixel(409)) {
            throw new IllegalArgumentException("Invalid image dimensions or spacing for an Excel row");
        }
        this.width = width;
        this.height = height;
        this.gap = gap;
    }

    @Override
    public void cell(Cell poiCell, WritableCell cell) {
        cell(poiCell, cell, Context.create());
    }

    @Override
    @SneakyThrows
    public void cell(Cell poiCell, WritableCell cell, Context context) {
        if (cell.getType() != CellDataType.IMAGE) {
            return;
        }
        Object value = cell
            .value()
            .orElse(null);
        if (value == null) {
            return;
        }
        if (!(value instanceof ImageValue)) {
            throw new IllegalArgumentException("IMAGE values must be ImageValue");
        }
        List<ImageData> images = ((ImageValue) value).getImages();
        if (images.isEmpty()) {
            return;
        }

        Row row = poiCell.getRow();
        Sheet sheet = row.getSheet();
        Workbook workbook = sheet.getWorkbook();
        int column = poiCell.getColumnIndex();
        double requestedWidth = (double) images.size() * (width + (double) gap) + gap;
        int columnWidth = (int) Math.min(255 * 256, Math.ceil(requestedWidth * 256 / Units.DEFAULT_CHARACTER_WIDTH));
        sheet.setColumnWidth(column, Math.max(sheet.getColumnWidth(column), columnWidth));
        row.setHeightInPoints(Math.max(row.getHeightInPoints(), (float) Units.pixelToPoints(height + 2 * gap)));
        double slotWidth = Math.min(width,
                                    (sheet.getColumnWidthInPixels(column) - (images.size() + 1D) * gap) / images.size());
        if (slotWidth < 1) {
            throw new IllegalArgumentException("Too many images to fit in one Excel column with the configured spacing");
        }
        Drawing<?> drawing = context.computeIfAbsent(sheet, ignored -> sheet.createDrawingPatriarch());
        Workbook pictureWorkbook = workbook instanceof SXSSFWorkbook
            ? ((SXSSFWorkbook) workbook).getXSSFWorkbook()
            : workbook;
        for (int i = 0; i < images.size(); i++) {
            ImageData image = images.get(i);
            int pictureIndex;
            Dimension size;
            try (InputStream stream = image.openStream()) {
                stream.mark(1);
                if (stream.read() < 0) {
                    continue;
                }
                stream.reset();
                PictureType pictureType = image.getPictureType(stream);
                if (pictureWorkbook instanceof XSSFWorkbook) {
                    XSSFWorkbook xssf = (XSSFWorkbook) pictureWorkbook;
                    pictureIndex = xssf.addPicture(stream, pictureType.ooxmlId);
                    // Read the embedded image header without reopening the source or copying the image.
                    try (InputStream embedded = xssf
                        .getAllPictures()
                        .get(pictureIndex)
                        .getPackagePart()
                        .getInputStream()) {
                        size = readDimensions(embedded, pictureType);
                    }
                } else {
                    byte[] bytes = IOUtils.toByteArray(stream);
                    size = readDimensions(new ByteArrayInputStream(bytes), pictureType);
                    pictureIndex = workbook.addPicture(bytes, pictureType.ooxmlId);
                }
            }

            double scale = Math.min(slotWidth / size.width, (double) height / size.height);
            double pictureWidth = size.width * scale;
            double pictureHeight = size.height * scale;
            double left = gap + i * (slotWidth + gap) + (slotWidth - pictureWidth) / 2;
            double top = (row.getHeightInPoints() * Units.PIXEL_DPI / Units.POINT_DPI - pictureHeight) / 2;
            ClientAnchor anchor = workbook
                .getCreationHelper()
                .createClientAnchor();
            // Both markers stay inside this cell. Later wider rows do not stretch earlier images.
            anchor.setCol1(column);
            anchor.setCol2(column);
            anchor.setRow1(row.getRowNum());
            anchor.setRow2(row.getRowNum());
            anchor.setDx1((int) Math.round(left * Units.EMU_PER_PIXEL));
            anchor.setDx2((int) Math.round((left + pictureWidth) * Units.EMU_PER_PIXEL));
            anchor.setDy1((int) Math.round(top * Units.EMU_PER_PIXEL));
            anchor.setDy2((int) Math.round((top + pictureHeight) * Units.EMU_PER_PIXEL));
            anchor.setAnchorType(ClientAnchor.AnchorType.MOVE_DONT_RESIZE);
            drawing.createPicture(anchor, pictureIndex);
        }
    }

    private static Dimension readDimensions(InputStream stream, PictureType pictureType) throws IOException {
        // Read dimensions without decoding the entire raster or using ImageIO's disk cache.
        try (MemoryCacheImageInputStream input = new MemoryCacheImageInputStream(stream)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("No ImageIO reader for image type " + pictureType);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                return new Dimension(reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        }
    }
}
