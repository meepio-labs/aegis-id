package com.meepio.middleware.aegis.id.example;

import com.meepio.middleware.aegis.id.core.AegisIdService;
import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.SlotState;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 本地演示接口。
 *
 * <p>为了减少接入步骤，示例在第一次请求时创建场景和槽。生产环境必须由
 * 管理后台创建场景、选择模式并完成审批，不要由业务请求动态创建。</p>
 */
@RestController
@RequestMapping("/api/id")
public class IdController {

    private final AegisIdService aegisIdService;
    private final Set<String> initializedScenes = ConcurrentHashMap.newKeySet();

    public IdController(AegisIdService aegisIdService) {
        this.aegisIdService = aegisIdService;
    }

    @PostMapping("/scenes/{sceneId}/slots/{slotId}/authorize")
    public String authorize(@PathVariable String sceneId,
                            @PathVariable int slotId,
                            @RequestParam String rangeId,
                            @RequestParam long size) {
        if (initializedScenes.add(sceneId)) {
            aegisIdService.createScene(sceneId,
                    IdMode.UNIQUE_TREND,
                    IdLayout.V1_SLOT8_SEQ55, 0L, "example");
        }
        // 槽创建本身应幂等。示例使用固定 owner 和 rangeId，生产环境必须由
        // 平台服务生成并先持久化 rangeId，再发起 DB 授权。
        if (getSlotStateQuietly(sceneId, slotId) == null) {
            aegisIdService.createSlot(sceneId, slotId, 1L, 1L, "example");
        }
        aegisIdService.authorize(sceneId, slotId, rangeId, size, "example", "example");
        return "authorized";
    }

    @GetMapping("/scenes/{sceneId}/slots/{slotId}/next")
    public long next(@PathVariable String sceneId, @PathVariable int slotId) {
        return aegisIdService.nextId(sceneId, slotId);
    }

    private SlotState getSlotStateQuietly(String sceneId, int slotId) {
        try {
            return aegisIdService.getSlotState(sceneId, slotId);
        } catch (AegisIdException expected) {
            return null;
        }
    }
}
