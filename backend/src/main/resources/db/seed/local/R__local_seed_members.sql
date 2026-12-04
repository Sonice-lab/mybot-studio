-- 로컬 개발 전용 시드 (#26) — application-local.yml의 flyway.locations에만 포함. 운영(prod)·테스트에는 없음
-- 개발용 가짜 로그인: 고객 X-Dev-User-Id: 1·2 / 운영자 X-Dev-User-Id: 3·4 + X-Dev-Role: ADMIN
--                     필수정보 미입력 고객 X-Dev-User-Id: 5 (PUT /api/v1/me/profile 테스트용)
-- 가상 정보만 사용. issuer를 'local-seed'로 두어 실제 구글 계정과 절대 겹치지 않음
-- R__ = 반복 실행 마이그레이션: 이 파일 내용이 바뀌면 다시 실행되므로 중복 키는 건너뜀
-- 시각은 UTC_TIMESTAMP(6): DB 서버 시간대와 상관없이 UTC로 저장

INSERT INTO members (id, created_at, updated_at, issuer, subject, email, name, phone, role, status) VALUES
        (1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'local-seed', 'client-1', 'client1@example.com', '개발고객1', '010-0000-0001', 'CLIENT', 'ACTIVE'),
        (2, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'local-seed', 'client-2', 'client2@example.com', '개발고객2', '010-0000-0002', 'CLIENT', 'ACTIVE'),
        (3, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'local-seed', 'admin-1', 'admin1@example.com', '개발운영자1', NULL, 'ADMIN', 'ACTIVE'),
        (4, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'local-seed', 'admin-2', 'admin2@example.com', '개발운영자2', NULL, 'ADMIN', 'ACTIVE'),
        (5, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 'local-seed', 'client-new', 'client-new@example.com', NULL, NULL, 'CLIENT', 'PROFILE_REQUIRED')
    ON DUPLICATE KEY UPDATE id = id;

INSERT INTO workspaces (id, created_at, updated_at, member_id) VALUES
        (1, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 1),
        (2, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6), 2)
    ON DUPLICATE KEY UPDATE id = id;
