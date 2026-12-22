package vip.changpeng.nl2sql;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** 应用启动类。 */
@SpringBootApplication
@MapperScan("vip.changpeng.nl2sql.infrastructure.dao")
public class Application {

    public static void main(String[] args) {
        SpringApplication.run(Application.class, args);
    }
}
