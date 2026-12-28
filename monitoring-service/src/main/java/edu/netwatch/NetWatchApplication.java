package edu.netwatch;

import edu.netwatch.config.NetWatchProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(NetWatchProperties.class)
public class NetWatchApplication {

    public static void main(String[] args) {
        SpringApplication.run(NetWatchApplication.class, args);
    }
}
