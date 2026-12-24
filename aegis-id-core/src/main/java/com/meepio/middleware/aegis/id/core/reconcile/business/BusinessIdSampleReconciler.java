package com.meepio.middleware.aegis.id.core.reconcile.business;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.AllocObservation;
import com.meepio.middleware.aegis.id.core.model.AllocStatus;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.RangeGrantStatus;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SlotState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationIssue;
import com.meepio.middleware.aegis.id.core.reconcile.ReconciliationSeverity;
import com.meepio.middleware.aegis.id.core.strict.StrictContiguousIdService;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 业务 ID 采样对账器。
 *
 * <p>该组件解决一个具体问题：业务表中实际出现的 ID，是否能被平台侧的
 * 授权 / 拆段 / 严格序列状态解释。它不证明业务表一定没有重号，只能证明
 * “本次采样范围内”是否存在可解释性问题。</p>
 *
 * <p>核心执行流程：</p>
 * <pre>
 * 1. 校验请求与采样源
 * 2. 读取场景契约，按模式分流
 * 3. UNIQUE_TREND:
 *    a. 解码 slot / sequence
 *    b. 校验 slot、初始序列、authorizedEnd
 *    c. 校验 range 授权覆盖与状态
 *    d. 校验 alloc 观测覆盖
 * 4. STRICT_CONTIGUOUS:
 *    a. 解码 slot=0 / sequence
 *    b. 校验初始序列与 currentSeq
 * 5. 统一检测重复 ID、场景错配、采样源越界
 * 6. 输出结构化 report，不修改任何状态
 * </pre>
 */
public final class BusinessIdSampleReconciler {
    /** 发号服务，提供场景契约、槽、range 与 alloc 观测的只读数据。 */
    private final AegisIdService service;

    /** 业务样本采集器，由宿主接入业务库或旁路数据源。 */
    private final BusinessIdSampleReader reader;

    /**
     * 严格连号服务。
     *
     * <p>可为 null：UNIQUE_TREND 场景不依赖它；STRICT_CONTIGUOUS 场景
     * 缺失时必须拒绝对账，不能返回假健康报告。</p>
     */
    private final StrictContiguousIdService strictContiguousIdService;

    public BusinessIdSampleReconciler(AegisIdService service,
                                      BusinessIdSampleReader reader,
                                      StrictContiguousIdService strictContiguousIdService) {
        if (service == null) {
            throw new IllegalArgumentException("service must not be null");
        }
        if (reader == null) {
            throw new IllegalArgumentException("reader must not be null");
        }
        this.service = service;
        this.reader = reader;
        this.strictContiguousIdService = strictContiguousIdService;
    }

    /**
     * 对账一个场景的业务 ID 样本。
     *
     * <p>方法保持只读。发现 CRITICAL 不会自动冻结或提升 epoch，调用方
     * 必须根据 Runbook 决定后续动作。</p>
     */
    public BusinessIdSampleReport reconcile(String sceneId, int sampleLimit) {
        validateSceneId(sceneId);
        validateSampleLimit(sampleLimit);

        String sourceName = reader.sourceName();
        if (sourceName == null || sourceName.trim().isEmpty()) {
            throw new AegisIdException("business sample source name must not be blank");
        }

        List<BusinessIdSample> samples = reader.readSamples(sceneId, sampleLimit);
        if (samples == null) {
            throw new AegisIdException("business sample reader returned null");
        }
        if (samples.size() > sampleLimit) {
            throw new AegisIdException("business sample reader returned more than limit");
        }

        Scene scene = service.getScene(sceneId);
        if (scene == null) {
            throw new AegisIdException("scene not found: " + sceneId);
        }
        if (scene.getMode() != IdMode.UNIQUE_TREND
                && scene.getMode() != IdMode.STRICT_CONTIGUOUS) {
            throw new AegisIdException("unsupported scene mode: "
                    + scene.getMode());
        }
        if (scene.getMode() == IdMode.STRICT_CONTIGUOUS
                && strictContiguousIdService == null) {
            throw new AegisIdException(
                    "STRICT_CONTIGUOUS business reconciliation requires "
                    + "StrictContiguousIdService");
        }

        List<ReconciliationIssue> issues = new ArrayList<ReconciliationIssue>();
        Set<Long> seenIds = new HashSet<Long>();
        Map<String, BusinessIdSample> seenBusinessKeys =
                new HashMap<String, BusinessIdSample>();

        for (BusinessIdSample sample : samples) {
            collectCommonIssues(sample, sceneId, seenIds, seenBusinessKeys, issues);
            if (sample == null) {
                continue;
            }
            if (sample.getId() < 0L) {
                issues.add(issue("BUSINESS_ID_NEGATIVE",
                        ReconciliationSeverity.CRITICAL,
                        "business id is negative",
                        "non-negative id",
                        describe(sample)));
                continue;
            }

            IdLayout layout = scene.getLayout();
            int slotId = layout.decodeSlot(sample.getId());
            long sequence = layout.decodeSequence(sample.getId());

            if (scene.getMode() == IdMode.UNIQUE_TREND) {
                reconcileUniqueTrendSample(sample, scene, slotId, sequence, issues);
            } else if (scene.getMode() == IdMode.STRICT_CONTIGUOUS) {
                reconcileStrictSample(sample, scene, slotId, sequence, issues);
            }
        }

        if (samples.isEmpty()) {
            issues.add(issue("BUSINESS_SAMPLE_EMPTY",
                    ReconciliationSeverity.INFO,
                    "business sample reader returned no samples",
                    "at least one sample or explicit empty source",
                    "source=" + sourceName + ", sceneId=" + sceneId));
        }

        return new BusinessIdSampleReport(
                UUID.randomUUID().toString(),
                sceneId,
                scene.getMode(),
                sourceName,
                samples.size(),
                System.currentTimeMillis(),
                issues);
    }

