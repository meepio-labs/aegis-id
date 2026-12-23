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
 * 进程本地文件持久化的 alloc_id 意图存储。
 *
 * <p>用于满足“请求 Redis 前先落盘”的恢复协议。文件按 alloc_id 独立保存，
 * 写入采用临时文件 + 原子移动（不支持原子移动时降级为 replace）。</p>
 */
public final class FileAllocationIntentStore implements AllocationIntentStore {
    /**
     * 意图文件目录。
     *
     * <p>生产环境必须指向实例本地持久盘，而不是共享网络盘。多个实例共享
     * 同一目录会导致 alloc_id 意图互相覆盖或误读。</p>
     */
    private final Path directory;

    /**
     * 本地内存缓存。
     *
     * <p>缓存只用于减少读取，不作为正确性依据；save 成功返回前，
     * 文件必须已经完成移动。</p>
     */
    private final ConcurrentMap<String, AllocationIntent> cache =
            new ConcurrentHashMap<String, AllocationIntent>();

    public FileAllocationIntentStore(Path directory) {
        if (directory == null) {
            throw new AegisIdException("intent directory must not be null");
        }
        this.directory = directory;
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new AegisIdException("cannot create intent directory: " + directory, e);
        }
    }

    @Override
    public void save(AllocationIntent intent) {
        if (intent == null) {
            throw new AegisIdException("intent must not be null");
        }
        // 目标文件名由 alloc_id 的 UTF-8 字节逐字节十六进制化得到，
        // 避免 allocId 中出现路径分隔符、通配符或操作系统非法字符。
        Path target = file(intent.getAllocId());
        Path temp = null;
        try {
            // 第 1 步：先写同目录临时文件。同目录是为了 move 只做元数据操作。
            temp = Files.createTempFile(directory, "intent-", ".tmp",
                    new FileAttribute<?>[0]);
            DataOutputStream output = new DataOutputStream(Files.newOutputStream(temp));
            try {
                // 第 2 步：按固定顺序写二进制字段，读取端必须保持完全一致。
                // 这些字段是重启后恢复原 alloc_id 请求的完整身份。
                output.writeUTF(intent.getAllocId());
                output.writeUTF(intent.getSceneId());
                output.writeInt(intent.getSlotId());
                output.writeLong(intent.getEpoch());
                output.writeUTF(intent.getRangeId());
                output.writeInt(intent.getSize());
                output.writeUTF(intent.getConsumer());
                output.writeUTF(intent.getStatus().name());
                output.flush();
            } finally {
                output.close();
            }
            try {
                // 第 3 步：优先原子移动。观察者要么看到旧文件，要么看到完整新文件。
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException unsupportedAtomicMove) {
                // 文件系统不支持原子 move 时才降级 replace；生产本地盘应避免该路径。
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            // 第 4 步：文件持久化成功后才更新内存缓存。
            cache.put(intent.getAllocId(), intent);
        } catch (IOException e) {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 临时文件清理失败不影响主错误。
                }
            }
            throw new AegisIdException("cannot persist allocation intent: "
                    + intent.getAllocId(), e);
        }
    }

    @Override
    public AllocationIntent load(String allocId) {
        if (allocId == null || allocId.trim().isEmpty()) {
            return null;
        }
        // 先查缓存，减少启动恢复和重复请求时的磁盘读取。
        AllocationIntent cached = cache.get(allocId);
        if (cached != null) {
            return cached;
        }
        Path file = file(allocId);
        if (!Files.exists(file)) {
            // 没有意图文件时，不能证明该请求曾发起，调用方必须失败，
            // 不能换一个新 alloc_id 继续猜。
            return null;
        }
        try {
            AllocationIntent intent = read(file);
            cache.put(allocId, intent);
            return intent;
        } catch (IOException e) {
            throw new AegisIdException("cannot load allocation intent: " + allocId, e);
        }
    }

    /** 启动时预加载所有意图到本地缓存，返回加载数量。 */
    public int preload() {
        int count = 0;
        try {
            // 启动恢复流程：扫描所有 .intent 文件，逐个反序列化并放入缓存。
            // 任何损坏文件都会抛异常，阻止服务带着不完整意图继续发号。
            DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.intent");
            try {
                for (Path file : files) {
                    AllocationIntent intent = read(file);
                    cache.put(intent.getAllocId(), intent);
                    count++;
                }
            } finally {
                files.close();
            }
        } catch (IOException e) {
            throw new AegisIdException("cannot scan intent directory: " + directory, e);
        }
        return count;
    }

    @Override
    public Collection<AllocationIntent> loadAll() {
        preload();
        return Collections.unmodifiableList(
                new ArrayList<AllocationIntent>(cache.values()));
    }

    private AllocationIntent read(Path file) throws IOException {
        DataInputStream input = new DataInputStream(Files.newInputStream(file));
        try {
            // 字段顺序与 save() 完全一致；版本升级需要显式迁移逻辑。
            String allocId = input.readUTF();
            String sceneId = input.readUTF();
            int slotId = input.readInt();
            long epoch = input.readLong();
            String rangeId = input.readUTF();
            int size = input.readInt();
            String consumer = input.readUTF();
            String status = input.readUTF();
            // 拒绝尾随字节，防止半写文件被误认为完整意图。
            if (input.read() >= 0) {
                throw new EOFException("unexpected trailing bytes in intent file");
            }
            return new AllocationIntent(allocId, sceneId, slotId, epoch, rangeId,
                    size, consumer, AllocationIntentStatus.valueOf(status));
        } finally {
            input.close();
        }
    }

    private Path file(String allocId) {
        return directory.resolve(fileName(allocId));
    }

    private static String fileName(String allocId) {
        if (allocId == null || allocId.trim().isEmpty()) {
            throw new AegisIdException("allocId must not be empty");
        }
        StringBuilder result = new StringBuilder();
        for (byte value : allocId.getBytes(StandardCharsets.UTF_8)) {
            result.append(String.format("%02x", value & 0xff));
        }
        return result.append(".intent").toString();
    }
}
