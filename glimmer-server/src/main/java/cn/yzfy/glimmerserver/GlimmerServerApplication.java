package cn.yzfy.glimmerserver;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("cn.yzfy.glimmerserver.mapper")
@EnableScheduling
public class GlimmerServerApplication {

    public static void main(String[] args) {
        SpringApplication.run(GlimmerServerApplication.class, args);
    }

}
