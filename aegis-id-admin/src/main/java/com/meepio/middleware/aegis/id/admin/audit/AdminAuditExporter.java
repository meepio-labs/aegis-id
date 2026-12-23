package com.meepio.middleware.aegis.id.admin.audit;

import com.meepio.middleware.aegis.id.admin.api.AuditExportRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * 管理审计导出器。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>从 {@link AdminAuditRecorder} 读取最近 limit 条审计；</li>
 *   <li>在内存中按 scene / slot / operationType / operator / status /
 *       时间窗口过滤；</li>
 *   <li>按固定列顺序生成 UTF-8 CSV；</li>
 *   <li>返回 CSV 与行数，导出动作本身由控制器写入审计。</li>
 * </ol>
 *
 * <p>当前实现刻意保持同步、无文件落盘。这样导出行为不引入新的后台任务、
 * 临时目录权限或任务状态机；如果后续需要异步导出，应在这个类外层扩展，
 * 不能把文件系统副作用藏进导出器。</p>
 */
public final class AdminAuditExporter {

    /** 审计读取入口，可以是内存实现，也可以是 MyBatis 持久化实现。 */
    private final AdminAuditRecorder recorder;

    public AdminAuditExporter(AdminAuditRecorder recorder) {
        if (recorder == null) {
            throw new IllegalArgumentException("recorder must not be null");
        }
        this.recorder = recorder;
    }

    /**
     * 导出符合条件的审计记录。
     *
     * @param request 已通过控制器校验的导出请求
     * @return CSV 文本和实际行数
     */
    public AdminAuditExportResult export(AuditExportRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }

        List<AdminAuditRecord> candidates = recorder.list(request.getLimit());
        List<AdminAuditRecord> matched = new ArrayList<AdminAuditRecord>();
        for (AdminAuditRecord record : candidates) {
            if (matches(record, request)) {
                matched.add(record);
            }
        }
        return new AdminAuditExportResult(toCsv(matched), matched.size());
    }

    /**
     * 判断一条审计是否满足导出条件。
     *
     * <p>所有条件都是 AND 语义。null 或空串表示该维度不过滤，避免把
 * “未填写”误当成空值匹配。</p>
     */
    private static boolean matches(AdminAuditRecord record,
            AuditExportRequest request) {
        if (request.getSceneId() != null
                && !request.getSceneId().equals(record.getSceneId())) {
            return false;
        }
        if (request.getSlotId() != null
                && !request.getSlotId().equals(record.getSlotId())) {
            return false;
        }
        if (request.getOperationType() != null
                && !request.getOperationType().equals(record.getOperationType())) {
            return false;
        }
        if (request.getOperator() != null
                && !request.getOperator().equals(record.getOperator())) {
            return false;
        }
        if (request.getStatus() != null
                && request.getStatus() != record.getStatus()) {
            return false;
        }
        if (request.getFromTimestampMillis() != null
                && record.getTimestampMillis() < request.getFromTimestampMillis()) {
            return false;
        }
        if (request.getToTimestampMillis() != null
                && record.getTimestampMillis() > request.getToTimestampMillis()) {
            return false;
        }
        return true;
    }

    /**
     * 生成 CSV。
     *
     * <p>固定列顺序，避免调用方根据列名做二次解析时受字段顺序影响。
     * 所有单元格都经过 {@link #escape(String)}，保证逗号、引号和换行
     * 不会破坏 CSV 结构。</p>
     */
    private static String toCsv(List<AdminAuditRecord> records) {
        StringBuilder builder = new StringBuilder();
        builder.append("operationId,operationType,sceneId,slotId,operator,")
                .append("principalSource,status,timestampMillis,reason,message\n");
        for (AdminAuditRecord record : records) {
            builder.append(escape(record.getOperationId())).append(',')
                    .append(escape(record.getOperationType())).append(',')
                    .append(escape(record.getSceneId())).append(',')
                    .append(record.getSlotId() == null ? "" : record.getSlotId().toString())
                    .append(',')
                    .append(escape(record.getOperator())).append(',')
                    .append(escape(record.getPrincipalSource())).append(',')
                    .append(escape(record.getStatus() == null
                            ? null : record.getStatus().name())).append(',')
                    .append(record.getTimestampMillis()).append(',')
                    .append(escape(record.getReason())).append(',')
                    .append(escape(record.getMessage())).append('\n');
        }
        return builder.toString();
    }

    /**
     * CSV 单元格转义。
     *
     * <p>null 输出为空单元格；包含逗号、引号或换行时，按 RFC 4180
     * 用双引号包裹并把内部引号翻倍。</p>
     */
    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!needQuote) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }
}
