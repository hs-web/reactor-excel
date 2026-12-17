package org.hswebframework.reactor.excel.spi;

import org.hswebframework.reactor.excel.Cell;
import org.hswebframework.reactor.excel.ExcelFile;
import org.hswebframework.reactor.excel.ExcelOption;
import reactor.core.publisher.Flux;

import java.io.InputStream;

public interface ExcelReader {

    String[] getSupportFormat();

    Flux<? extends Cell> read(InputStream inputStream,
                              ExcelOption... options);

    /** Read a local file. The caller owns the file handle and any deferred image sources. */
    default Flux<? extends Cell> readFile(ExcelFile file, ExcelOption... options) {
        return file.readStream(input -> read(input, options));
    }

    boolean isSupportMultiSheet();
}
