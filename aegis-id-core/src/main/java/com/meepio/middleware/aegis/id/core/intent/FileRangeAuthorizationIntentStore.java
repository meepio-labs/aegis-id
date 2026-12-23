package com.meepio.middleware.aegis.id.core.intent;

import com.meepio.middleware.aegis.id.core.AegisIdException;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 进程本地文件持久化的 range_id 意图存储。
 *
 * <p>执行流程：</p>
 * <ol>
 *   <li>调用 DB authorize 前保存 REQUESTED；</li>
 *   <li>DB 成功返回后保存 GRANTED；</li>
 *   <li>调用异常时保存 UNCERTAIN；</li>
 *   <li>重启后按 rangeId 读取原意图，用同一 rangeId 查询或重试。</li>
 * </ol>
 *
 * <p>文件按 rangeId 独立保存，写入使用临时文件 + 原子移动。目录必须是实例本地盘，
 * 不能被多个 JVM 共享。</p>
 */
public final class FileRangeAuthorizationIntentStore
        implements RangeAuthorizationIntentStore {
    /** range 意图文件目录；必须是当前 JVM 独占的本地持久化目录。 */
    private final Path directory;

    /** 读缓存；save 成功返回前文件必须已完成原子替换。 */
    private final ConcurrentMap<String, RangeAuthorizationIntent> cache =
            new ConcurrentHashMap<String, RangeAuthorizationIntent>();

    public FileRangeAuthorizationIntentStore(Path directory) {
        if (directory == null) {
            throw new AegisIdException("range intent directory must not be null");
        }
        this.directory = directory;
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new AegisIdException(
                    "cannot create range intent directory: " + directory, e);
        }
    }

    @Override
    public void save(RangeAuthorizationIntent intent) {
        if (intent == null) {
            throw new AegisIdException("range intent must not be null");
        }
        Path target = file(intent.getRangeId());
        Path temp = null;
        try {
            // 第 1 步：先写同目录临时文件，保证 move 尽量停留在同一文件系统。
            temp = Files.createTempFile(directory, "range-", ".tmp",
                    new FileAttribute<?>[0]);
            DataOutputStream output = new DataOutputStream(Files.newOutputStream(temp));
            try {
                // 第 2 步：写固定格式。字段顺序就是文件协议版本的一部分。
                output.writeUTF(intent.getRangeId());
                output.writeUTF(intent.getSceneId());
                output.writeInt(intent.getSlotId());
                output.writeLong(intent.getSize());
                output.writeUTF(intent.getOwner());
                output.writeUTF(intent.getRequestFingerprint());
                output.writeUTF(intent.getStatus().name());
                output.flush();
            } finally {
                output.close();
            }

            // 第 3 步：原子替换目标文件。读端只可能看到旧完整文件或新完整文件。
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException unsupportedAtomicMove) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }

            // 第 4 步：文件成功替换后才允许进入缓存。
            cache.put(intent.getRangeId(), intent);
        } catch (IOException e) {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 保留主错误即可，不掩盖授权意图写入失败。
                }
            }
            throw new AegisIdException("cannot persist range intent: "
                    + intent.getRangeId(), e);
        }
    }

    @Override
    public RangeAuthorizationIntent load(String rangeId) {
        if (rangeId == null || rangeId.trim().isEmpty()) {
            return null;
        }
        RangeAuthorizationIntent cached = cache.get(rangeId);
        if (cached != null) {
            return cached;
        }
        Path path = file(rangeId);
        if (!Files.exists(path)) {
            return null;
        }
        try {
            RangeAuthorizationIntent intent = read(path);
            cache.put(rangeId, intent);
            return intent;
        } catch (IOException e) {
            throw new AegisIdException("cannot load range intent: " + rangeId, e);
        }
    }

    /** 启动时扫描目录并预加载 range 意图。 */
    public int preload() {
        int count = 0;
        try {
            DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.range");
            try {
                for (Path path : files) {
                    RangeAuthorizationIntent intent = read(path);
                    cache.put(intent.getRangeId(), intent);
                    count++;
                }
            } finally {
                files.close();
            }
        } catch (IOException e) {
            throw new AegisIdException("cannot scan range intent directory: "
                    + directory, e);
        }
        return count;
    }

    @Override
    public Collection<RangeAuthorizationIntent> loadAll() {
        preload();
        return Collections.unmodifiableList(
                new ArrayList<RangeAuthorizationIntent>(cache.values()));
    }

    private RangeAuthorizationIntent read(Path path) throws IOException {
        DataInputStream input = new DataInputStream(Files.newInputStream(path));
        try {
            String rangeId = input.readUTF();
            String sceneId = input.readUTF();
            int slotId = input.readInt();
            long size = input.readLong();
            String owner = input.readUTF();
            String requestFingerprint = input.readUTF();
            String status = input.readUTF();
            if (input.read() >= 0) {
                throw new EOFException("unexpected trailing bytes in range intent file");
            }
            return new RangeAuthorizationIntent(rangeId, sceneId, slotId, size,
                    owner, requestFingerprint,
                    RangeAuthorizationIntentStatus.valueOf(status));
        } finally {
            input.close();
        }
    }

    private Path file(String rangeId) {
        return directory.resolve(fileName(rangeId));
    }

    private static String fileName(String rangeId) {
        if (rangeId == null || rangeId.trim().isEmpty()) {
            throw new AegisIdException("rangeId must not be empty");
        }
        StringBuilder result = new StringBuilder();
        for (byte value : rangeId.getBytes(StandardCharsets.UTF_8)) {
            result.append(String.format("%02x", value & 0xff));
        }
        return result.append(".range").toString();
    }
}