    /**
     * 通用问题收集：场景错配、重复 ID、重复业务键。
     *
     * <p>即使样本后续还有更严重差异，这些基础问题也要独立输出，方便判断
     * 是业务表异常、采集配置错误，还是平台协议被破坏。</p>
     */
    private void collectCommonIssues(BusinessIdSample sample, String sceneId,
                                     Set<Long> seenIds,
                                     Map<String, BusinessIdSample> seenBusinessKeys,
                                     List<ReconciliationIssue> issues) {
        if (sample == null) {
            issues.add(issue("BUSINESS_SAMPLE_NULL",
                    ReconciliationSeverity.CRITICAL,
                    "business sample reader returned a null row",
                    "non-null sample",
                    "null"));
            return;
        }
        if (sample.getSceneId() == null
                || !sample.getSceneId().equals(sceneId)) {
            issues.add(issue("BUSINESS_SAMPLE_SCENE_MISMATCH",
                    ReconciliationSeverity.CRITICAL,
                    "business sample belongs to another scene",
                    "sceneId=" + sceneId,
                    describe(sample)));
        }
        if (sample.getBusinessKey() == null
                || sample.getBusinessKey().trim().isEmpty()) {
            issues.add(issue("BUSINESS_SAMPLE_BUSINESS_KEY_BLANK",
                    ReconciliationSeverity.WARN,
                    "business sample has no business key",
                    "non-blank businessKey",
                    describe(sample)));
        } else {
            BusinessIdSample previous = seenBusinessKeys.put(
                    sample.getBusinessKey(), sample);
            if (previous != null) {
                issues.add(issue("BUSINESS_SAMPLE_BUSINESS_KEY_DUPLICATED",
                        ReconciliationSeverity.WARN,
                        "business sample source returned duplicated business key",
                        "unique businessKey",
                        describe(sample)));
            }
        }
        if (!seenIds.add(sample.getId())) {
            issues.add(issue("BUSINESS_DUPLICATE_ID",
                    ReconciliationSeverity.CRITICAL,
                    "duplicated business id in sampled rows",
                    "unique id",
                    describe(sample)));
        }
    }

