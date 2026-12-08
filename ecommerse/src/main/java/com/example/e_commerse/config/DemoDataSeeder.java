package com.example.e_commerse.config;

import com.example.e_commerse.entity.Products;
import com.example.e_commerse.repository.ProductRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/** Sample catalog so a fresh `docker compose up` is usable. Enabled with app.seed.enabled=true. */
@Component
@ConditionalOnProperty(name = "app.seed.enabled", havingValue = "true")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final ProductRepo productRepo;

    public DemoDataSeeder(ProductRepo productRepo) {
        this.productRepo = productRepo;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (productRepo.count() > 0) {
            return;
        }
        productRepo.saveAll(List.of(
                new Products(null, "Wireless Headphones", 99.99, "", 25),
                new Products(null, "Mechanical Keyboard", 79.50, "", 10),
                new Products(null, "USB-C Hub", 34.00, "", 40),
                new Products(null, "Laptop Stand", 29.99, "", 15),
                new Products(null, "Limited Edition Mug", 12.00, "", 5)));
        log.info("Seeded demo products");
    }
}
