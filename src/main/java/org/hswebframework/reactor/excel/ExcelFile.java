package org.hswebframework.reactor.excel;

import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.hswebframework.reactor.excel.utils.StreamUtils;
import reactor.core.publisher.Flux;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.function.Function;

/**
 * A caller-owned local workbook. Keep the file unchanged and this handle open until all
 * consumers of the rows (including deferred image streams) have finished. Closing the
 * handle releases the media archive without deleting the file.
 */
public final class ExcelFile implements Closeable {

    private final File file;
    private ZipSecureFile media;
    private boolean closed;

    public ExcelFile(File file) {
        this.file = file;
    }

    public File getFile() {
        return file;
    }

    /** Adapt a stream-based reader, opening a fresh stream for each subscription. */
    public <T> Flux<T> readStream(Function<InputStream, Flux<? extends T>> reader) {
        return Flux.using(() -> Files.newInputStream(file.toPath()), reader, StreamUtils::safeClose);
    }

    /**
     * Open an independent stream for an XLSX part. All images share one ZIP directory,
     * even when a result writer reads them again after the workbook scan has finished.
     */
    public synchronized InputStream openPart(String name) throws IOException {
        if (closed) {
            throw new IOException("Excel file is closed");
        }
        if (media == null) {
            media = new ZipSecureFile(file);
        }
        return media.getInputStream(media.getEntry(name));
    }

    @Override
    public synchronized void close() throws IOException {
        closed = true;
        if (media != null) {
            media.close();
            media = null;
        }
    }
}
