package com.meepio.middleware.aegis.id.admin.approval;

/**
 * 内置管理审批单状态。
 *
 * <p>状态含义如下：</p>
 * <ul>
 *   <li>{@link #PENDING}：申请已提交，等待具备审批权限的第二个主体处理；</li>
 *   <li>{@link #APPROVED}：审批已通过，但尚未被高危操作消费；</li>
 *   <li>{@link #REJECTED}：审批拒绝，终态，不能用于执行；</li>
 *   <li>{@link #CANCELED}：发起人撤销，终态，不能用于执行；</li>
 *   <li>{@link #CONSUMED}：已被一次高危操作原子消费，终态，不能复用。</li>
 * </ul>
 *
 * <p>审批单是控制面证据链，不是执行凭证本身。即使审批已通过，底层高危动作
 * 仍会执行权限校验和条件更新；审批通过不会绕过任何权威层 CAS。</p>
 */
public enum AdminApprovalStatus {
    /** 待审批。只有该状态可以被审批、拒绝或撤销。 */
    PENDING,

    /** 已审批。只有该状态可以被一次性消费。 */
    APPROVED,

    /** 已拒绝，终态。 */
    REJECTED,

    /** 发起人已撤销，终态。 */
    CANCELED,

    /** 已被高危操作消费，终态。审批单只能绑定一次执行。 */
    CONSUMED
}
