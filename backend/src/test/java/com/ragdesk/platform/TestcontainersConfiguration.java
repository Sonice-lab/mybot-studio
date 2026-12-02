package com.ragdesk.platform;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;

// 테스트 공통 DB 설정: DB가 필요한 테스트는 @Import(TestcontainersConfiguration.class)로 사용
// 설정이 같은 테스트끼리는 스프링 컨텍스트가 재사용되어 컨테이너 1개를 함께 씀
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    // @ServiceConnection: 컨테이너의 주소·계정을 datasource 설정으로 자동 연결
    // 로컬·배포와 같은 mysql:8.4 태그와 문자셋을 사용
    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer("mysql:8.4")
                .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");
    }

}
