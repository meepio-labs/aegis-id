package com.meepio.middleware.aegis.id.admin.boot;

import com.meepio.middleware.aegis.id.admin.security.AdminRole;
import com.meepio.middleware.aegis.id.admin.incident.AdminIncidentSeverity;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Aegis ID 管理后台配置。
 *
 * <p>管理后台默认关闭。只有显式开启且配置非空 Token 时，控制面 HTTP API
 * 才会被装配。这是最小安全基线，生产环境应接入统一 SSO / RBAC，并把
 * Token 方案视为本地开发或内网应急通道。</p>
 */
@ConfigurationProperties(prefix = "aegis.id.admin")
public class AdminConsoleProperties {

    /**
     * 是否启用管理后台。
     *
     * <p>默认 false。管理 API 能修改场景和槽状态，不能跟随业务 SDK 默认开启。</p>
     */
    private boolean enabled = false;

    /**
     * 管理访问 Token。
     *
     * <p>启用管理后台时必须配置。请求必须通过 {@code X-Aegis-Admin-Token}
     * 请求头携带完全一致的值。配置为空白时自动装配直接失败，避免出现
     * “API 已暴露但没有鉴权”的窗口。</p>
     */
    private String token;

    /**
     * 内存审计记录容量。
     *
     * <p>仅影响默认 InMemoryAdminAuditRecorder。到达容量后移除最老记录。
     * 生产平台应提供数据库审计实现，此配置只用于本地开发和最小可用验证。</p>
     */
    private int auditCapacity = 500;

    /**
     * 内存审批记录容量。
     *
     * <p>仅影响默认 InMemoryAdminApprovalStore。到达容量后提交新的审批单
     * 会被拒绝，而不是静默丢弃历史证据。生产环境应提供 MyBatis 或公司
     * 审批平台实现，该配置只用于本地开发与最小可用验证。</p>
     */
    private int approvalCapacity = 1000;

    /**
     * 内存对账报告容量。
     *
     * <p>仅影响默认 InMemoryReconciliationReportStore。生产应提供数据库
     * 或审计平台实现，此配置只用于本地开发和最小控制面验证。</p>
     */
    private int reconciliationCapacity = 1000;

    /**
     * 内存业务 ID 抽样对账报告容量。
     *
     * <p>仅影响默认 InMemoryBusinessIdSampleReportStore。容量满时淘汰最旧
     * 报告，保证本地演示进程不会无限占用内存；生产环境存在 MyBatis
     * 基础设施时会自动使用 DB 持久化实现，不受该值限制。</p>
     */
    private int businessReconciliationCapacity = 1000;

    /** 定时对账 CRITICAL 自动止血配置。 */
    private AutoFreeze autoFreeze = new AutoFreeze();

    /** 平台事件中心配置。 */
    private Incident incident = new Incident();

    /** 槽入口隔离与 DB_ONLY 切换编排配置。 */
    private SlotFailover slotFailover = new SlotFailover();

    /** DB_ONLY 槽恢复编排配置。 */
    private SlotRecovery slotRecovery = new SlotRecovery();

    /** 生产观测报表配置。 */
    private Observation observation = new Observation();

    /** 观测告警外发通道配置。 */
    private AlertNotification alertNotification = new AlertNotification();

    /** 报表异步导出与留存配置。 */
    private ReportExport reportExport = new ReportExport();

    /** 管理后台 Web UI 配置。 */
    private Ui ui = new Ui();

    /** 管理后台安全配置。 */
    private Security security = new Security();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public int getAuditCapacity() {
        return auditCapacity;
    }

    public void setAuditCapacity(int auditCapacity) {
        this.auditCapacity = auditCapacity;
    }

    public int getApprovalCapacity() {
        return approvalCapacity;
    }

    public void setApprovalCapacity(int approvalCapacity) {
        this.approvalCapacity = approvalCapacity;
    }

    public int getReconciliationCapacity() {
        return reconciliationCapacity;
    }

    public void setReconciliationCapacity(int reconciliationCapacity) {
        this.reconciliationCapacity = reconciliationCapacity;
    }

