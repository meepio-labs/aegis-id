package com.meepio.middleware.aegis.id.core.config;

import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;

/**
 * Aegis ID 基础配置。
 *
 * <p>配置只描述装配形态和本地消费参数，不能改变场景创建后的模式契约。
 * 例如 {@code mode} 是默认创建参数，不代表可以把已有场景从
 * {@code UNIQUE_TREND} 切换成 {@code STRICT_CONTIGUOUS}。</p>
 */
public class AegisIdSettings {
    private IdMode mode = IdMode.UNIQUE_TREND;
    private IdLayout layout = IdLayout.V1_SLOT8_SEQ55;
    private long initialLocalSeq = 0L;
    private String ownerApp = "default";
    private AegisIdBackend backend = AegisIdBackend.MEMORY;
    private int allocBatchSize = 100;
    private String consumer = "default";

    public IdMode getMode() {
        return mode;
    }

    public void setMode(IdMode mode) {
        this.mode = mode;
    }

    public IdLayout getLayout() {
        return layout;
    }

    public void setLayout(IdLayout layout) {
        this.layout = layout;
    }

    public long getInitialLocalSeq() {
        return initialLocalSeq;
    }

    public void setInitialLocalSeq(long initialLocalSeq) {
        this.initialLocalSeq = initialLocalSeq;
    }

    public String getOwnerApp() {
        return ownerApp;
    }

    public void setOwnerApp(String ownerApp) {
        this.ownerApp = ownerApp;
    }

    public AegisIdBackend getBackend() {
        return backend;
    }

    public void setBackend(AegisIdBackend backend) {
        this.backend = backend;
    }

    public int getAllocBatchSize() {
        return allocBatchSize;
    }

    public void setAllocBatchSize(int allocBatchSize) {
        this.allocBatchSize = allocBatchSize;
    }

    public String getConsumer() {
        return consumer;
    }

    public void setConsumer(String consumer) {
        this.consumer = consumer;
    }
}
