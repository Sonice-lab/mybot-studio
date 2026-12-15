package com.ragdesk.platform.support.websocket;

import com.ragdesk.platform.global.external.storage.FileStorage;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@ActiveProfiles("prod")
class SupportStompConnectionProdProfileTest extends AbstractSupportStompConnectionTest {

    @MockitoBean(enforceOverride = true)
    private FileStorage fileStorage;
}
