package com.ragdesk.platform;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ApplicationTests {

    // MySQL 8.4(Testcontainers)로 스프링 컨텍스트가 오류 없이 뜨는지 확인
    @Test
    void contextLoads() {
    }

}
