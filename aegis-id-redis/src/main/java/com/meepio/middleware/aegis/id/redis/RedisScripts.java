package com.meepio.middleware.aegis.id.redis;

/**
 * Aegis ID 槽级原子脚本。
 *
 * <p>三个脚本都必须由 Redis 单线程原子执行，调用方不能把校验拆到 Java 侧。</p>
 *
 * <p><b>INSTALL 执行流程：</b></p>
 * <ol>
 *   <li>state 不存在：要求为首次安装，不能携带旧 rangeId/oldEnd；</li>
 *   <li>state 存在且与目标授权完全相同：幂等返回 OK；</li>
 *   <li>替换路径：校验 expectedEpoch、旧 rangeId、旧 end；
 *       cursor 必须等于旧 end，新 start 必须等于旧 end；</li>
 *   <li>拒绝 epoch 或 routeVersion 回滚；</li>
 *   <li>全部通过后一次性 HSET 新 state。</li>
 * </ol>
 *
 * <p><b>ALLOCATE 执行流程：</b></p>
 * <ol>
 *   <li>allocKey 已存在：校验 fingerprint 后原样返回原区间，不推进 cursor；</li>
 *   <li>state 必须已安装，且 epoch 与 rangeId 完全匹配；</li>
 *   <li>计算 cursor + size，超过 authorized_end 则拒绝；</li>
 *   <li>先写 allocKey，再推进 state.cursor，二者在同一脚本内完成。</li>
 * </ol>
 *
 * <p><b>数值边界：</b>sequence、epoch、route_version 可能超过 Lua number 的
 * `2^53` 安全整数范围，因此脚本内统一使用十进制字符串比较和加法，不使用
 * tonumber 处理 64 位边界。只有 slotId 和单个数字位使用 tonumber。</p>
 *
 * <p><b>故障边界：</b>普通 Redis 主从异步复制仍可能回退尚未复制的状态。
 * 本脚本只能拒绝不符合当前状态的新写入，不能恢复已经丢失的历史写入；
 * 怀疑回退时应冻结槽并提升代次，而不是刷新后继续领取。</p>
 */
public final class RedisScripts {
    private RedisScripts() {
    }

    /**
     * 十进制字符串工具。
     *
     * <p>normalizeDecimal 去掉前导 0；compareDecimal 按位数和字典序比较；
     * addDecimal 从低位到高位逐位相加。它们是 55 bit sequence 不丢精度的关键。</p>
     */
    private static final String DECIMAL_HELPERS =
            "local function normalizeDecimal(value)\n" +
            "  local text = tostring(value)\n" +
            "  local index = 1\n" +
            "  while index < #text and string.sub(text, index, index) == '0' do\n" +
            "    index = index + 1\n" +
            "  end\n" +
            "  return string.sub(text, index)\n" +
            "end\n" +
            "local function compareDecimal(left, right)\n" +
            "  left = normalizeDecimal(left)\n" +
            "  right = normalizeDecimal(right)\n" +
            "  if #left > #right then return 1 end\n" +
            "  if #left < #right then return -1 end\n" +
            "  if left > right then return 1 end\n" +
            "  if left < right then return -1 end\n" +
            "  return 0\n" +
            "end\n" +
            "local function addDecimal(left, right)\n" +
            "  left = normalizeDecimal(left)\n" +
            "  right = normalizeDecimal(right)\n" +
            "  local i = #left\n" +
            "  local j = #right\n" +
            "  local carry = 0\n" +
            "  local digits = {}\n" +
            "  while i > 0 or j > 0 or carry > 0 do\n" +
            "    local a = 0\n" +
            "    if i > 0 then\n" +
            "      a = tonumber(string.sub(left, i, i))\n" +
            "      i = i - 1\n" +
            "    end\n" +
            "    local b = 0\n" +
            "    if j > 0 then\n" +
            "      b = tonumber(string.sub(right, j, j))\n" +
            "      j = j - 1\n" +
            "    end\n" +
            "    local sum = a + b + carry\n" +
            "    digits[#digits + 1] = tostring(sum % 10)\n" +
            "    carry = math.floor(sum / 10)\n" +
            "  end\n" +
            "  local result = ''\n" +
            "  for k = #digits, 1, -1 do result = result .. digits[k] end\n" +
            "  if result == '' then return '0' end\n" +
            "  return result\n" +
            "end\n";

