package com.meepio.middleware.aegis.id.admin.audit;

/** 管理操作审计状态。 */
public enum AdminAuditStatus {
    /** 操作已受理，尚未调用底层控制面服务。 */
    SUBMITTED,
    /** 底层控制面服务返回成功。 */
    SUCCESS,
    /** 底层控制面服务抛出异常或请求校验失败。 */
    FAILED
}
