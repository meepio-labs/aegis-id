package com.meepio.middleware.aegis.id.redis;


import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.model.RangeGrant;
import com.meepio.middleware.aegis.id.core.model.Segment;
import com.meepio.middleware.aegis.id.core.model.SegmentState;
import com.meepio.middleware.aegis.id.core.segment.InMemoryAtomicSegmentStore;
import com.meepio.middleware.aegis.id.core.segment.InstallSegmentCommand;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 用内存原子存储模拟 Lua 返回协议，便于离线测试 RedisSegmentStore。 */
public final class InMemoryRedisScriptExecutor implements RedisScriptExecutor {
    private final InMemoryAtomicSegmentStore store = new InMemoryAtomicSegmentStore();
    private List<String> lastKeys;
    private List<String> lastArgs;

    @Override
    public List<?> eval(String script, List<String> keys, List<String> args) {
        lastKeys = new ArrayList<String>(keys);
        lastArgs = new ArrayList<String>(args);
        if (RedisScripts.INSTALL.equals(script)) {
            RangeGrant grant = new RangeGrant(args.get(4), args.get(0),
                    Integer.parseInt(args.get(1)), Long.parseLong(args.get(2)),
                    Long.parseLong(args.get(5)), Long.parseLong(args.get(6)),
                    "redis", "redis");
            String oldRange = args.get(8);
            String oldEnd = args.get(9);
            InstallSegmentCommand command;
            if (oldRange.isEmpty() && oldEnd.isEmpty()) {
                command = InstallSegmentCommand.first(grant,
                        Long.parseLong(args.get(3)), Long.parseLong(args.get(7)));
            } else {
                command = InstallSegmentCommand.replace(grant,
                        Long.parseLong(args.get(3)), Long.parseLong(args.get(7)),
                        oldRange, Long.parseLong(oldEnd));
            }
            Segment segment = store.install(command);
            return result(segment, "");
        }
        if (RedisScripts.ALLOCATE.equals(script)) {
            Segment segment = store.allocate(args.get(0), Integer.parseInt(args.get(1)),
                    Long.parseLong(args.get(2)), args.get(3), args.get(4),
                    Integer.parseInt(args.get(5)), args.get(6));
            return result(segment, segment.getAllocId());
        }
        if (RedisScripts.GET_ALLOCATION.equals(script)) {
            String allocKey = keys.get(0);
            String allocId = allocKey.substring(allocKey.lastIndexOf(':') + 1);
            Segment segment = store.get(sceneFromKey(allocKey), slotFromKey(allocKey), allocId);
            if (segment == null) {
                return Arrays.<Object>asList("MISS");
            }
            return result(segment, segment.getAllocId());
        }
        if (RedisScripts.GET_STATE.equals(script)) {
            String stateKey = keys.get(0);
            SegmentState state = store.getState(sceneFromKey(stateKey),
                    slotFromKey(stateKey));
            if (state == null) {
                return Arrays.<Object>asList("MISS");
            }
            return Arrays.<Object>asList("OK", state.getSceneId(),
                    state.getSlotId(), state.getEpoch(), state.getRouteVersion(),
                    state.getRangeId(), state.getStart(), state.getEnd(),
                    state.getCursor());
        }
        throw new AegisIdException("unknown redis script");
    }

    public List<String> getLastKeys() {
        return lastKeys;
    }

    public List<String> getLastArgs() {
        return lastArgs;
    }

    private static List<Object> result(Segment segment, String allocId) {
        return Arrays.<Object>asList("OK", segment.getSceneId(), segment.getSlotId(),
                segment.getEpoch(), segment.getRangeId(), allocId == null ? "" : allocId,
                segment.getStart(), segment.getEnd());
    }

    private static String sceneFromKey(String key) {
        int start = key.indexOf('{') + 1;
        int end = key.indexOf('#');
        return key.substring(start, end);
    }

    private static int slotFromKey(String key) {
        int start = key.indexOf('#') + 1;
        int end = key.indexOf('}');
        return Integer.parseInt(key.substring(start, end));
    }
}