    /**
     * 安装或替换 DB 已授权的大区间。
     *
     * <p>错误码含义：</p>
     * <ul>
     *   <li>FIRST_INSTALL_WITH_OLD_ID：首装却携带旧身份，调用方状态混乱；</li>
     *   <li>STALE_EPOCH：调用方 epoch 与 Redis 当前 epoch 不一致；</li>
     *   <li>REPLACE_REQUIRES_OLD_ID：替换必须携带旧 rangeId 和旧 end；</li>
     *   <li>OLD_RANGE_MISMATCH：旧 range 不是当前 Redis range；</li>
     *   <li>OLD_RANGE_NOT_EXHAUSTED：cursor 未到旧 end 或旧授权未耗尽；</li>
     *   <li>NEW_START_MISMATCH：新授权 start 不等于旧授权 end；</li>
     *   <li>VERSION_ROLLBACK：epoch 或 routeVersion 试图回退。</li>
     * </ul>
     */
    public static final String INSTALL =
            DECIMAL_HELPERS +
            "local stateKey = KEYS[1]\n" +
            "local scene = ARGV[1]\n" +
            "local slot = tonumber(ARGV[2])\n" +
            "local epoch = ARGV[3]\n" +
            "local routeVersion = ARGV[4]\n" +
            "local rangeId = ARGV[5]\n" +
            "local startSeq = ARGV[6]\n" +
            "local endSeq = ARGV[7]\n" +
            "local expectedEpoch = ARGV[8]\n" +
            "local expectedOldRangeId = ARGV[9]\n" +
            "local expectedOldEnd = ARGV[10]\n" +
            "local now = ARGV[11]\n" +
            "if redis.call('EXISTS', stateKey) == 0 then\n" +
            "  if expectedOldRangeId ~= '' or expectedOldEnd ~= '' then\n" +
            "    return {'ERR', 'FIRST_INSTALL_WITH_OLD_ID'}\n" +
            "  end\n" +
            "  redis.call('HSET', stateKey, 'scene', scene, 'slot', slot,\n" +
            "    'epoch', epoch, 'route_version', routeVersion, 'range_id', rangeId,\n" +
            "    'authorized_start', startSeq, 'authorized_end', endSeq,\n" +
            "    'cursor', startSeq, 'status', 'INSTALLED', 'updated_at', now)\n" +
            "  return {'OK', scene, slot, epoch, rangeId, '', startSeq, endSeq}\n" +
            "end\n" +
            "local currentEpoch = redis.call('HGET', stateKey, 'epoch')\n" +
            "local currentRouteVersion = redis.call('HGET', stateKey, 'route_version')\n" +
            "local currentRangeId = redis.call('HGET', stateKey, 'range_id')\n" +
            "local currentStart = redis.call('HGET', stateKey, 'authorized_start')\n" +
            "local currentEnd = redis.call('HGET', stateKey, 'authorized_end')\n" +
            "if compareDecimal(currentEpoch, epoch) == 0\n" +
            "    and currentRangeId == rangeId\n" +
            "    and compareDecimal(currentStart, startSeq) == 0\n" +
            "    and compareDecimal(currentEnd, endSeq) == 0 then\n" +
            "  return {'OK', scene, slot, epoch, rangeId, '', startSeq, endSeq}\n" +
            "end\n" +
            "if expectedEpoch == '' or compareDecimal(expectedEpoch, currentEpoch) ~= 0 then\n" +
            "  return {'ERR', 'STALE_EPOCH'}\n" +
            "end\n" +
            "if expectedOldRangeId == '' or expectedOldEnd == '' then\n" +
            "  return {'ERR', 'REPLACE_REQUIRES_OLD_ID'}\n" +
            "end\n" +
            "if currentRangeId ~= expectedOldRangeId then\n" +
            "  return {'ERR', 'OLD_RANGE_MISMATCH'}\n" +
            "end\n" +
            "local cursor = redis.call('HGET', stateKey, 'cursor')\n" +
            "if compareDecimal(cursor, expectedOldEnd) ~= 0\n" +
            "    or compareDecimal(currentEnd, expectedOldEnd) ~= 0 then\n" +
            "  return {'ERR', 'OLD_RANGE_NOT_EXHAUSTED'}\n" +
            "end\n" +
            "if compareDecimal(startSeq, expectedOldEnd) ~= 0 then\n" +
            "  return {'ERR', 'NEW_START_MISMATCH'}\n" +
            "end\n" +
            "if compareDecimal(epoch, currentEpoch) < 0\n" +
            "    or compareDecimal(routeVersion, currentRouteVersion) < 0 then\n" +
            "  return {'ERR', 'VERSION_ROLLBACK'}\n" +
            "end\n" +
            "redis.call('HSET', stateKey, 'scene', scene, 'slot', slot,\n" +
            "  'epoch', epoch, 'route_version', routeVersion, 'range_id', rangeId,\n" +
            "  'authorized_start', startSeq, 'authorized_end', endSeq,\n" +
            "  'cursor', startSeq, 'status', 'INSTALLED', 'updated_at', now)\n" +
            "return {'OK', scene, slot, epoch, rangeId, '', startSeq, endSeq}\n";

