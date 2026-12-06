package cn.yzfy.glimmerserver.vo;

import lombok.Data;

@Data
public class TokenPairVO {
    private String accessToken;
    private String refreshToken;
    private String tokenType = "Bearer";
    private long expiresIn;
    private UserVO user;
}
