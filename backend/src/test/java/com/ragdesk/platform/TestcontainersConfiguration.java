package com.ragdesk.platform;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.mysql.MySQLContainer;

// 테스트 공통 DB 설정: DB가 필요한 테스트는 @Import(TestcontainersConfiguration.class)로 사용
//
// MySQL 컨테이너는 테스트 JVM 전체에서 1개만 띄워 모든 테스트가 함께 씀
//   (Mock 구성이 다르면 스프링 컨텍스트가 새로 만들어지는데, 컨텍스트마다 컨테이너를 띄우면
//    십수 개가 한꺼번에 떠서 Docker 메모리가 부족해지고 테스트가 느려짐)
// 대신 컨텍스트마다 새 데이터베이스(스키마)를 만들어 연결함
//   → 설정이 같은 테스트끼리만 컨텍스트와 DB를 함께 쓰는 지금까지의 격리 수준이 그대로 유지됨
//   (다른 컨텍스트의 데이터와 섞이지 않고, Flyway도 컨텍스트마다 빈 DB에서 처음부터 실행)
// 컨테이너는 스프링 빈이 아니라 정적 필드라서, 컨텍스트가 닫혀도 멈추지 않고 테스트 JVM이 끝날 때 Testcontainers(Ryuk)가 정리함
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final int MYSQL_PORT = 3306;

    // 캐시된 컨텍스트마다 연결 풀이 연결을 잡고 있어, 기본값(151)으로는 모자랄 수 있음
    private static final String MAX_CONNECTIONS = "--max-connections=1000";

    private static MySQLContainer mysql;

    // 로컬·배포와 같은 mysql:8.4 태그와 문자셋을 사용
    private static synchronized MySQLContainer mysql() {
        if (mysql == null) {
            MySQLContainer container = new MySQLContainer("mysql:8.4")
                .withCommand("--character-set-server=utf8mb4", "--collation-server=utf8mb4_0900_ai_ci",
                    MAX_CONNECTIONS);
            container.start();
            mysql = container;
        }
        return mysql;
    }

    // 이 컨텍스트 전용 데이터베이스를 만들고, datasource 설정이 그 DB를 가리키게 함
    // (빈이 만들어질 때 1번만 DB를 만들고, 아래 람다는 같은 값을 돌려줌)
    @Bean
    DynamicPropertyRegistrar mysqlProperties() {
        MySQLContainer container = mysql();
        String schema = createSchema(container);
        String url = "jdbc:mysql://" + container.getHost() + ":" + container.getMappedPort(MYSQL_PORT) + "/" + schema;
        return registry -> {
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", container::getUsername);
            registry.add("spring.datasource.password", container::getPassword);
        };
    }

    // root로 접속해 새 DB를 만들고 테스트 계정에 그 DB의 권한을 줌 (기존 test DB와 같은 권한 범위)
    // Testcontainers는 root 비밀번호를 테스트 계정 비밀번호와 같게 설정함
    private static String createSchema(MySQLContainer container) {
        String schema = "t_" + UUID.randomUUID().toString().replace("-", "");
        String rootUrl = "jdbc:mysql://" + container.getHost() + ":" + container.getMappedPort(MYSQL_PORT) + "/";
        try (Connection connection = DriverManager.getConnection(rootUrl, "root", container.getPassword());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            statement.execute("GRANT ALL PRIVILEGES ON `" + schema + "`.* TO '" + container.getUsername() + "'@'%'");
        } catch (SQLException e) {
            throw new IllegalStateException("테스트용 데이터베이스를 만들지 못했습니다", e);
        }
        return schema;
    }

}
