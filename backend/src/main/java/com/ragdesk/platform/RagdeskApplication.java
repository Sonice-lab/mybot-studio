package com.ragdesk.platform;

import java.util.TimeZone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

// 이 클래스의 패키지(com.ragdesk.platform)와 하위 패키지에서 컴포넌트를 찾아 등록
@SpringBootApplication
public class RagdeskApplication {

    public static void main(String[] args) {
        // JVM 기본 시간대를 한국으로 고정 (스프링이 시작되기 전에 설정해야 전체에 적용됨)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
        // 스프링 컨테이너를 만들고 내장 서버(8080)를 시작
        SpringApplication.run(RagdeskApplication.class, args);
    }

}