    public int getBusinessReconciliationCapacity() {
        return businessReconciliationCapacity;
    }

    public void setBusinessReconciliationCapacity(
            int businessReconciliationCapacity) {
        this.businessReconciliationCapacity = businessReconciliationCapacity;
    }

    public AutoFreeze getAutoFreeze() {
        return autoFreeze;
    }

    public Incident getIncident() {
        return incident;
    }

    public SlotFailover getSlotFailover() {
        return slotFailover;
    }

    public SlotRecovery getSlotRecovery() {
        return slotRecovery;
    }

    public Observation getObservation() {
        return observation;
    }

    public AlertNotification getAlertNotification() {
        return alertNotification;
    }

    public ReportExport getReportExport() {
        return reportExport;
    }

    public void setReportExport(ReportExport reportExport) {
        this.reportExport = reportExport == null
                ? new ReportExport() : reportExport;
    }

    public void setObservation(Observation observation) {
        this.observation = observation == null
                ? new Observation() : observation;
    }

    public Ui getUi() {
        return ui;
    }

    public void setUi(Ui ui) {
        this.ui = ui == null ? new Ui() : ui;
    }

    public void setSlotRecovery(SlotRecovery slotRecovery) {
        this.slotRecovery = slotRecovery == null
                ? new SlotRecovery() : slotRecovery;
    }

    public void setSlotFailover(SlotFailover slotFailover) {
        this.slotFailover = slotFailover == null
                ? new SlotFailover() : slotFailover;
    }

    public void setIncident(Incident incident) {
        this.incident = incident == null ? new Incident() : incident;
    }

    public void setAutoFreeze(AutoFreeze autoFreeze) {
        this.autoFreeze = autoFreeze == null ? new AutoFreeze() : autoFreeze;
    }

    public Security getSecurity() {
        return security;
    }

    public void setSecurity(Security security) {
        this.security = security == null ? new Security() : security;
    }

    /**
     * 管理后台 Web UI 配置。
     *
     * <p>Web UI 是控制台入口，不参与发号正确性。默认开启可以降低本地
     * 验证和应急排障成本；生产环境如需只保留 API，可显式设置
     * {@code aegis.id.admin.ui.enabled=false}。</p>
     */
    public static class Ui {

        /**
         * 是否启用内置单页控制台。
         *
         * <p>该开关只控制 {@code /console} 页面入口。所有管理 API 仍然
         * 由 {@code aegis.id.admin.enabled} 与安全管理器共同控制；关闭
         * UI 不会关闭 API，也不会改变任何权限边界。</p>
         */
        private boolean enabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    /**
     * 校验启用状态下的最小安全要求。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>只有 enabled=true 才继续校验；关闭状态允许 token 为空；</li>
     *   <li>token 必须非空白；</li>
     *   <li>审计与审批容量必须为正数，避免自动装配后立即无法记录操作
     *       或提交审批单。</li>
     * </ol>
     */
    public void validateForEnabled() {
        if (!enabled) {
            return;
        }
        if (auditCapacity <= 0) {
            throw new IllegalStateException(
                    "aegis.id.admin.audit-capacity must be positive");
        }
        if (reconciliationCapacity <= 0) {
            throw new IllegalStateException(
                    "aegis.id.admin.reconciliation-capacity must be positive");
        }
        if (businessReconciliationCapacity <= 0) {
            throw new IllegalStateException(
                    "aegis.id.admin.business-reconciliation-capacity must be positive");
        }
        if (approvalCapacity <= 0) {
            throw new IllegalStateException(
                    "aegis.id.admin.approval-capacity must be positive");
        }
        incident.validateForEnabled();
        slotFailover.validateForEnabled(enabled);
        slotRecovery.validateForEnabled();
        observation.validateForEnabled();
        alertNotification.validateForEnabled();
        reportExport.validateForEnabled();
        security.validateForEnabled(this);
    }

    /**
     * 管理后台安全配置。
     *
     * <p>TOKEN 模式是默认兼容模式：继续使用静态 Token，并把该 Token 映射为
     * 一个本地主体。EXTERNAL 模式表示凭据解析和权限判断完全交给宿主应用
     * 提供的 {@code AdminSecurityManager}，通常用于接入公司 SSO / RBAC。</p>
     */
    public static class Security {

