package cn.yzfy.glimmerserver.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class RegisterDTO {

    @NotBlank @Email
    private String email;

    @Pattern(regexp = "\\d{6}")
    private String code;

    @NotBlank @Size(min = 8, max = 64)
    private String password;

    @Size(max = 24)
    private String nickname;
}
