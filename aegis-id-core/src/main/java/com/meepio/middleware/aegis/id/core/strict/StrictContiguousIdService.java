package com.meepio.middleware.aegis.id.core.strict;

import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;

/**
 * 严格连号模式的独立服务接口。
 *
 * <p>这条链路不使用 slot 预领、Redis 拆段或 JVM 双缓冲。它的正确性目标是：
 * “业务提交成功的编号必须连续”。因此实现必须与业务事务绑定，编号推进和
 * 业务写入要么一起提交，要么一起回滚。</p>
 *
 * <p>调用方必须显式开启数据库事务。没有事务上下文时，实现必须拒绝发号，
 * 不允许退化为独立提交；否则业务回滚后仍会留下一个永久空洞。</p>
 */
public interface StrictContiguousIdService {
    /**
     * 在当前业务事务内领取下一个严格连续编号。
     *
     * <p>执行流程：</p>
     * <ol>
     *   <li>确认当前线程存在真实数据库事务；</li>
     *   <li>锁定场景契约，确认 mode 是 STRICT_CONTIGUOUS 且场景仍为 ACTIVE；</li>
     *   <li>锁定该场景的独立串行序列行；</li>
     *   <li>将 current_seq 加一并做容量上限检查；</li>
     *   <li>返回按场景布局编码后的 64 位 ID。</li>
     * </ol>
     *
     * <p>如果调用方事务最终回滚，这里的序列推进也必须回滚；这保证失败请求
     * 不会消耗编号，也不会产生永久跳号。</p>
     */
    long nextId(String sceneId);

    /** 查询严格连号场景契约，供控制台或测试确认模式与布局。 */
    Scene getScene(String sceneId);

    /**
     * 查询严格连号独立序列状态。
     *
     * <p>只读操作，用于管理后台展示 currentSeq、maxSeq 和 ACTIVE/CLOSED。
     * 该状态不用于回收号码；观测到异常时应冻结或人工审计。</p>
     */
    StrictSequenceState getSequence(String sceneId);

    /** 关闭严格连号场景，之后禁止继续领取编号。 */
    void closeScene(String sceneId);
}