    /**
     * UNIQUE_TREND 样本校验。
     *
     * <p>校验链路是“slot 存在 → sequence 在场景起点和权威前沿内 →
     * range 授权可解释 → alloc 观测可解释”。任何一步失败都输出结构化 issue。</p>
     */
    private void reconcileUniqueTrendSample(BusinessIdSample sample, Scene scene,
                                            int slotId, long sequence,
                                            List<ReconciliationIssue> issues) {
        SlotState slot = findSlot(scene.getSceneId(), slotId);
        if (slot == null) {
            issues.add(issue("BUSINESS_SLOT_UNKNOWN",
                    ReconciliationSeverity.CRITICAL,
                    "business id points to an unknown slot",
                    "slot created by platform",
                    describe(sample) + ", decodedSlot=" + slotId));
            return;
        }
        if (sequence < scene.getInitialLocalSeq()) {
            issues.add(issue("BUSINESS_SEQUENCE_BELOW_INITIAL",
                    ReconciliationSeverity.CRITICAL,
                    "business sequence is below scene initialLocalSeq",
                    "initialLocalSeq=" + scene.getInitialLocalSeq(),
                    describe(sample) + ", decodedSequence=" + sequence));
        }
        if (sequence >= slot.getAuthorizedEnd()) {
            issues.add(issue("BUSINESS_SEQUENCE_EXCEEDS_AUTHORIZED_END",
                    ReconciliationSeverity.CRITICAL,
                    "business sequence exceeds slot authorized_end",
                    "authorizedEnd=" + slot.getAuthorizedEnd(),
                    describe(sample) + ", decodedSequence=" + sequence));
        }

        reconcileRangeCoverage(sample, scene.getSceneId(), slotId, sequence, issues);
        reconcileAllocCoverage(sample, scene.getSceneId(), slotId, sequence, issues);
    }

    /** 校验业务序列是否被一个大区间授权覆盖，且该区间不是废弃/未授权状态。 */
    private void reconcileRangeCoverage(BusinessIdSample sample, String sceneId,
                                        int slotId, long sequence,
                                        List<ReconciliationIssue> issues) {
        List<RangeGrant> grants = safeRangeGrants(sceneId);
        List<RangeGrant> covering = new ArrayList<RangeGrant>();
        for (RangeGrant grant : grants) {
            if (grant.getSlotId() == slotId
                    && grant.getStart() <= sequence
                    && sequence < grant.getEnd()) {
                covering.add(grant);
            }
        }
        if (covering.isEmpty()) {
            issues.add(issue("BUSINESS_SEQUENCE_OUTSIDE_RANGE_GRANT",
                    ReconciliationSeverity.CRITICAL,
                    "business sequence is not covered by any range grant",
                    "covered by range grant",
                    describe(sample) + ", decodedSequence=" + sequence));
            return;
        }
        if (covering.size() > 1) {
            issues.add(issue("BUSINESS_RANGE_OVERLAP",
                    ReconciliationSeverity.CRITICAL,
                    "business sequence is covered by multiple range grants",
                    "single covering range",
                    describe(sample) + ", coveringRanges=" + covering.size()));
        }
        boolean activeCovering = false;
        for (RangeGrant grant : covering) {
            if (grant.getStatus() == RangeGrantStatus.ABANDONED
                    || grant.getStatus() == RangeGrantStatus.REQUESTED
                    || grant.getStatus() == RangeGrantStatus.UNCERTAIN) {
                issues.add(issue("BUSINESS_RANGE_STATUS_INVALID",
                        ReconciliationSeverity.CRITICAL,
                        "business sequence points to a non-active range",
                        "GRANTED / INSTALLED / CONSUMING / CLOSED",
                        describe(sample) + ", rangeId=" + grant.getRangeId()
                                + ", status=" + grant.getStatus()));
            } else {
                activeCovering = true;
            }
        }
        if (!activeCovering) {
            issues.add(issue("BUSINESS_RANGE_NO_ACTIVE_COVER",
                    ReconciliationSeverity.CRITICAL,
                    "business sequence has no active range coverage",
                    "active range grant",
                    describe(sample)));
        }
    }

