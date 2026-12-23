package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_control_operation} 表的 MyBatis 映射对象。
 *
 * <p>控制面操作必须审计。冻结、恢复、关闭等动作不能只依赖日志，
 * 因为事故复盘需要回答操作发生时的 epoch、操作者和影响槽位。</p>
 */
public class ControlOperationEntity {
    /** 控制操作唯一 ID，用于审计追溯。 */
    private String operationId;
    /** 被操作的场景；slotId 为空表示场景级操作。 */
    private String sceneId;
    /** 被操作的槽；场景级操作（如 CLOSE_SCENE）允许为 null。 */
    private Integer slotId;
    /** 操作类型，如 FREEZE、RESUME、CLOSE_SCENE。 */
    private String operationType;
    /** 调用方预期的 epoch；用于复盘 CAS 条件和误操作。 */
    private long expectedEpoch;
    /** 事务内实际读到的 epoch，用于与 expectedEpoch 对比。 */
    private long actualEpoch;
    /** 操作者；当前为 system，接入管理后台后应写入真实用户/工单。 */
    private String operator;
    /** 操作结果，如 SUCCESS / FAILURE。 */
    private String result;
    /** 补充说明，用于记录故障原因、工单号或恢复预案编号。 */
    private String detail;
    /** 审计创建时间。 */
    private Date createdAt;

    public String getOperationId() {
        return operationId;
    }

    public void setOperationId(String operationId) {
        this.operationId = operationId;
    }

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public Integer getSlotId() {
        return slotId;
    }

    public void setSlotId(Integer slotId) {
        this.slotId = slotId;
    }

    public String getOperationType() {
        return operationType;
    }

    public void setOperationType(String operationType) {
        this.operationType = operationType;
    }

    public long getExpectedEpoch() {
        return expectedEpoch;
    }

    public void setExpectedEpoch(long expectedEpoch) {
        this.expectedEpoch = expectedEpoch;
    }

    public long getActualEpoch() {
        return actualEpoch;
    }

    public void setActualEpoch(long actualEpoch) {
        this.actualEpoch = actualEpoch;
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = operator;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getDetail() {
        return detail;
    }

    public void setDetail(String detail) {
        this.detail = detail;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }
}
