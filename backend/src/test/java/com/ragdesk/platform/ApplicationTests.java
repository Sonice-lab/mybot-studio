package com.ragdesk.platform;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class ApplicationTests {

    // H2로 스프링 컨텍스트가 오류 없이 뜨는지 확인
    @Test
    void contextLoads() {
    }

}
