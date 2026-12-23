package com.meepio.middleware.aegis.id.core.model;

import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;

/**
 * 发号场景，也就是业务接入的基本单位。
 *
 * <p>sceneId、mode、layout 和 initialLocalSeq 组成不可变契约。
 * 模式和布局不允许创建后修改；确需新语义时必须新建场景，不能复用旧号码空间。</p>
 */
public final class Scene {
    private final String sceneId;
    private final IdMode mode;
    private final IdLayout layout;
    private final long initialLocalSeq;
    private final String ownerApp;
    private final SceneStatus status;

    public Scene(String sceneId, IdMode mode, IdLayout layout, long initialLocalSeq, String ownerApp) {
        this(sceneId, mode, layout, initialLocalSeq, ownerApp, SceneStatus.ACTIVE);
    }

    public Scene(String sceneId, IdMode mode, IdLayout layout, long initialLocalSeq,
                 String ownerApp, SceneStatus status) {
        this.sceneId = sceneId;
        this.mode = mode;
        this.layout = layout;
        this.initialLocalSeq = initialLocalSeq;
        this.ownerApp = ownerApp;
        this.status = status;
    }

    public String getSceneId() {
        return sceneId;
    }

    public IdMode getMode() {
        return mode;
    }

    public IdLayout getLayout() {
        return layout;
    }

    public long getInitialLocalSeq() {
        return initialLocalSeq;
    }

    public String getOwnerApp() {
        return ownerApp;
    }

    public SceneStatus getStatus() {
        return status;
    }
}
