package com.ragdesk.platform;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

// Docker가 없는 PC에서는 실패하지 않고 건너뜀
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration/common,classpath:db/migration/mysql")
@ActiveProfiles("test")
class MySqlContainerSmokeTest {

    // @ServiceConnection: 컨테이너 접속 정보가 application-test.yml의 H2 설정보다 우선 적용됨
    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.4")
            .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci");

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Flyway flyway;

    // 실제 MySQL 8.4에서 Flyway(공통 + mysql)가 실행됐는지 확인
    @Test
    void flywayRunsOnMySql() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
        }
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
    }

}