        /**
         * 安全实现模式：TOKEN / EXTERNAL。
         *
         * <p>TOKEN 是本地默认；EXTERNAL 不创建静态 Token 安全管理器，
         * 必须由宿主应用提供 AdminSecurityManager Bean。</p>
         */
        private String mode = "TOKEN";

        /**
         * TOKEN 模式下的可信账号 ID。
         *
         * <p>该值写入审计 operator，不能再信任请求体中的 operator 字段。</p>
         */
        private String operatorId = "local-admin";

        /** TOKEN 模式下的展示名。 */
        private String operatorName = "Local Admin";

        /** TOKEN 模式下的默认角色；默认 ADMIN 以兼容旧版本能力。 */
        private AdminRole role = AdminRole.ADMIN;

        /** 身份来源标记，写入审计，便于区分本地 Token 和 SSO。 */
        private String sourceType = "LOCAL_TOKEN";

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public String getOperatorId() {
            return operatorId;
        }

        public void setOperatorId(String operatorId) {
            this.operatorId = operatorId;
        }

        public String getOperatorName() {
            return operatorName;
        }

        public void setOperatorName(String operatorName) {
            this.operatorName = operatorName;
        }

        public AdminRole getRole() {
            return role;
        }

        public void setRole(AdminRole role) {
            this.role = role;
        }

        public String getSourceType() {
            return sourceType;
        }

        public void setSourceType(String sourceType) {
            this.sourceType = sourceType;
        }

        /**
         * 校验安全配置。
         *
         * <p>TOKEN 模式仍必须提供非空 Token，避免默认开放管理面；
         * EXTERNAL 模式允许 Token 为空，但自动装配稍后必须找到一个
         * 自定义 AdminSecurityManager，否则启动失败。</p>
         */
        private void validateForEnabled(AdminConsoleProperties parent) {
            if (mode == null || mode.trim().isEmpty()) {
                throw new IllegalStateException(
                        "aegis.id.admin.security.mode must not be blank");
            }
            String normalized = mode.trim().toUpperCase();
            if (!"TOKEN".equals(normalized) && !"EXTERNAL".equals(normalized)) {
                throw new IllegalStateException(
                        "aegis.id.admin.security.mode must be TOKEN or EXTERNAL");
            }
            if ("TOKEN".equals(normalized)) {
                if (parent.token == null || parent.token.trim().isEmpty()) {
                    throw new IllegalStateException(
                            "aegis.id.admin.token must not be blank in TOKEN mode");
                }
                if (role == null) {
                    throw new IllegalStateException(
                            "aegis.id.admin.security.role must not be null in TOKEN mode");
                }
                if (operatorId == null || operatorId.trim().isEmpty()) {
                    throw new IllegalStateException(
                            "aegis.id.admin.security.operator-id must not be blank in TOKEN mode");
                }
            }
        }
    }

    /**
     * CRITICAL 对账自动冻结配置。
     *
     * <p>默认开启是产品语义的一部分：UNIQUE_TREND 模式采用“不重号优先，
     * 不确定区间宁可永久跳号”的 SLA。CRITICAL 表示怀疑状态回退或区间重叠，
     * 自动冻结比等待人工响应更能控制重复影响。恢复和 DB_ONLY 提升仍必须
     * 人工审批，因此这里的自动化不会扩大到高危恢复动作。</p>
     */
    public static class AutoFreeze {

        /**
         * 是否启用自动冻结。
         *
         * <p>设为 false 只适合演练环境或明确要求所有动作人工确认的特殊接入。
         * 生产关闭该开关时，必须确保外部告警能在 CRITICAL 出现后立即叫醒
         * on-call，否则会扩大重复发号窗口。</p>
         */
        private boolean enabled = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }

    /**
     * 平台事件中心配置。
     *
     * <p>事件中心默认开启，因为 CRITICAL 对账必须留下 P0 证据；关闭后
     * 仅适合测试环境或已接入外部事件平台的特殊部署。容量只影响内存
     * 存储，MyBatis 持久化实现不受该值限制。</p>
     */
    public static class Incident {