    /**
     * 在已安装授权内幂等拆出小批。
     *
     * <p>错误码含义：</p>
     * <ul>
     *   <li>INVALID_SIZE：小批大小必须大于 0；</li>
     *   <li>ALLOC_ID_CONFLICT：同一 allocId 被不同指纹复用；</li>
     *   <li>STATE_NOT_INSTALLED：必须先安装 DB 授权；</li>
     *   <li>STALE_EPOCH：调用方使用旧代次；</li>
     *   <li>RANGE_MISMATCH：请求 range 与 Redis 当前 range 不一致；</li>
     *   <li>EXCEEDS_AUTHORIZED_END：越过 DB 授权红线。</li>
     * </ul>
     */
    public static final String ALLOCATE =
            DECIMAL_HELPERS +
            "local stateKey = KEYS[1]\n" +
            "local allocKey = KEYS[2]\n" +
            "local scene = ARGV[1]\n" +
            "local slot = tonumber(ARGV[2])\n" +
            "local epoch = ARGV[3]\n" +
            "local rangeId = ARGV[4]\n" +
            "local allocId = ARGV[5]\n" +
            "local size = ARGV[6]\n" +
            "local fingerprint = ARGV[7]\n" +
            "local now = ARGV[8]\n" +
            "if compareDecimal(size, '0') <= 0 then\n" +
            "  return {'ERR', 'INVALID_SIZE'}\n" +
            "end\n" +
            "if redis.call('EXISTS', allocKey) == 1 then\n" +
            "  local savedFingerprint = redis.call('HGET', allocKey, 'request_fingerprint')\n" +
            "  if savedFingerprint ~= fingerprint then\n" +
            "    return {'ERR', 'ALLOC_ID_CONFLICT'}\n" +
            "  end\n" +
            "  return {'OK', scene, slot, redis.call('HGET', allocKey, 'epoch'),\n" +
            "    redis.call('HGET', allocKey, 'range_id'), allocId,\n" +
            "    redis.call('HGET', allocKey, 'start'),\n" +
            "    redis.call('HGET', allocKey, 'end')}\n" +
            "end\n" +
            "if redis.call('EXISTS', stateKey) == 0 then\n" +
            "  return {'ERR', 'STATE_NOT_INSTALLED'}\n" +
            "end\n" +
            "local currentEpoch = redis.call('HGET', stateKey, 'epoch')\n" +
            "local currentRangeId = redis.call('HGET', stateKey, 'range_id')\n" +
            "if compareDecimal(currentEpoch, epoch) ~= 0 then\n" +
            "  return {'ERR', 'STALE_EPOCH'}\n" +
            "end\n" +
            "if currentRangeId ~= rangeId then return {'ERR', 'RANGE_MISMATCH'} end\n" +
            "local cursor = redis.call('HGET', stateKey, 'cursor')\n" +
            "local authorizedEnd = redis.call('HGET', stateKey, 'authorized_end')\n" +
            "local endSeq = addDecimal(cursor, size)\n" +
            "if compareDecimal(endSeq, authorizedEnd) > 0 then\n" +
            "  return {'ERR', 'EXCEEDS_AUTHORIZED_END'}\n" +
            "end\n" +
            "redis.call('HSET', allocKey, 'alloc_id', allocId,\n" +
            "  'request_fingerprint', fingerprint, 'epoch', epoch, 'range_id', rangeId,\n" +
            "  'start', cursor, 'end', endSeq, 'status', 'ALLOCATED', 'created_at', now)\n" +
            "redis.call('HSET', stateKey, 'cursor', endSeq, 'updated_at', now)\n" +
            "return {'OK', scene, slot, epoch, rangeId, allocId, cursor, endSeq}\n";

    /**
     * 查询某个 alloc_id 是否已经拆出小批。
     *
     * <p>返回 MISS 或 OK。该脚本只读，用于超时后的第一恢复步骤。</p>
     */
    public static final String GET_ALLOCATION =
            "local allocKey = KEYS[1]\n" +
            "if redis.call('EXISTS', allocKey) == 0 then return {'MISS'} end\n" +
            "return {'OK', redis.call('HGET', allocKey, 'scene'),\n" +
            "  tonumber(redis.call('HGET', allocKey, 'slot')),\n" +
            "  redis.call('HGET', allocKey, 'epoch'),\n" +
            "  redis.call('HGET', allocKey, 'range_id'),\n" +
            "  redis.call('HGET', allocKey, 'alloc_id'),\n" +
            "  redis.call('HGET', allocKey, 'start'),\n" +
            "  redis.call('HGET', allocKey, 'end')}\n";

    /**
     * 查询槽级安装状态。
     *
     * <p>返回 MISS 表示当前 bucket 尚未安装；返回 OK 时包含：
     * scene、slot、epoch、routeVersion、rangeId、authorized_start、
     * authorized_end 和 cursor。该脚本只读，用于对账和回退检测。</p>
     */
    public static final String GET_STATE =
            "local stateKey = KEYS[1]\n" +
            "if redis.call('EXISTS', stateKey) == 0 then return {'MISS'} end\n" +
            "return {'OK', redis.call('HGET', stateKey, 'scene'),\n" +
            "  tonumber(redis.call('HGET', stateKey, 'slot')),\n" +
            "  redis.call('HGET', stateKey, 'epoch'),\n" +
            "  redis.call('HGET', stateKey, 'route_version'),\n" +
            "  redis.call('HGET', stateKey, 'range_id'),\n" +
            "  redis.call('HGET', stateKey, 'authorized_start'),\n" +
            "  redis.call('HGET', stateKey, 'authorized_end'),\n" +
            "  redis.call('HGET', stateKey, 'cursor')}\n";
}
