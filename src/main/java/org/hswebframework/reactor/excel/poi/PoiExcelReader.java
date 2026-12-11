package org.hswebframework.reactor.excel.poi;

import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.Picture;
import org.apache.poi.ss.usermodel.PictureData;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Shape;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellAddress;
import org.hswebframework.reactor.excel.BoundedCell;
import org.hswebframework.reactor.excel.ExcelOption;
import org.hswebframework.reactor.excel.ImageData;
import org.hswebframework.reactor.excel.ImageValue;
import org.hswebframework.reactor.excel.spi.ExcelReader;
import reactor.core.publisher.Flux;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PoiExcelReader implements ExcelReader {
    @Override
    public String[] getSupportFormat() {
        return new String[]{"xls", "xlsx"};
    }

    @Override
    public Flux<BoundedCell> read(InputStream inputStream, ExcelOption... options) {

        return Flux.create(sink -> {
            try (Workbook wbs = WorkbookFactory.create(inputStream)) {
                //获取sheets
                int sheetSize = wbs.getNumberOfSheets();
                A:
                for (int x = 0; x < sheetSize; x++) {
                    Sheet sheet = wbs.getSheetAt(x);
                    // 得到总行数
                    int rowNum = sheet.getPhysicalNumberOfRows();
                    if (rowNum <= 0) continue;
                    Row row = sheet.getRow(0);
                    int colNum = row.getPhysicalNumberOfCells();
                    Map<CellAddress, List<ImageData>> images = readImages(sheet);
                    for (int i = 0; i <= rowNum; i++) {
                        if (sink.isCancelled()) {
                            break A;
                        }
                        row = sheet.getRow(i);
                        if (row == null) {
                            continue;
                        }
                        for (int j = 0; j < colNum - 1; j++) {
                            org.apache.poi.ss.usermodel.Cell cell = row.getCell(j);
                            if (cell == null) {
                                sink.next(new NullCell(x, i, j, false, rowNum, colNum, sheetSize));
                                continue;
                            }
                            sink.next(wrapCell(x, cell, false, images));
                        }
                        org.apache.poi.ss.usermodel.Cell lastCell = row.getCell(colNum - 1);
                        if (lastCell == null) {
                            sink.next(new NullCell(x, i, colNum - 1, true, rowNum, colNum, sheetSize));
                            continue;
                        }
                        sink.next(wrapCell(x, lastCell, true, images));
                    }
                }
                sink.complete();
            } catch (Throwable e) {
                sink.error(e);
            }
        });
    }

    private BoundedCell wrapCell(int sheetIndex,
                                 org.apache.poi.ss.usermodel.Cell cell,
                                 boolean endOfRow,
                                 Map<CellAddress, List<ImageData>> images) {
        List<ImageData> cellImages = images.get(new CellAddress(cell));
        if (cellImages == null) {
            return new PoiCell(sheetIndex, cell, endOfRow);
        }
        return new PoiCell(sheetIndex, cell, endOfRow, ImageValue.of(cellImages));
    }

    private Map<CellAddress, List<ImageData>> readImages(Sheet sheet) {
        Map<CellAddress, List<ImageData>> images = new HashMap<>();
        Drawing<?> drawing = sheet.getDrawingPatriarch();
        if (drawing == null) {
            return images;
        }
        for (Shape shape : drawing) {
            if (shape instanceof Picture) {
                Picture picture = (Picture) shape;
                ClientAnchor anchor = picture.getClientAnchor();
                PictureData data = picture.getPictureData();
                if (data == null) {
                    continue;
                }
                ImageData image = ImageData.of(data.getData(), PictureType.findByOoxmlId(data.getPictureType()));
                images
                    .computeIfAbsent(new CellAddress(anchor.getRow1(), anchor.getCol1()),
                                     ignored -> new ArrayList<>())
                    .add(image);
            }
        }
        return images;
    }

    @Override
    public boolean isSupportMultiSheet() {
        return true;
    }
}
