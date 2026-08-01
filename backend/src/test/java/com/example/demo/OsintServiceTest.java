package com.example.demo;

import com.example.demo.service.OsintService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
public class OsintServiceTest {

    @Autowired
    private OsintService osintService;

    @Test
    public void testUsernameDerivation() {
        // Test case 1: simple email
        List<String> derived1 = osintService.deriveUsernames("amix@gmail.com");
        assertTrue(derived1.contains("amix"));

        // Test case 2: dot in username
        List<String> derived2 = osintService.deriveUsernames("amix.rai@gmail.com");
        assertTrue(derived2.contains("amix.rai"));
        assertTrue(derived2.contains("amix_rai"));

        // Test case 3: digits at the end
        List<String> derived3 = osintService.deriveUsernames("amix123@gmail.com");
        assertTrue(derived3.contains("amix123"));
        assertTrue(derived3.contains("amix"));

        // Test case 4: dots and digits
        List<String> derived4 = osintService.deriveUsernames("amix.rai12@gmail.com");
        assertTrue(derived4.contains("amix.rai12"));
        assertTrue(derived4.contains("amix_rai12"));
        assertTrue(derived4.contains("amix.rai"));
        assertTrue(derived4.contains("amix_rai"));
    }
}