        /**
         * 是否启用 CRITICAL 事件创建。
         *
         * <p>生产环境不建议关闭。关闭后 P0 差异仍会触发自动冻结和告警，
         * 但事件列表没有可追踪的处理状态与恢复建议。</p>
         */
        private boolean enabled = true;

        /** 内存事件存储容量；容量满时拒绝新事件，而不是淘汰历史证据。 */
        private int capacity = 1000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        private void validateForEnabled() {
            if (enabled && capacity <= 0) {
                throw new IllegalStateException(
                        "aegis.id.admin.incident.capacity must be positive");
            }
        }
    }

    /**
     * 槽故障切换编排配置。
     *
     * <p>该能力默认关闭，因为旧入口隔离必须接入真实基础设施适配器。
     * manual-isolation-enabled 只用于内网演练或人工应急，不能在生产
     * 默认开启；生产应提供自定义 SlotEntryIsolationManager Bean。</p>
     */
    public static class SlotFailover {

        /**
         * 是否启用故障切换编排 API。
         *
         * <p>启用后仍要求容器中存在 SlotEntryIsolationManager；
         * 没有适配器时不会装配控制器。</p>
         */
        private boolean enabled = false;

        /** 内存会话容量；生产应使用 MyBatis 存储。 */
        private int capacity = 500;

        /**
         * 是否允许人工隔离适配器。
         *
         * <p>该适配器不执行物理隔离，只登记操作员证据。生产环境应提供
         * 真实适配器，该开关只用于演练或已有平台无法自动化的场景。</p>
         */
        private boolean manualIsolationEnabled = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public boolean isManualIsolationEnabled() {
            return manualIsolationEnabled;
        }

        public void setManualIsolationEnabled(
                boolean manualIsolationEnabled) {
            this.manualIsolationEnabled = manualIsolationEnabled;
        }

        /**
         * 校验配置一致性。
         *
         * <p>启用编排时容量必须为正；人工隔离开关不能在编排关闭时单独
         * 开启，避免产生“已配置但能力不存在”的误判。</p>
         */
        private void validateForEnabled(boolean adminEnabled) {
            if (enabled && capacity <= 0) {
                throw new IllegalStateException(
                        "aegis.id.admin.slot-failover.capacity must be positive");
            }
            if (!enabled && manualIsolationEnabled) {
                throw new IllegalStateException(
                        "aegis.id.admin.slot-failover.manual-isolation-enabled "
                                + "requires slot-failover.enabled=true");
            }
            if (!adminEnabled && (enabled || manualIsolationEnabled)) {
                // 管理后台整体关闭时允许保留预配置，但相关 Bean 不会创建。
                // 这里不抛错，便于宿主在环境配置中提前声明未来能力。
            }
        }
    }

    /**
     * DB_ONLY 槽恢复编排配置。
     *
     * <p>该能力默认关闭。恢复前必须证明新 Redis bucket 可用并隔离旧入口；
     * manual-readiness-enabled 只登记人工证据，不执行真实探测，生产应
     * 提供 RedisRecoveryReadinessManager Bean。</p>
     */
    public static class SlotRecovery {

        /**
         * 是否启用 DB_ONLY 恢复编排 API。
         *
         * <p>启用后仍要求容器中存在 Redis 就绪适配器和入口隔离适配器；
         * 缺少任一适配器时不会装配服务与控制器。</p>
         */
        private boolean enabled = false;

        /** 内存会话容量；生产必须使用 MyBatis 存储。 */
        private int capacity = 500;

        /**
         * 是否允许人工 Redis 就绪适配器。
         *
         * <p>该适配器不连接 Redis，只登记操作员证据，仅用于本地演练或
         * 明确的人工应急流程，不能在生产默认开启。</p>
         */
        private boolean manualReadinessEnabled = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public boolean isManualReadinessEnabled() {
            return manualReadinessEnabled;
        }

        public void setManualReadinessEnabled(
                boolean manualReadinessEnabled) {
            this.manualReadinessEnabled = manualReadinessEnabled;
        }

