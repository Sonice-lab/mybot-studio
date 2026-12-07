// GET /api/v1/me 응답 (백엔드 account/dto/MemberView, API-02-04)
// enum은 tsconfig의 erasableSyntaxOnly 때문에 쓰지 않고 문자열 유니언 타입으로 정의

export type Role = 'CLIENT' | 'ADMIN';

// 백엔드 account/entity/MemberStatus
export type MemberStatus =
  | 'PROFILE_REQUIRED' // 필수정보 미입력 고객 → P04
  | 'ACTIVE'
  | 'DISABLED'
  | 'WITHDRAWAL_REQUESTED' // P1
  | 'WITHDRAWN'; // P1

export interface MemberView {
  id: string; // BIGINT는 문자열 그대로 (Number 변환 금지)
  role: Role;
  status: MemberStatus;
  email: string | null;
  name: string | null;
  phone: string | null;
  workspaceId: string | null; // 고객이 필수정보를 마치면 생김, 운영자는 항상 null
}
