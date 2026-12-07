package cn.yzfy.glimmerserver.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ResetPasswordDTO {

    @NotBlank @Size(max = 128)
    private String email;

    /** scene=reset 的验证码 */
    @NotBlank @Size(max = 10)
    private String code;

    @NotBlank @Size(min = 8, max = 64)
    private String newPassword;
}