        /** 校验容量和人工适配器开关的一致性。 */
        private void validateForEnabled() {
            if (enabled && capacity <= 0) {
                throw new IllegalStateException(
                        "aegis.id.admin.slot-recovery.capacity must be positive");
            }
            if (!enabled && manualReadinessEnabled) {
                throw new IllegalStateException(
                        "aegis.id.admin.slot-recovery.manual-readiness-enabled "
                                + "requires slot-recovery.enabled=true");
            }
        }
    }

    /**
     * 生产观测报表配置。
     *
     * <p>报表是只读聚合能力，不改变任何发号状态。这里的阈值只用于把
     * 观测值分级为 WARNING / CRITICAL，不能作为自动恢复或自动切换的依据；
     * 所有恢复动作仍必须走故障编排、审批和审计。</p>
     */
    public static class Observation {

        /** 是否启用周期快照和告警评估任务；默认 true。 */
        private boolean monitorEnabled = true;

        /** 快照与告警评估周期，单位毫秒，默认 60 秒。 */
        private long monitorIntervalMillis = 60000L;

        /** 每次生成观测报表读取的历史条数上限。 */
        private int historyLimit = 1000;

        /** 内存快照容量；容量满时拒绝写入，不静默淘汰历史。 */
        private int snapshotCapacity = 10000;

        /** 同一告警规则的指纹去重窗口，单位毫秒，默认 5 分钟。 */
        private long alertDedupWindowMillis = 300000L;

        /** DB_ONLY 恢复耗时超过该阈值时产生 P2 告警，单位毫秒。 */
        private long recoverySlowAfterMillis = 900000L;

        /**
         * 是否对观测数据源缺失创建 P2 事件。
         *
         * <p>默认 false，因为本地演示或灰度环境经常没有完整历史。生产
         * 环境建议开启，并确认存储依赖的监控不会把部署窗口误报为故障。</p>
         */
        private boolean alertOnDataSourceMissing = false;

        /**
         * 槽位对账停滞告警阈值，单位毫秒。
         *
         * <p>超过该时间没有成功对账记录时，报表输出 STALE。该值必须大于
         * 0，建议按定时对账周期的 2～3 倍设置，避免一次调度延迟就产生
         * 噪音；CLOSED 场景不参与该检查。</p>
         */
        private long stallWarningAfterMillis = 300000L;

        /**
         * 槽内序列容量 WARNING 阈值，百分比。
         *
         * <p>容量口径是“预占即消耗”：maxSequence + 1 为总量，
         * max(initialLocalSeq, currentSeq, authorizedEnd) 为已消耗量。
         * 未实际发出的已授权尾部也会占用容量，避免报表低估耗尽风险。</p>
         */
        private int capacityWarnPercent = 70;

        /**
         * 槽内序列容量 CRITICAL 阈值，百分比。
         *
         * <p>达到该阈值属于容量事件，应立即规划新 epoch / 新 ID 规则。
         * 平台永不回绕 localSeq；序列超过容量时报表强制 CRITICAL。</p>
         */
        private int capacityCriticalPercent = 90;

        public boolean isMonitorEnabled() {
            return monitorEnabled;
        }

        public void setMonitorEnabled(boolean monitorEnabled) {
            this.monitorEnabled = monitorEnabled;
        }

        public long getMonitorIntervalMillis() {
            return monitorIntervalMillis;
        }

        public void setMonitorIntervalMillis(long monitorIntervalMillis) {
            this.monitorIntervalMillis = monitorIntervalMillis;
        }

        public int getHistoryLimit() {
            return historyLimit;
        }

        public void setHistoryLimit(int historyLimit) {
            this.historyLimit = historyLimit;
        }

        public int getSnapshotCapacity() {
            return snapshotCapacity;
        }

        public void setSnapshotCapacity(int snapshotCapacity) {
            this.snapshotCapacity = snapshotCapacity;
        }

        public long getAlertDedupWindowMillis() {
            return alertDedupWindowMillis;
        }

