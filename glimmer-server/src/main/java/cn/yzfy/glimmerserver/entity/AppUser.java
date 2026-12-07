package cn.yzfy.glimmerserver.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("app_user")
public class AppUser {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 登录主账号（邮箱注册） */
    private String email;

    /** BCrypt 哈希 */
    private String passwordHash;

    /** 旧设备直登兼容，可空 */
    private String deviceId;

    private String nickname;

    /** 默认人格（设置页同步） */
    private String personaCode;

    /** 0 正常 / 1 注销 */
    private Integer status;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createdAt;

    private OffsetDateTime lastActiveAt;
}
