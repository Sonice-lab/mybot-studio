package com.ragdesk.platform.global.external;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import com.ragdesk.platform.global.external.ai.EmbeddingClient;
import com.ragdesk.platform.global.external.ai.FakeEmbeddingClient;
import com.ragdesk.platform.global.external.ai.FakeLlmClient;
import com.ragdesk.platform.global.external.ai.LlmClient;
import com.ragdesk.platform.global.external.payment.FakePaymentGateway;
import com.ragdesk.platform.global.external.payment.PaymentGateway;
import com.ragdesk.platform.global.external.storage.FileStorage;
import com.ragdesk.platform.global.external.storage.LocalFileStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

// test 프로파일에서는 인터페이스를 주입받으면 Fake 구현이 들어오는지 확인
// (ApplicationTests와 설정이 같아 스프링 컨텍스트·MySQL 컨테이너를 함께 씀)
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ExternalClientProfileTest {

    @Autowired
    private LlmClient llmClient;

    @Autowired
    private EmbeddingClient embeddingClient;

    @Autowired
    private PaymentGateway paymentGateway;

    @Autowired
    private FileStorage fileStorage;

    @Test
    void testProfileUsesFakes() {
        assertThat(llmClient).isInstanceOf(FakeLlmClient.class);
        assertThat(embeddingClient).isInstanceOf(FakeEmbeddingClient.class);
        assertThat(paymentGateway).isInstanceOf(FakePaymentGateway.class);
        assertThat(fileStorage).isInstanceOf(LocalFileStorage.class);
    }

}
