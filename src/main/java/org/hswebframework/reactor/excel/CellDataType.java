package org.hswebframework.reactor.excel;

public enum CellDataType {

    STRING,
    DATE_TIME,
    NUMBER,
    BOOLEAN,
    FORMULA,
    AUTO,
    /**
     * An {@link ImageValue}, containing the cell's images.
     * XLS/XLSX readers return the same value type. CSV writers reject this type.
     */
    IMAGE;
}