        public void setAlertDedupWindowMillis(long alertDedupWindowMillis) {
            this.alertDedupWindowMillis = alertDedupWindowMillis;
        }

        public long getRecoverySlowAfterMillis() {
            return recoverySlowAfterMillis;
        }

        public void setRecoverySlowAfterMillis(long recoverySlowAfterMillis) {
            this.recoverySlowAfterMillis = recoverySlowAfterMillis;
        }

        public boolean isAlertOnDataSourceMissing() {
            return alertOnDataSourceMissing;
        }

        public void setAlertOnDataSourceMissing(boolean alertOnDataSourceMissing) {
            this.alertOnDataSourceMissing = alertOnDataSourceMissing;
        }

        public long getStallWarningAfterMillis() {
            return stallWarningAfterMillis;
        }

        public void setStallWarningAfterMillis(long stallWarningAfterMillis) {
            this.stallWarningAfterMillis = stallWarningAfterMillis;
        }

        public int getCapacityWarnPercent() {
            return capacityWarnPercent;
        }

        public void setCapacityWarnPercent(int capacityWarnPercent) {
            this.capacityWarnPercent = capacityWarnPercent;
        }

        public int getCapacityCriticalPercent() {
            return capacityCriticalPercent;
        }

        public void setCapacityCriticalPercent(
                int capacityCriticalPercent) {
            this.capacityCriticalPercent = capacityCriticalPercent;
        }

