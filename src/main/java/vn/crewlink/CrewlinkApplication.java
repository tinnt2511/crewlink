package vn.crewlink;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CrewlinkApplication {

	public static void main(String[] args) {
		SpringApplication.run(CrewlinkApplication.class, args);
	}

}