    /**
     * 校验业务序列是否有对应的 alloc 观测。
     *
     * <p>没有任何观测是 CRITICAL；只有 UNCERTAIN 观测是 WARN，
     * 因为该批领取可能处于恢复窗口，需要人工确认。</p>
     */
    private void reconcileAllocCoverage(BusinessIdSample sample, String sceneId,
                                        int slotId, long sequence,
                                        List<ReconciliationIssue> issues) {
        List<AllocObservation> observations = safeAllocObservations(sceneId);
        boolean confirmed = false;
        boolean uncertain = false;
        for (AllocObservation observation : observations) {
            if (observation.getSlotId() == slotId
                    && observation.getStart() <= sequence
                    && sequence < observation.getEnd()) {
                if (observation.getStatus() == AllocStatus.UNCERTAIN) {
                    uncertain = true;
                } else {
                    confirmed = true;
                }
            }
        }
        if (!confirmed && !uncertain) {
            issues.add(issue("BUSINESS_ID_MISSING_ALLOC_OBSERVATION",
                    ReconciliationSeverity.CRITICAL,
                    "business id cannot be explained by any alloc observation",
                    "covered by OBSERVED or CLOSED alloc",
                    describe(sample)));
        } else if (!confirmed) {
            issues.add(issue("BUSINESS_ALLOC_STATUS_UNCERTAIN",
                    ReconciliationSeverity.WARN,
                    "business id is only covered by an UNCERTAIN alloc",
                    "OBSERVED or CLOSED alloc",
                    describe(sample)));
        }
    }

    /**
     * STRICT_CONTIGUOUS 样本校验。
     *
     * <p>严格连号链路固定使用 slot=0，且 currentSeq 表示“下一个待发编号”，
     * 因此业务样本必须满足 sequence < currentSeq。</p>
     */
    private void reconcileStrictSample(BusinessIdSample sample, Scene scene,
                                       int slotId, long sequence,
                                       List<ReconciliationIssue> issues) {
        if (slotId != 0) {
            issues.add(issue("BUSINESS_STRICT_SLOT_NOT_ZERO",
                    ReconciliationSeverity.CRITICAL,
                    "strict contiguous business id must use slot 0",
                    "slot=0",
                    describe(sample) + ", decodedSlot=" + slotId));
        }
        if (sequence < scene.getInitialLocalSeq()) {
            issues.add(issue("BUSINESS_STRICT_SEQUENCE_BELOW_INITIAL",
                    ReconciliationSeverity.CRITICAL,
                    "strict sequence is below scene initialLocalSeq",
                    "initialLocalSeq=" + scene.getInitialLocalSeq(),
                    describe(sample) + ", decodedSequence=" + sequence));
        }

        StrictSequenceState state = strictContiguousIdService.getSequence(
                scene.getSceneId());
        if (sequence >= state.getCurrentSeq()) {
            issues.add(issue("BUSINESS_STRICT_SEQUENCE_EXCEEDS_CURRENT",
                    ReconciliationSeverity.CRITICAL,
                    "strict sequence is not below currentSeq",
                    "currentSeq=" + state.getCurrentSeq(),
                    describe(sample) + ", decodedSequence=" + sequence));
        }
    }

    private SlotState findSlot(String sceneId, int slotId) {
        List<SlotState> slots = service.listSlots(sceneId);
        if (slots == null) {
            return null;
        }
        for (SlotState slot : slots) {
            if (slot.getSlotId() == slotId) {
                return slot;
            }
        }
        return null;
    }

    private List<RangeGrant> safeRangeGrants(String sceneId) {
        List<RangeGrant> grants = service.listRangeGrants(sceneId);
        return grants == null ? new ArrayList<RangeGrant>() : grants;
    }

    private List<AllocObservation> safeAllocObservations(String sceneId) {
        List<AllocObservation> observations = service.listAllocObservations(sceneId);
        return observations == null
                ? new ArrayList<AllocObservation>() : observations;
    }

    private static void validateSceneId(String sceneId) {
        if (sceneId == null || sceneId.trim().isEmpty()) {
            throw new IllegalArgumentException("sceneId must not be blank");
        }
    }

    private static void validateSampleLimit(int sampleLimit) {
        if (sampleLimit <= 0 || sampleLimit > 10000) {
            throw new IllegalArgumentException(
                    "sampleLimit must be between 1 and 10000");
        }
    }

    private static ReconciliationIssue issue(String code,
                                             ReconciliationSeverity severity,
                                             String message,
                                             String expected,
                                             String observed) {
        return new ReconciliationIssue(code, severity, message, expected, observed);
    }

    private static String describe(BusinessIdSample sample) {
        if (sample == null) {
            return "sample=null";
        }
        return "sceneId=" + sample.getSceneId()
                + ", businessKey=" + sample.getBusinessKey()
                + ", id=" + sample.getId()
                + ", observedAtMillis=" + sample.getObservedAtMillis();
    }
}
