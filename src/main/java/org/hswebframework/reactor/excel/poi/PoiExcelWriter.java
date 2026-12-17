package org.hswebframework.reactor.excel.poi;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.openxml4j.opc.ZipPackage;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.hswebframework.reactor.excel.*;
import org.hswebframework.reactor.excel.context.Context;
import org.hswebframework.reactor.excel.poi.options.CellOption;
import org.hswebframework.reactor.excel.poi.options.ImageLayoutOption;
import org.hswebframework.reactor.excel.poi.options.RowOption;
import org.hswebframework.reactor.excel.poi.options.SheetOption;
import org.hswebframework.reactor.excel.poi.options.WorkbookOption;
import org.hswebframework.reactor.excel.spi.ExcelWriter;
import org.hswebframework.reactor.excel.utils.StreamUtils;
import reactor.core.Exceptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.MonoSink;
import reactor.core.scheduler.Scheduler;
import reactor.core.scheduler.Schedulers;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Apache POI based XLSX serializer.
 *
 * <p>POI workbook mutation, final serialization, and lifecycle cleanup are blocking operations and
 * are isolated on the scheduler selected by {@link BlockingSchedulerOption}, or
 * {@link Schedulers#boundedElastic()} by default. The writer uses a one-cell scheduler prefetch, but
 * XLSX bytes are available only after the workbook has been built, so byte demand does not provide
 * cell-level backpressure.</p>
 */
@Slf4j
public class PoiExcelWriter implements ExcelWriter {

    @Override
    public String[] getSupportFormat() {
        return new String[]{ExcelWriter.FORMAT_XLSX};
    }

    @SneakyThrows
    protected Workbook createWorkBook() {
        if (!ZipPackage.useTempFilePackageParts()) {
            return new SXSSFWorkbook();
        }

        // A new XSSFWorkbook saves its package to an internal byte array on close.
        // Reopen an empty workbook so that close won't serialize all the images again.
        ByteArrayOutputStream template = new ByteArrayOutputStream();
        try (XSSFWorkbook empty = new XSSFWorkbook()) {
            empty.write(template);
        }
        return new SXSSFWorkbook(new XSSFWorkbook(new ByteArrayInputStream(template.toByteArray())));
    }

    /**
     * Serialize and close a workbook after the cell source has completed successfully.
     *
     * <p>This hook is not invoked for source errors or cancellation. Implementations that own
     * additional resources should release them in {@link #closeResources(Workbook, OutputStream)}.
     * Serialization failures propagate to the reactive chain and then use that cleanup hook.</p>
     *
     * @param workbook completed workbook
     * @param stream target output stream
     */
    @SneakyThrows
    protected void writeAndClose(Workbook workbook, OutputStream stream) {
        workbook.write(stream);
        stream.flush();
        try {
            workbook.close();
        } finally {
            stream.close();
        }
    }

    /**
     * Release workbook and stream resources after acquisition failure, source error, cancellation,
     * or serialization failure.
     *
     * <p>The configured blocking scheduler invokes this hook at most once for an acquired resource.
     * Overrides should release additional resources without re-serializing the workbook.</p>
     *
     * @param workbook workbook to close, or {@code null} when creation failed
     * @param stream output stream to close
     * @since 1.0.7
     */
    protected void closeResources(Workbook workbook, OutputStream stream) {
        StreamUtils.safeClose(workbook);
        StreamUtils.safeClose(stream);
    }

    private void handleWriteOption(Workbook workbook, Context context, Options... options) {
        for (Options opts : options) {
            opts.handleOptions(WorkbookOption.class, opt -> opt.workbook(workbook, context));
        }
    }

    private void handleWriteOption(Sheet sheet, Context context, Options... options) {
        for (Options opts : options) {
            opts.handleOptions(SheetOption.class, opt -> opt.sheet(sheet, context));
        }
    }

    private void handleWriteOption(Row row, Context context, Options... options) {
        for (Options opts : options) {
            opts.handleOptions(RowOption.class, opt -> opt.row(row, context));
        }
    }

    private void handleWriteOption(Cell poiCell, WritableCell cell, Context context, Options... options) {
        ImageLayoutOption imageOption = ImageLayoutOption.DEFAULT;
        for (Options opts : options) {
            for (CellOption option : opts.getOptions(CellOption.class)) {
                if (option instanceof ImageLayoutOption) {
                    imageOption = (ImageLayoutOption) option;
                } else {
                    option.cell(poiCell, cell, context);
                }
            }
        }
        // Select one layout and draw after styles so global and cell options do not duplicate pictures.
        imageOption.cell(poiCell, cell, context);
    }

    private Row writeCell(Workbook workbook,
                          Context context,
                          Options opts,
                          WritableCell cell) {
        Sheet sheet;
        Options cellOpts = cell.options();
        try {
            sheet = workbook.getSheetAt(cell.getSheetIndex());
        } catch (IllegalArgumentException e) {
            sheet = workbook.createSheet();
            handleWriteOption(sheet, context, opts, cellOpts);
        }
        int rowIndex = (int) cell.getRowIndex();
        Row row = sheet.getRow(rowIndex);
        if (row == null) {
            row = sheet.createRow(rowIndex);
            handleWriteOption(row, context, opts, cellOpts);
        }
        Cell poiCell = row.getCell(cell.getColumnIndex());
        if (poiCell == null) {
            poiCell = row.createCell(cell.getColumnIndex());
        }
        wrapCell(poiCell, cell);
        handleWriteOption(poiCell, cell, context, opts, cellOpts);
        return row;
    }

    static Comparator<WritableCell> comparator = Comparator
            .comparing(WritableCell::getSheetIndex)
            .thenComparing(WritableCell::getRowIndex)
            .thenComparing(WritableCell::getColumnIndex);

    @Override
    public Mono<Void> write(Flux<WritableCell> dataStream,
                            OutputStream outputStream,
                            ExcelOption... options) {
        Scheduler scheduler = BlockingSchedulerOption.resolve(options);
        return Mono.usingWhen(
            acquireWriteResource(outputStream, scheduler, options),
            resource -> resource.write(dataStream),
            PoiWriteResource::closeAsync,
            (resource, error) -> {
                log.error("Excel writing failed, cleaning up workbook", error);
                return resource.closeAsync();
            },
            resource -> {
                log.warn("Excel writing cancelled, cleaning up workbook");
                return resource.closeAsync();
            }
        );
    }

    private Mono<PoiWriteResource> acquireWriteResource(OutputStream outputStream,
                                                        Scheduler scheduler,
                                                        ExcelOption... options) {
        return Mono.create(sink -> {
            PoiWriteResourceAcquisition acquisition =
                new PoiWriteResourceAcquisition(outputStream, scheduler, options);
            sink.onCancel(acquisition::cancel);
            scheduler.schedule(() -> acquisition.acquire(sink));
        });
    }

    @SneakyThrows
    private PoiWriteResource createWriteResource(OutputStream outputStream,
                                                 Scheduler scheduler,
                                                 ExcelOption... options) {
        // Validate before ownership transfer so an invalid scheduler never runs POI or cleanup on
        // an event-loop thread. The caller still owns the untouched stream when validation fails.
        ensureBlockingThread();
        Workbook workbook = null;
        try {
            Context context = Context.create();
            Options opts = options.length > 0 ? Options.of(Arrays.asList(options)) : Options.empty();
            workbook = createWorkBook();
            handleWriteOption(workbook, context, opts);
            return new PoiWriteResource(workbook, outputStream, context, opts, scheduler);
        } catch (Throwable error) {
            closeResources(workbook, outputStream);
            throw error;
        }
    }

    /**
     * Owns a newly created workbook until its MonoSink-to-usingWhen transfer is complete.
     * Cancellation changes state only; the configured acquisition worker closes resources
     * when the transfer did not complete.
     */
    private final class PoiWriteResourceAcquisition {

        private static final int ACTIVE = 0;

        private static final int CANCELLED = 1;

        private static final int TRANSFERRED = 2;

        private final OutputStream outputStream;

        private final ExcelOption[] options;

        private final Scheduler scheduler;

        private final AtomicInteger state = new AtomicInteger(ACTIVE);

        private PoiWriteResourceAcquisition(OutputStream outputStream,
                                            Scheduler scheduler,
                                            ExcelOption[] options) {
            this.outputStream = outputStream;
            this.scheduler = scheduler;
            this.options = options;
        }

        private void acquire(MonoSink<PoiWriteResource> sink) {
            PoiWriteResource resource;
            try {
                resource = createWriteResource(outputStream, scheduler, options);
            } catch (Throwable error) {
                Exceptions.throwIfFatal(error);
                if (state.compareAndSet(ACTIVE, TRANSFERRED)) {
                    sink.error(error);
                }
                return;
            }

            if (state.get() == CANCELLED) {
                resource.closeResources();
                return;
            }

            sink.success(resource);
            if (!state.compareAndSet(ACTIVE, TRANSFERRED)) {
                // Cancellation won before usingWhen completed the ownership transfer. This still
                // runs on the acquisition worker, so closing cannot block the cancelling thread.
                resource.closeResources();
            }
        }

        private void cancel() {
            state.compareAndSet(ACTIVE, CANCELLED);
        }
    }

    private final class PoiWriteResource {

        private final Workbook workbook;

        private final OutputStream outputStream;

        private final Context context;

        private final Options options;

        private final Scheduler scheduler;

        private final ReentrantLock lifecycleLock = new ReentrantLock();

        private boolean closed;

        private final Map<Integer, Map<Integer, Float>> imageRowHeights = new HashMap<>();

        private PoiWriteResource(Workbook workbook,
                                 OutputStream outputStream,
                                 Context context,
                                 Options options,
                                 Scheduler scheduler) {
            this.workbook = workbook;
            this.outputStream = outputStream;
            this.context = context;
            this.options = options;
            this.scheduler = scheduler;
        }

        private Mono<Void> write(Flux<WritableCell> dataStream) {
            // POI mutates workbook state and performs blocking file I/O. Prefetch one keeps the
            // scheduler handoff bounded while every POI callback stays off non-blocking threads.
            return dataStream
                .publishOn(scheduler, 1)
                .doOnNext(this::writeCell)
                .then(Mono.<Void>fromRunnable(this::writeAndClose)
                          .subscribeOn(scheduler));
        }

        private void writeCell(WritableCell cell) {
            lifecycleLock.lock();
            try {
                ensureBlockingThread();
                if (closed) {
                    throw new IllegalStateException("POI writer is closed");
                }
                Row row = PoiExcelWriter.this.writeCell(workbook, context, options, cell);
                Map<Integer, Float> rowHeights = imageRowHeights
                    .computeIfAbsent(cell.getSheetIndex(), ignored -> new HashMap<>());
                if (cell.getType() == CellDataType.IMAGE) {
                    rowHeights.merge(row.getRowNum(), row.getHeightInPoints(), Math::max);
                }
                Float imageRowHeight = rowHeights.get(row.getRowNum());
                if (imageRowHeight != null) {
                    // Fixed cells and data rows may revisit this row after other rows were written.
                    row.setHeightInPoints(Math.max(row.getHeightInPoints(), imageRowHeight));
                }
            } finally {
                lifecycleLock.unlock();
            }
        }

        private void writeAndClose() {
            lifecycleLock.lock();
            try {
                ensureBlockingThread();
                if (closed) {
                    return;
                }
                PoiExcelWriter.this.writeAndClose(workbook, outputStream);
                closed = true;
            } finally {
                lifecycleLock.unlock();
            }
        }

        private Mono<Void> closeAsync() {
            // Cancellation can originate from an event loop. Cleanup is scheduled before taking
            // the lifecycle lock, so cancel never blocks behind an in-flight POI operation.
            return Mono
                .<Void>fromRunnable(this::closeResources)
                .subscribeOn(scheduler);
        }

        private void closeResources() {
            lifecycleLock.lock();
            try {
                ensureBlockingThread();
                if (closed) {
                    return;
                }
                closed = true;
                PoiExcelWriter.this.closeResources(workbook, outputStream);
            } finally {
                lifecycleLock.unlock();
            }
        }
    }

    private static void ensureBlockingThread() {
        if (Schedulers.isInNonBlockingThread()) {
            throw new IllegalStateException(
                "POI blocking scheduler executed on a Reactor non-blocking thread"
            );
        }
    }

    protected void wrapCell(Cell poiCell, WritableCell cell) {
        if (cell.getType() == CellDataType.IMAGE) {
            poiCell.setBlank();
            return;
        }
        Object val = cell.value().orElse(null);
        if (val == null) {
            poiCell.setBlank();
            return;
        }

        switch (cell.getType()) {
            case BOOLEAN:
                poiCell.setCellValue((Boolean) val);
                break;
            case NUMBER:
                if (val instanceof Number) {
                    poiCell.setCellValue(((Number) val).doubleValue());
                    break;
                }
                poiCell.setCellValue(String.valueOf(val));
                break;
            case DATE_TIME:
                if (val instanceof Long) {
                    val = new Date((Long) val);
                }
                if (val instanceof Date) {
                    poiCell.setCellValue((Date) val);
                } else if (val instanceof LocalDate) {
                    poiCell.setCellValue((LocalDate) val);
                } else if (val instanceof LocalDateTime) {
                    poiCell.setCellValue((LocalDateTime) val);
                }
                poiCell.setCellValue(String.valueOf(val));
                break;
            case FORMULA:
                poiCell.setCellFormula(String.valueOf(val));
                break;
            default:
                poiCell.setCellValue(String.valueOf(val));
                break;
        }

    }

    @Override
    public boolean isSupportMultiSheet() {
        return true;
    }
}
