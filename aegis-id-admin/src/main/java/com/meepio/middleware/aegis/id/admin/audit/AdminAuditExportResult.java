package com.meepio.middleware.aegis.id.admin.audit;

/**
 * 管理审计导出结果。
 *
 * <p>除了 CSV 内容外，还单独携带行数，便于控制器在审计里记录
 * “导出了多少条”，而不需要解析 CSV 或重复扫描审计存储。</p>
 */
public final class AdminAuditExportResult {

    /** UTF-8 CSV 文本，首行为固定表头。 */
    private final String csv;

    /** 实际导出的审计行数，不含表头。 */
    private final int rowCount;

    public AdminAuditExportResult(String csv, int rowCount) {
        this.csv = csv;
        this.rowCount = rowCount;
    }

    public String getCsv() {
        return csv;
    }

    public int getRowCount() {
        return rowCount;
    }
}
