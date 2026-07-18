package com.docpilot.generator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.context.annotation.ComponentScan;

@SpringBootApplication
@EnableDiscoveryClient
@ComponentScan(basePackages = {"com.docpilot.generator", "com.docpilot.common"})
public class DocGeneratorApplication {

    public static void main(String[] args) {
        SpringApplication.run(DocGeneratorApplication.class, args);
    }
}
