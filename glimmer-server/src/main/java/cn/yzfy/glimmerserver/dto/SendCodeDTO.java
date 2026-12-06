package cn.yzfy.glimmerserver.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class SendCodeDTO {

    @NotBlank @Email
    private String email;

    @Pattern(regexp = "register|reset")
    private String scene = "register";
}
