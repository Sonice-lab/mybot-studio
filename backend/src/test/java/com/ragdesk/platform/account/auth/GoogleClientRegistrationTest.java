package com.ragdesk.platform.account.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragdesk.platform.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class GoogleClientRegistrationTest {

    @Autowired ClientRegistrationRepository registrations;

    @Test
    void googleRegistrationUsesOpenIdWithMinimalScopes() {
        ClientRegistration google = registrations.findByRegistrationId("google");

        assertThat(google.getScopes()).containsExactlyInAnyOrder("openid", "email");
        assertThat(google.getRedirectUri()).isEqualTo("{baseUrl}/{action}/oauth2/code/{registrationId}");
        assertThat(google.getProviderDetails().getIssuerUri()).isEqualTo("https://accounts.google.com");
    }

}
