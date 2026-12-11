package com.ragdesk.platform;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

// Docker가 꼭 필요합니다 (없으면 실패). ApplicationTests와 설정이 같아 컨테이너를 함께 씀
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class MySqlContainerSmokeTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Flyway flyway;

    // 실제 MySQL 8.4에 연결되고 Flyway 마이그레이션이 모두 실행됐는지 확인
    @Test
    void flywayRunsOnMySql() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("MySQL");
            assertThat(connection.getMetaData().getDatabaseProductVersion()).startsWith("8.4");
        }
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.info().pending()).isEmpty();
    }

}
