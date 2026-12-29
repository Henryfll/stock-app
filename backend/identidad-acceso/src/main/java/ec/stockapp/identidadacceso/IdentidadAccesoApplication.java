package ec.stockapp.identidadacceso;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class IdentidadAccesoApplication {

    public static void main(String[] args) {
        SpringApplication.run(IdentidadAccesoApplication.class, args);
    }
}
