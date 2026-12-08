package com.example.e_commerse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

// auto-index-creation is switched off here so the context can start without a running MongoDB.
// (In normal runs the unique index on users.username is created at startup.)
@SpringBootTest(properties = "spring.data.mongodb.auto-index-creation=false")
class ECommerseApplicationTests {

	@Test
	void contextLoads() {
	}

}
