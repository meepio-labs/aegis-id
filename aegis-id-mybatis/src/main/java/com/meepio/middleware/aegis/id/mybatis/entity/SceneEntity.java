package com.meepio.middleware.aegis.id.mybatis.entity;

import java.util.Date;

/**
 * {@code id_scene} 表的 MyBatis 映射对象。
 *
 * <p>该对象只表达数据库行结构，不承载业务不变量；对外仍由核心域的
 * {@code Scene} 表示场景契约。所有枚举在 authority 层显式转换成字符串，
 * 避免 MyBatis EnumTypeHandler 的存储策略被隐式依赖。</p>
 */
public class SceneEntity {
    /** 场景唯一 ID，也是业务接入时的命名空间。 */
    private String sceneId;
    /** 发号模式：UNIQUE_TREND 或 STRICT_CONTIGUOUS；场景创建后冻结。 */
    private String mode;
    /** ID 规则版本；V1 为 1 bit 符号 + 8 bit slotId + 55 bit localSeq。 */
    private String idLayoutVersion;
    /** 初始排他边界；表示 [0,initialLocalSeq) 已预占，新授权从这里继续。 */
    private long initialLocalSeq;
    /** 场景状态：ACTIVE / CLOSED 等。 */
    private String sceneStatus;
    /** 接入应用/负责人，用于治理和审计。 */
    private String ownerApp;
    /** 场景创建时间。 */
    private Date createdAt;
    /** 场景状态最后更新时间。 */
    private Date updatedAt;

    public String getSceneId() {
        return sceneId;
    }

    public void setSceneId(String sceneId) {
        this.sceneId = sceneId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getIdLayoutVersion() {
        return idLayoutVersion;
    }

    public void setIdLayoutVersion(String idLayoutVersion) {
        this.idLayoutVersion = idLayoutVersion;
    }

    public long getInitialLocalSeq() {
        return initialLocalSeq;
    }

    public void setInitialLocalSeq(long initialLocalSeq) {
        this.initialLocalSeq = initialLocalSeq;
    }

    public String getSceneStatus() {
        return sceneStatus;
    }

    public void setSceneStatus(String sceneStatus) {
        this.sceneStatus = sceneStatus;
    }

    public String getOwnerApp() {
        return ownerApp;
    }

    public void setOwnerApp(String ownerApp) {
        this.ownerApp = ownerApp;
    }

    public Date getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }

    public Date getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }
}
