package cn.yzfy.glimmerserver;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("cn.yzfy.glimmerserver.mapper")
public class GlimmerServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(GlimmerServerApplication.class, args);
    }

}
