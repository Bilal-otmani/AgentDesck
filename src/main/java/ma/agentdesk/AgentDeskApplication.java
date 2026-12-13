package ma.agentdesk;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.kafka.annotation.EnableKafka;

@SpringBootApplication
@EnableKafka
public class AgentDeskApplication {
    public static void main(String[] args) { SpringApplication.run(AgentDeskApplication.class, args); }
}
