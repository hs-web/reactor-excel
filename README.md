# 基于Reactor的excel,csv导入导出

[![Build Status](https://travis-ci.com/hs-web/reactor-excel.svg?branch=master)](https://travis-ci.com/hs-web/reactor-excel)
[![codecov](https://codecov.io/gh/hs-web/reactor-excel/branch/master/graph/badge.svg)](https://codecov.io/gh/hs-web/reactor-excel)

```java
ReactorExcel
        .writeFor("csv")
        .justWrite()
        .sheet(spec->{
            spec.header("id","ID")
                .header("name","name")
                .rows(datas)
        })
        .write(new FileOutputStream("./target/test.csv"))
        .as(StepVerifier::create)
        .expectComplete()
        .verify();

```

```java

ReactorExcel
        .readToMap(inputStream,"csv")
        .as(StepVerifier::create)
        .subscribe(map->System.out.println(map));

```

多sheet写出

```java
 ReactorExcel
        .xlsxWriter()
        .sheet(sheet->{
             sheet.name("S1")
                  .header("id","ID")
                  .header("name","姓名")
                  .rows(dataFlux);
        })
        .sheet(sheet->{
             sheet.cell(0,0,"Name")
                  .cell(1,0,"Age")
                  .cell(0,1,"Test")
                  .cell(1,1,1)
                  .option(sheet_->{//自定义sheet操作
                     sheet_.addMergedRegion(CellRangeAddress.valueOf("A3:B3"));
                     sheet_.addMergedRegion(CellRangeAddress.valueOf("C1:C3"));
                    });
        })
        .write(new FileOutputStream("./target/test.xlsx"))
        .subscribe();
```

`ExcelHeader.type` 描述数据行的类型。`writer(...)`、`xlsxWriter()` 和 `writeFor(...)` 生成的列标题统一使用 `CellDataType.STRING`，数据行仍使用声明的类型，避免布尔、公式等列的文本标题被当作数据转换。

## 图片读写

将数据列声明为 `CellDataType.IMAGE`，即可在 XLSX 中嵌入图片。单元格的读写值统一为 `ImageValue`，通过 `getImages()` 获取其中的 `List<ImageData>`；`ImageData` 描述一张图片的输入流来源和 POI `PictureType` 枚举。单图和多图使用相同的值类型，多图按输入顺序横向排列。

调用方将每行的 `pictures` 字段填为 `ImageValue`；通过输入流工厂提供图片时，无需在构造行数据时提前读完整张图片。URL 下载或 Base64 解码由调用方处理：

```java
ExcelHeader pictures = new ExcelHeader("pictures", "图片", CellDataType.IMAGE)
    .options(options -> options.option(PoiWriteOptions.images(100, 80, 4)));

ReactorExcel
    .xlsxWriter()
    .justWrite()
    .sheet(sheet -> sheet
        .header("name", "名称")
        .header(pictures)
        .rows(dataFlux))
    .write(outputStream);
```

`PoiWriteOptions.images(width, height, gap)` 的单位是像素，定义单图最大显示宽高、图片间距和外边距；也可通过 writer 的 `.option(...)` 全局设置，列/单元格设置优先。默认值为 `80 × 80`、间距 `4`，保持原图比例，自动增大列宽和当前行高。到达 Excel 列宽上限（255 字符）后按可用宽度等比缩小；图片太多、连最小间距都无法容纳时导出失败。`null` 或 `ImageValue.of()` 生成空单元格。表头仍写为文本。

图片通过 POI drawing/anchor 嵌入文件，随单元格移动；这是锚定在单元格区域的图片对象。列宽扩大不会拉伸前面行的图片。PNG、JPEG、GIF、BMP 使用 JDK 自带的 ImageIO；TIFF 等格式的缩略图尺寸读取需要当前 JDK 或额外 ImageIO provider 支持。不自动转换 SVG/WebP，也不将多张图片合并成一张。

使用 POI 的枚举明确指定图片类型，或者由工厂按文件头识别：

```java
import org.apache.poi.common.usermodel.PictureType;
import java.nio.file.Files;

ImageData deferred = ImageData.fromStream(() -> Files.newInputStream(imagePath)); // 读取时按文件头识别
ImageData declared = ImageData.fromStream(() -> Files.newInputStream(imagePath), PictureType.PNG);
ImageData png = ImageData.of(pngBytes, PictureType.PNG);
ImageData jpeg = ImageData.of(jpegBytes, PictureType.JPEG);
ImageData pngByExtension = ImageData.fromStreamAndExtension(() -> Files.newInputStream(imagePath), "PNG");
ImageData binary = ImageData.of(bytes); // 按文件头识别类型
ImageData snapshot = ImageData.of(inputStream); // 立即读取，不关闭调用方的流

ImageValue single = ImageValue.of(png);
ImageValue multiple = ImageValue.of(png, jpeg);
ImageValue fromList = ImageValue.of(images);
```

`ImageData.fromStream(Callable<? extends InputStream>)` 只保存输入流工厂，构造时不打开或读取来源，实际消费时通过 POI `FileMagic` 按文件头识别图片类型；也可使用带 `PictureType` 的重载明确指定类型。库不从 URL 或文件名自动提取格式。工厂每次调用必须返回新的流，支持同一图片写入多行及重复订阅导出；也可返回调用方适配的 `ReactiveInputStream`，库不绑定该实现或新增依赖。源流的网络超时和响应中断能力由调用方适配器负责。

`fromStreamAndExtension` 接受带点或不带点的扩展名，忽略大小写，并支持 `jpeg` 别名；`fromStreamAndContentType` 按 MIME 类型忽略大小写匹配。只有当前 POI 写出支持的类型才作为声明类型，空值、无法识别的提示以及 `.dat` 对应的 `UNKNOWN` 等不支持类型均改由文件头识别，识别在消费流时执行；直接传入不支持的 `PictureType` 仍会报错。相关实现集中在 `ImageData`；静态差异检查通过，未执行 Java 编译或测试，扩展名别名、类型筛选及来源的识别时机待使用者按下方命令运行验证。

`openStream()` 返回支持 mark/reset、由调用方负责关闭的输入流。来源工厂返回 `null` 时统一转换为空流，写出器跳过当前图片并继续处理后续图片和行，原布局槽位保留。来源工厂或流读取抛出的异常仍沿写出链传播。写出器打开的流由写出器在读取结束或失败时关闭。现有 `of(InputStream)` 仍立即读取且不关闭调用方的流。`byte[]` 入口通过 `ByteArrayInputStream` 适配，构造时不复制传入的数组，导出完成前不要修改数组。图片来源不持有引用计数 `ByteBuf`。

`getPictureType(input)` 使用 `openStream()` 返回的流识别类型，读取文件头后复位，不关闭流；消费者可继续读取完整图片，避免为类型识别额外打开来源。无参 `getPictureType()` 在已声明类型时直接返回枚举，未声明时会另行打开一个流、读取文件头并关闭，需要在允许阻塞的线程调用。类型识别结果不缓存。

`ImageValue` 保存图片列表的快照，`getImages()` 返回不可修改的列表。`getPictureType()` 返回 `PictureType`，只有 POI 写出边界将其转换成内部类型编号。库不处理 URL、Base64 或其他字符串来源，下载、鉴权、解码和来源调度由调用方负责；IMAGE 单元格的非空值必须是 `ImageValue`。

XLS/XLSX 图片读取只基于原有遍历范围内实际存在的单元格，按图片左上角 anchor 匹配该单元格的行列坐标；同一单元格的多图保持 drawing 中的顺序。普通值和图片值统一使用 `PoiCell` 包装实际 POI Cell；图片通过现有四参数构造传入 `ImageValue`，`getType()` 根据该值返回 `IMAGE`，`cell.value()` 返回的 `Optional<Object>` 中保存 `ImageValue`。普通值仍使用原有三参数构造及类型转换，行列数量沿用原来的物理计数语义。读取器不根据图片扩大范围或补建虚拟行、单元格。一个单元格同时有文字和图片时返回包含图片的 `ImageValue`。写出入口仍只支持 XLSX。

对本地 XLSX 文件，使用 `ReaderSpec.readFile(ExcelFile, ...)` 可在扫描时只记录图片对应的媒体条目名和类型。
`PoiExcelReader` 以只读方式打开工作簿。工作簿关闭后，仍可通过 `ImageData.openStream()` 反复获取同一张图片的独立输入流。
`ExcelFile` 在首次打开图片时创建一个共享的 `ZipSecureFile`，不为每一张图片重新扫描 ZIP 目录。
普通 `InputStream` 入口和 XLS 图片仍使用独立于来源的字节快照。

例如，`saveRow` 返回的 Publisher 应包含该行所有异步图片处理。如果还要生成结果文件，也要在同一个资源作用域内完成写出。

```java
Flux
    .usingWhen(
        Mono.fromSupplier(() -> new ExcelFile(path.toFile())),
        file -> ReactorExcel
            .<Map<String, Object>>xlsxReader(HashMap::new)
            .justReadByHeader()
            .wrapper(ReactorExcel.mapWrapper())
            .readFile(file)
            .concatMap(this::saveRow, 1),
        file -> Mono
            .fromRunnable(() -> StreamUtils.safeClose(file))
            .subscribeOn(Schedulers.boundedElastic())
    )
    .subscribeOn(Schedulers.boundedElastic());
```

每个图片流由使用它的代码负责关闭。调用方须保留原文件且不修改内容，直至消费结束、出错或取消。
`ExcelFile.close()` 释放媒体归档，之后无法重新打开图片。源文件仍由调用方管理和删除。

CSV 无法嵌入图片，OutputStream 和 ByteBuf 两条路径遇到 IMAGE 数据单元格均返回 `UnsupportedOperationException`，不会隐式转换为文本。

`ImageLayoutOption` 实现 `CellOption`，负责图片绘制和布局。`PoiExcelWriter.handleWriteOption` 先按原有顺序执行普通选项，再按单元格/列、全局、默认的优先级选择一个图片配置并执行一次，避免全局和列配置重复添加图片。

`ImageLayoutOption` 在 POI 阻塞调度线程中按顺序处理图片，每张图片只打开一次来源流。空流跳过并保留原布局位置，
未指定类型时从同一条流识别文件头并复位。对于 `SXSSFWorkbook` 和 `XSSFWorkbook`，使用底层
`XSSFWorkbook.addPicture(InputStream, int)` 分块写入，再从已写入的媒体条目读取尺寸，无需再次下载图片。
其他 `Workbook` 实现沿用单张图片的字节数组和 `Workbook.addPicture(byte[], int)`。读取失败沿原写出链传播。

POI 适配处仍同步读取图片，导出取消时需等待正在执行的读取返回，再完成该流和工作簿的关闭；输入流工厂不提供强制中断任意来源的能力，网络来源应配置读取超时。

读取时跳过没有内嵌数据的外链图片，继续读取普通单元格及其他内嵌图片。写出时按 sheet 和行号记录图片行所需的最大高度，在每次写入该行的单元格并执行样式后恢复高度下限，支持固定图片与数据行混写及重新访问已有行；只保存行号和高度，不持有历史 `Row` 对象。行高在 SXSSF 刷出前随单元格写入完成，不依赖工作簿结束后的统一回写。

代码入口为 `ImageData`、`ImageValue`、`CellDataType`、`poi/PoiExcelWriter`、`poi/PoiExcelReader`、`poi/options/ImageLayoutOption` 和 `csv/` 下两条写出路径。上层业务地址及文件保存由 `jetlinks-components/io-component` 的 `ImageExcelValueResolver` 适配。SXSSF 的行窗口不会限制工作簿中的图片资源总量；大量原图导出时，应在上游按业务需要准备缩略图。

### XLSX 输出内存

POI 5.5.1 新建的 `XSSFWorkbook` 会在关闭时将包再次写入内部字节数组。即使图片已经存到临时文件，
这一步仍可能耗尽堆内存。调用方启用 `ZipPackage.setUseTempFilePackageParts(true)` 后，
`poi/PoiExcelWriter.createWorkBook()` 会在每次导出时生成不含工作表的空白 XLSX，
从该输入流重新打开 `XSSFWorkbook` 并交给 `SXSSFWorkbook`。这样关闭时无需再把含图片的包写入内存。

流式写入省去写出器为单张图片创建的完整字节数组。图片写入后由 POI 保管，默认存放在堆内存中，
占用随图片总量增长。多图导出建议开启 `ZipPackage.setUseTempFilePackageParts(true)`，让 POI 将新建的
媒体条目存到临时文件，并为临时文件预留磁盘空间。绘图对象和读取缓冲仍占用堆内存。

这个开关作用于整个 JVM，由调用方管理。开启时普通 XLSX 也会多一次空模板读写，关闭时仍直接创建
`SXSSFWorkbook`。行窗口、写出与清理流程保持不变。下游应分块消费或写入文件，避免在内存中收集完整输出。

### 图片验证

图片读写测试使用 `src/test/resources/images/` 中的实际文件：

- `wide.png`（40 × 20）和 `tall.jpg`（10 × 30）：写出单图、多图、布局和读写往返时使用的原始图片。
- `fixed-cells.xlsx`：`Pictures!B2` 包含单图，`Pictures!C3` 包含按 PNG、JPEG 顺序排列的两张图片，所有 3 × 3 单元格都有实际记录。
- `named-sheets.xlsx`：`First`、`Second` 两个 sheet 的 `A2` 各有一张图片，用于按名称读取。

`PoiImageWriterTest.shouldWriteResourceImagesToFileWithTextHeaders` 将资源图片写入 `target/images.xlsx`，再打开文件校验图片原始字节、坐标、比例和单元格边界。该文件在测试结束后保留，可直接打开查看，执行 Maven clean 时清理。`PoiImageReaderTest` 直接读取资源 XLSX，并将多 sheet 导出到临时文件后通过 `readToMap` 校验往返结果；XLS 覆盖使用同一组图片构造实际单元格。

`PoiImageReaderTest.shouldReopenFileImagesAfterScanUntilFileIsClosed` 在扫描结束后依次读取 PNG、JPEG 和同一张 PNG，
比对原始字节，检查关闭归档后不能再打开图片且原文件仍存在。已用 POI 5.2.3 和 5.4.1 独立验证
`fixed-cells.xlsx` 的三个媒体条目均可在工作簿关闭后重读两次，字节与样例一致。

外链图片与普通值、内嵌图片混合读取，以及固定图片与数据行混写、同一行多图片高度取最大值和跨 sheet 行高隔离，已补充到上述两个测试类。相关变更沿用 [PR #20](https://github.com/hs-web/reactor-excel/pull/20)。

其他单测覆盖 `ImageValue` 列表快照、图片类型、字节和输入流、布局选项优先级、文本表头、SXSSF 行窗口、
列宽上限、物理单元格计数、非法字符串、CSV 拒绝图片和异常资源清理。
`ImageTestSupport.readBytes` 通过 `openStream()` 读取并关闭图片流，保留原始字节断言。

调整工作簿创建方式前，`PoiImageReaderTest` 和 `PoiExcelWriterTest` 已在 POI 5.5.1 下通过。
调整后已独立对照普通表格、多工作表、样式、公式、合并单元格、下拉校验和图片输出，模拟失败和取消后未发现残留的 POI 临时文件。
在 POI 5.5.1 下分别开启和关闭临时文件，独立验证了 SXSSF、XSSF 的流式写入和 HSSF 的字节数组写入。
三种工作簿均保留 PNG 和 JPEG 的原始字节、顺序和中间空图的槽位，每个来源流只打开和关闭一次。
开启临时文件后，模拟来源读取中断和图片头损坏，关闭 SXSSF 工作簿后均未发现残留的 POI 临时文件。
当前源码仍需编译并运行 `PoiImageWriterTest`、`PoiExcelWriterTest` 和 `PoiImageReaderTest`。
安装后在下游运行 `ImageExcelValueResolverTest` 验证图片下载取消和结果回写。Excel/WPS 中的显示效果需另行检查。

```bash
zsh -lic 'java21 && cd /Volumes/sn750/code/reactor-excel && mvn install'
```

`PoiImageExportStress` 是单独运行的限堆压测，默认 `mvn test` 不执行。方法保留 `@Disabled`，
手动验证前先移除该注解。在 IDEA 中单独运行该类时设置 VM 选项 `-Xmx160m`。
在仓库根目录也可用下面的命令为测试进程指定堆大小，同时将 Maven 自身的堆上限设为 512 MiB。

```bash
zsh -lic 'java21 && JAVA_TOOL_OPTIONS=-Xmx160m MAVEN_OPTS=-Xmx512m mvn -Dtest=PoiImageExportStress test'
```

压测重复使用一张随机像素 PNG，每行 5 张，共 200 行。文件关闭后，检查输出大小超过测试进程的最大堆，
并逐个读取 ZIP 中的 1,000 个媒体条目，比对原图字节。相同规模的独立实验在 160 MiB 堆下生成约 188 MiB
的 XLSX，所有图片字节一致。仓库中的压测仍待执行。

## 响应式导出

响应式导出由 `ExcelWriter` 统一管理字节编码和上游数据请求：

- CSV 先把单个 `WritableCell` 编码到有界 staging `ByteBuf`：小 cell 聚合到 `bufferSize` 再发送，大 cell 按 demand 零拷贝切分；核心路径不使用可随数据量增长的 `byte[]` 中间缓冲，也不通过竞争锁等待信号。
- XLSX/POI 保留阻塞写出特性，通过有界 OutputStream 桥接限制最终序列化的在途数据；工作簿创建、cell 修改、最终写出和取消清理统一隔离到可配置的阻塞 Scheduler。
- 现有 `Flux<byte[]>` 和 `OutputStream` 入口保持兼容；`Flux<byte[]>` 只在末端执行复制和 `ByteBuf` 释放。

`ByteBuf` 在成功发送给下游后转移所有权；未交付的缓冲区会在取消或错误时由写出器释放。大 cell 使用 retained slice，最后一个 slice 释放前会保留整个父缓冲（最大为 `maxEncodedCellBytes`）；下游应及时释放，不要长期暂存小 slice，否则可能产生明显的内存放大。

CSV 背压以 `WritableCell` 为上游最小单元：下游没有 demand 时不会继续请求 cell，同一时刻最多存在一个尚未满足的源请求。一次下游 demand 可能顺序拉取多个小 cell，直到聚合块达到 `bufferSize` 或数据源结束；staging 与 aggregate 各自有界，不会预取多个 cell。为防止单个异常大 cell 绕过数据集级背压，响应式 CSV 默认限制单个 cell 的编码结果为 16 MiB，可通过 `MaxEncodedCellBytesOption.of(bytes)` 调整。每个发出的 `ByteBuf` 仍不超过调用方配置的 `bufferSize`。

CSV 只为 UTF-8、UTF-16BE/LE 和 UTF-32BE/LE 显式写入 BOM；`UTF-16` 使用字符编码器自身产生的 BOM，GBK 等非 Unicode 字符集不写 BOM。

CSV 响应式路径不会等待竞争锁，也不会自动切换 scheduler；cell 转换和编码在上游发送信号的线程同步执行。因此 `WritableCell.valueAsText()` 必须保持非阻塞；若自定义 cell 转换可能阻塞或需要隔离 Netty event loop，应由调用方在数据源上设置合适的 Reactor 调度边界。

`StreamUtils` 在首次下游 demand 到达后才启动阻塞 writer，最多保留一个待交付分块；request 和 cancel 不会等待 writer 或下游回调。默认使用共享 `boundedElastic`，每个等待慢消费者的活跃 writer 可能长期占用一个 worker，并影响进程内其他阻塞任务。可通过 `BlockingSchedulerOption.of(scheduler)` 为 `ExcelWriter`/POI 注入专用 Scheduler，或直接调用 `StreamUtils.buffer(..., scheduler, ...)`；Scheduler 必须使用可阻塞线程，生命周期由调用方管理，并至少保持到导出流终止。若 `streamConsumer` 返回的异步 Publisher 后续切换到 Reactor non-blocking 线程，过渡期内每个订阅只记录一次携带完整运行时调用栈的警告；该诊断异常只写日志、不会传播。已有 demand 可立即获取时允许继续，没有 demand、即将等待时仍会失败，绝不会 park event loop。显式配置 non-blocking Scheduler 和 POI 阻塞操作继续保持 fail-fast。

POI 必须先构建工作簿才能产生 XLSX 字节，因此首次 byte demand 会启动写入，但后续 byte demand 无法逐项约束 `WritableCell` 数据源。POI 路径通过 prefetch 1 的调度边界限制 cell 在途数量，并通过 SXSSF 的窗口/临时文件控制工作簿内存；需要 byte demand 直接控制源数据请求时应使用原生响应式 CSV 路径。

`ExcelWriter.write(dataStream, options)` 的默认输出块是 64 KiB；`WriterOperator.writeBuffer/writeByteBufs` 为兼容既有行为保留 10 KiB 默认值。两者都可通过带 `bufferSize` 的重载显式指定。

### 压力测试

压力测试不进入默认 `mvn test`，需要显式运行：

```bash
mvn -Dtest=ReactiveExportStress test
```

默认场景包含 256 MiB `StreamUtils` 逻辑输出、10 万行 CSV 慢消费、上游异常、下游取消、32 MiB 异常 cell，以及 `StreamUtils` 和 CSV 的高频 request/cancel 竞态。测试同时断言：

- 阻塞 writer 的生产进度最多领先一个 64 KiB 分块，JVM 已用堆增长不超过 96 MiB。
- CSV 始终最多保留一个未满足的源请求；小 cell 聚合时 staging 与 aggregate 的在途容量不超过两个 256 字节缓冲，并在完成、异常或取消后释放。
- 超过单 cell 编码上限时立即失败并释放内部 `ByteBuf`；两条输出路径的并发 request/cancel 均不死锁、不泄漏。
- 上游错误保持为 `onError`，下游取消会传播到数据源，不能转换为正常完成。
- 压测输出 CSV 分块数和 rows/s，用于确认小 cell 聚合后没有退化为每行一个输出块。

可通过 `reactor.excel.stress.streamMiB`、`reactor.excel.stress.csvRows`、`reactor.excel.stress.oversizedCellMiB`、`reactor.excel.stress.raceIterations`、`reactor.excel.stress.maxHeapGrowthMiB` 和 `reactor.excel.stress.timeoutSeconds` 系统属性调整数据量、内存门限和超时。内存门限用于适配不同 JVM 环境，不影响请求批次、在途字节和资源释放断言。
