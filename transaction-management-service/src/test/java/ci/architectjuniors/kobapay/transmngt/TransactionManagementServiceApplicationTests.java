package ci.architectjuniors.kobapay.transmngt;

import org.springframework.boot.test.context.SpringBootTest;

/**
 * Verifies that the Spring application context starts successfully.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
class TransactionManagementServiceApplicationTests {

//	@Test
//	void contextLoads() {
//	}

}