        /**
         * 校验报表阈值。
         *
         * <p>停滞阈值必须为正；容量阈值必须满足
         * 0 < warning < critical <= 100。阈值错误会让值班误判风险等级，
         * 因此在启用管理后台时直接启动失败。</p>
         */
        public void validate() {
            if (monitorIntervalMillis <= 0L) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation.monitor-interval-millis "
                                + "must be positive");
            }
            if (historyLimit <= 0 || historyLimit > 1000) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation.history-limit "
                                + "must be between 1 and 1000");
            }
            if (snapshotCapacity <= 0) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation.snapshot-capacity "
                                + "must be positive");
            }
            if (alertDedupWindowMillis <= 0L) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation.alert-dedup-window-millis "
                                + "must be positive");
            }
            if (recoverySlowAfterMillis <= 0L) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation.recovery-slow-after-millis "
                                + "must be positive");
            }
            if (stallWarningAfterMillis <= 0L) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation.stall-warning-after-millis "
                                + "must be positive");
            }
            if (capacityWarnPercent <= 0
                    || capacityCriticalPercent > 100
                    || capacityWarnPercent >= capacityCriticalPercent) {
                throw new IllegalStateException(
                        "aegis.id.admin.observation capacity thresholds must "
                                + "satisfy 0 < warn < critical <= 100");
            }
        }

        private void validateForEnabled() {
            validate();
        }
    }

    /**
     * 观测告警外发通道配置。
     *
     * <p>通知通道是“事件落库之后的旁路能力”：事件必须先进入事件中心，
     * 再由值班或后续自动化按通道外发。外发失败只记录在每个通道的结果
     * 中，不改变事件状态，也不触发任何恢复动作。</p>
     */
    public static class AlertNotification {

        /**
         * 是否启用观测告警通知服务。
         *
         * <p>默认 false。通知会向外部系统发送场景、槽、事件摘要等生产
         * 信息，必须显式配置目标后才开启。</p>
         */
        private boolean enabled = false;

        /** HTTP 连接超时，单位毫秒；默认 3 秒。 */
        private int connectTimeoutMillis = 3000;

        /** HTTP 响应超时，单位毫秒；默认 5 秒。 */
        private int readTimeoutMillis = 5000;

        /**
         * Webhook / 企业 IM 通道列表。
         *
         * <p>列表保留配置顺序。每个事件会依次尝试所有启用且满足级别
         * 阈值的通道，单通道失败不阻断后续通道。</p>
         */
        private List<Channel> channels = new ArrayList<Channel>();

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getConnectTimeoutMillis() {
            return connectTimeoutMillis;
        }

        public void setConnectTimeoutMillis(int connectTimeoutMillis) {
            this.connectTimeoutMillis = connectTimeoutMillis;
        }

        public int getReadTimeoutMillis() {
            return readTimeoutMillis;
        }

        public void setReadTimeoutMillis(int readTimeoutMillis) {
            this.readTimeoutMillis = readTimeoutMillis;
        }

        public List<Channel> getChannels() {
            return channels;
        }

        public void setChannels(List<Channel> channels) {
            this.channels = channels;
        }

        /**
         * 校验通知配置。
         *
         * <p>执行流程：</p>
         * <ol>
         *   <li>全局关闭时不校验，允许宿主保留未来配置；</li>
         *   <li>开启时超时必须为正，避免通知线程被外部系统长期占用；</li>
         *   <li>通道 ID 必须唯一，否则结果无法解释；</li>
         *   <li>每个通道 URL 必须是 HTTP / HTTPS，禁止 file 等协议；</li>
         *   <li>安全头和值必须成对配置，不能只配置一半；</li>
         *   <li>至少存在一个启用通道，避免“服务已开启但永远无人收到”。</li>
         * </ol>
         */
        private void validateForEnabled() {
            if (!enabled) {
                return;
            }
            if (connectTimeoutMillis <= 0) {
                throw new IllegalStateException(
                        "aegis.id.admin.alert-notification.connect-timeout-millis "
                                + "must be positive");
            }
            if (readTimeoutMillis <= 0) {
                throw new IllegalStateException(
                        "aegis.id.admin.alert-notification.read-timeout-millis "
                                + "must be positive");
            }
            Set<String> ids = new HashSet<String>();
            boolean hasEnabledChannel = false;
            for (int i = 0; i < channels.size(); i++) {
                Channel channel = channels.get(i);
                if (channel == null) {
                    throw new IllegalStateException(
                            "aegis.id.admin.alert-notification.channels["
                                    + i + "] must not be null");
                }
                String id = channel.getId();
                if (id == null || id.trim().isEmpty()) {
                    throw new IllegalStateException(
                            "aegis.id.admin.alert-notification.channels["
                                    + i + "].id must not be blank");
                }
                if (!ids.add(id)) {
                    throw new IllegalStateException(
                            "aegis.id.admin.alert-notification channel id "
                                    + "must be unique: " + id);
                }
                if (channel.getUrl() == null || !isHttpUrl(channel.getUrl())) {
                    throw new IllegalStateException(
                            "aegis.id.admin.alert-notification.channels[" + i
                                    + "].url must be an HTTP or HTTPS URL");
                }
                if (channel.getSecretHeader() == null
                        || channel.getSecretHeader().trim().isEmpty()) {
                    if (channel.getSecretValue() != null
                            && !channel.getSecretValue().trim().isEmpty()) {
                        throw new IllegalStateException(
                                "aegis.id.admin.alert-notification.channels["
                                        + i + "].secret-value requires "
                                        + "secret-header");
                    }
                } else if (channel.getSecretValue() == null
                        || channel.getSecretValue().trim().isEmpty()) {
                    throw new IllegalStateException(
                            "aegis.id.admin.alert-notification.channels["
                                    + i + "].secret-header requires "
                                    + "secret-value");
                }
                if (channel.getMinimumSeverity() == null) {
                    throw new IllegalStateException(
                            "aegis.id.admin.alert-notification.channels["
                                    + i + "].minimum-severity must not be null");
                }
                hasEnabledChannel = hasEnabledChannel || channel.isEnabled();
            }
            if (!hasEnabledChannel) {
                throw new IllegalStateException(
                        "aegis.id.admin.alert-notification requires at least "
                                + "one enabled channel");
            }
        }

        private static boolean isHttpUrl(String url) {
            try {
                URI uri = URI.create(url.trim());
                String scheme = uri.getScheme();
                return "http".equalsIgnoreCase(scheme)
                        || "https".equalsIgnoreCase(scheme);
            } catch (RuntimeException ex) {
                return false;
            }
        }

        /**
         * 单个 Webhook 通道配置。
         *
         * <p>minimum-severity 是“该通道至少要收到的事件级别”。P0 最严重，
         * 因此 P0 通道只收 P0；P2 是默认值，P0/P1/P2 都会外发。</p>
         */
        public static class Channel {

            /** 通道标识，必须在通知配置内唯一，用于结果追踪和排障。 */
            private String id;

            /** Webhook 接收地址，仅允许 HTTP / HTTPS。 */
            private String url;

            /** 自定义安全请求头名称；可与 secret-value 成对配置。 */
            private String secretHeader;

            /** 自定义安全请求头值；生产建议由密钥系统注入，不要写死在代码。 */
            private String secretValue;

            /** 是否启用该通道；保留配置但不发送时设为 false。 */
            private boolean enabled = true;

            /** 该通道接收的事件级别下限；默认 P2 表示所有级别都发送。 */
            private AdminIncidentSeverity minimumSeverity =
                    AdminIncidentSeverity.P2;

            public String getId() {
                return id;
            }

            public void setId(String id) {
                this.id = id;
            }

            public String getUrl() {
                return url;
            }

            public void setUrl(String url) {
                this.url = url;
            }

            public String getSecretHeader() {
                return secretHeader;
            }

            public void setSecretHeader(String secretHeader) {
                this.secretHeader = secretHeader;
            }

            public String getSecretValue() {
                return secretValue;
            }

            public void setSecretValue(String secretValue) {
                this.secretValue = secretValue;
            }

            public boolean isEnabled() {
                return enabled;
            }

            public void setEnabled(boolean enabled) {
                this.enabled = enabled;
            }

            public AdminIncidentSeverity getMinimumSeverity() {
                return minimumSeverity;
            }

            public void setMinimumSeverity(
                    AdminIncidentSeverity minimumSeverity) {
                this.minimumSeverity = minimumSeverity;
            }
        }
    }

    /**
     * 报表异步导出与长周期留存配置。
     *
     * <p>导出任务属于审计证据，默认开启 API，但内容不能无限保留。留存
     * 清理只删除超过保留期的 SUCCESS / FAILED 终态任务；PENDING 和
     * RUNNING 不清理，避免把正在执行或状态不确定的任务删成不可解释。</p>
     */
    public static class ReportExport {

        /**
         * 是否启用报表导出 API 和留存清理。
         *
         * <p>默认 true。关闭后不能下载历史导出内容，也不再创建新的导出
         * 任务；已有 DB 数据不会被自动删除。</p>
         */
        private boolean enabled = true;

        /** 内存导出任务容量；容量满时拒绝新任务，不淘汰历史证据。 */
        private int capacity = 1000;

        /**
         * 终态任务保留期，单位毫秒。
         *
         * <p>默认 90 天。超过该时间后，SUCCESS 内容和 FAILED 元数据会被
         * 清理；需要满足更长合规要求的环境应显式调大该值。</p>
         */
        private long retentionMillis = 90L * 24L * 60L * 60L * 1000L;

        /** 留存清理周期，单位毫秒。清理任务使用单线程，失败不影响导出线程。 */
        private long cleanupIntervalMillis = 3600000L;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public long getRetentionMillis() {
            return retentionMillis;
        }

        public void setRetentionMillis(long retentionMillis) {
            this.retentionMillis = retentionMillis;
        }

        public long getCleanupIntervalMillis() {
            return cleanupIntervalMillis;
        }

        public void setCleanupIntervalMillis(long cleanupIntervalMillis) {
            this.cleanupIntervalMillis = cleanupIntervalMillis;
        }

        /** 校验容量、留存期和清理周期，避免启动后清理任务立即异常。 */
        private void validateForEnabled() {
            if (enabled) {
                if (capacity <= 0) {
                    throw new IllegalStateException(
                            "aegis.id.admin.report-export.capacity "
                                    + "must be positive");
                }
                if (retentionMillis <= 0L) {
                    throw new IllegalStateException(
                            "aegis.id.admin.report-export.retention-millis "
                                    + "must be positive");
                }
                if (cleanupIntervalMillis <= 0L) {
                    throw new IllegalStateException(
                            "aegis.id.admin.report-export.cleanup-interval-millis "
                                    + "must be positive");
                }
            }
        }
    }
}
