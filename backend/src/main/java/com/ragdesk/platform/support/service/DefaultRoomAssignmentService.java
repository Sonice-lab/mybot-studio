package com.ragdesk.platform.support.service;

import com.ragdesk.platform.global.auth.LoginUser;
import org.springframework.stereotype.Service;

// 임시 구현: 빈이 없으면 주입하는 쪽(#57)에서 스프링이 뜨지 않아 둠. 실제 구현은 #41에서 이 파일에 채움
@Service
public class DefaultRoomAssignmentService implements RoomAssignmentService {

    @Override
    public void claimForAction(LoginUser actor, Long roomId) {
        throw new UnsupportedOperationException("#41에서 구현 예정");
    }
}
