package com.researchagent;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.Arrays;
import java.util.Map;

@SpringBootApplication
@EnableScheduling
public class ResearchAgentApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(ResearchAgentApplication.class);
        boolean isCli = Arrays.stream(args).anyMatch(arg -> 
                arg.equals("-q") || arg.startsWith("--query") || 
                arg.equals("-h") || arg.equals("--help") || arg.equals("-V") || arg.equals("--version")
        );
        boolean isServer = Arrays.stream(args).anyMatch(arg -> arg.equals("--server"));

        if (isCli && !isServer) {
            app.setWebApplicationType(WebApplicationType.NONE);
            app.setDefaultProperties(Map.of(
                    "spring.rabbitmq.listener.simple.auto-startup", "false",
                    "research-agent.sse.enabled", "false"));
        }
        var context = app.run(args);
        if (isCli && !isServer) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
