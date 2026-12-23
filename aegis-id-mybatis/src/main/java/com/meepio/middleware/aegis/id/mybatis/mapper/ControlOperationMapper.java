package com.meepio.middleware.aegis.id.mybatis.mapper;

import com.meepio.middleware.aegis.id.mybatis.entity.ControlOperationEntity;
import org.apache.ibatis.annotations.Insert;

/**
 * 控制操作审计表的 MyBatis Mapper。
 *
 * <p>控制动作与其审计记录必须在同一事务中提交。即使操作失败，
 * 也应通过外层异常与日志保留失败原因；成功操作必须可追溯。</p>
 */
public interface ControlOperationMapper {

    @Insert("INSERT INTO id_control_operation (operation_id, scene_id, slot_id, "
            + "operation_type, expected_epoch, actual_epoch, operator, result, detail, "
            + "created_at) VALUES (#{operationId}, #{sceneId}, #{slotId}, "
            + "#{operationType}, #{expectedEpoch}, #{actualEpoch}, #{operator}, "
            + "#{result}, #{detail}, #{createdAt})")
    int insert(ControlOperationEntity operation);
}
