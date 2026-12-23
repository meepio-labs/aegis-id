package com.meepio.middleware.aegis.id.core.layout;

import com.meepio.middleware.aegis.id.core.AegisIdException;

/**
 * 冻结后的 ID 位宽布局。
 *
 * <p>布局属于场景契约，不能通过配置热修改。V1 明确使用：</p>
 *
 * <pre>
 * 63       62........55       54.....................0
 * 0        slotId (8 bit)     localSeq (55 bit)
 * </pre>
 *
 * <p>最高位固定为 0，slotId 0～255 全部有效，编码结果始终为非负 Java long。
 * 如果未来需要把 epoch 编码进 ID，必须定义新的布局并重新分配 slot / sequence
 * 位数，不能在 V1 上叠加字段。</p>
 */
public enum IdLayout {
    /** 1 bit 符号位固定 0，8 bit slotId，55 bit localSeq。 */
    V1_SLOT8_SEQ55(8, 55);

    private final int slotBits;
    private final int sequenceBits;

    IdLayout(int slotBits, int sequenceBits) {
        this.slotBits = slotBits;
        this.sequenceBits = sequenceBits;
    }

    /** slotId 占用的位数，不含符号位。 */
    public int slotBits() {
        return slotBits;
    }

    /** localSeq 占用的位数。 */
    public int sequenceBits() {
        return sequenceBits;
    }

    /** 最大合法 slotId。V1 为 255。 */
    public int maxSlotId() {
        return (1 << slotBits) - 1;
    }

    /** 最大合法序列值。V1 为 2^55 - 1。 */
    public long maxSequence() {
        return (1L << sequenceBits) - 1L;
    }

    /**
     * 编码最终 ID。
     *
     * <p>这里必须先校验 slot 与 sequence 范围，再执行位运算。尤其不能把
     * 8 位 slot 左移 56 后仍假设结果为正，那是另一个不同布局。</p>
     */
    public long encode(int slotId, long sequence) {
        if (slotId < 0 || slotId > maxSlotId()) {
            throw new AegisIdException("slotId out of range: " + slotId);
        }
        if (sequence < 0L || sequence > maxSequence()) {
            throw new AegisIdException("sequence out of range: " + sequence);
        }
        return ((long) slotId << sequenceBits) | sequence;
    }

    /** 从非负 ID 中解析 slotId。 */
    public int decodeSlot(long id) {
        if (id < 0L) {
            throw new AegisIdException("id must be positive: " + id);
        }
        return (int) (id >>> sequenceBits);
    }

    /** 从非负 ID 中解析槽内序列。 */
    public long decodeSequence(long id) {
        if (id < 0L) {
            throw new AegisIdException("id must be positive: " + id);
        }
        return id & maxSequence();
    }
}
