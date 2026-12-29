package ec.stockapp.inventarioventas;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class InventarioVentasApplication {

    public static void main(String[] args) {
        SpringApplication.run(InventarioVentasApplication.class, args);
    }
}
