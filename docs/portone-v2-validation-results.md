# #13 포트원 V2 기술 검증 기록

> **2026-12-27 갱신:** 이 기록은 구현 전에 쓴 검증 결과다. 측정값과 캡처는 그대로 두고, "예정"으로 적었던 항목의 현재 상태만 1·6·8장에 덧붙였다. 확인 근거는 dev 최신 코드와 배포 서버 통합 테스트 결과(2026-12-24, 12-27)다.

## 1. 검증 목적과 범위

포트원 V2 토스페이먼츠 테스트 채널에서 **일반 카드·카카오페이 수동 승인, 일반 카드 부분 취소, 동일 취소 요청의 중복 반영 방지**를 검증했다. 결과는 #38의 결제 확정 흐름과 #13의 `PortOnePaymentGateway` 구현에 반영한다.

| 항목 | 결과 |
| --- | --- |
| C-05 수동 승인 | 일반 카드·카카오페이 통과 |
| C-06 부분 취소 | 일반 카드 1,000원 결제 중 200원 취소 확인 |
| C-07 취소 멱등성 | 동일 요청 재전송 후 누적 취소액 200원과 성공 내역 1건 유지 확인 |
| 웹훅 서명 | 공식 명세를 기준으로 검증 계약 정리 → **구현 완료.** 배포 서버에서 실제 웹훅 수신 확인, 위조 웹훅은 400으로 거절 |
| #13 실연동 | **구현 완료.** `PortOnePaymentGateway`(`prod`), 테스트 채널 결제·웹훅·환불을 배포 서버에서 확인 |

## 2. 검증 환경

| 항목 | 설정 |
| --- | --- |
| 결제 연동 | 포트원 V2 테스트 환경 |
| 결제대행사 | 토스페이먼츠 신모듈 |
| 채널 이름 | `mybot-toss` |
| PG 상점 ID | `iamporttest_3` (결제창 일반결제 공용 테스트 MID) |
| 수동 승인 | 사용 |
| 검증 결제수단 | 일반 카드, 카카오페이 |
| 일반 카드 검증 결제 ID | `mybot-test-001` |
| 검증 금액 | 1,000원 (`KRW`) |
| 사용 도구 | 포트원 SDK 놀이터, Talend API Tester |

![채널정보 1 - 포트원 테스트 환경과 토스페이먼츠 V2 지원 모듈](https://github.com/user-attachments/assets/b83f73ac-785f-4cdb-b3d2-53ee2f5bde9f)

![채널정보 2 - mybot-toss 채널의 수동 승인 사용 설정](https://github.com/user-attachments/assets/5275a75a-bd8c-4084-8515-4a9a71034350)

## 3. C-05 수동 승인 검증

### 3.1. 일반 카드 결제창 호출 및 인증

포트원 SDK 놀이터에서 `mybot-toss` 채널을 지정하고 `paymentId: "mybot-test-001"`, `totalAmount: 1000`, `currency: "KRW"`, `payMethod: "CARD"`로 결제창을 열었다. 카드 인증을 마친 뒤 SDK 응답에서 결제 ID가 요청값과 일치하고 `paymentToken`이 발급된 것을 확인했다.

![SDK 놀이터 결제 요청 설정 - mybot-test-001, 1,000원, KRW, CARD](https://github.com/user-attachments/assets/8f5e9f03-1ee5-4cc6-a540-59a96205fa7e)

![토스페이먼츠 테스트 결제창 - 1,000원과 테스트 결제 안내](https://github.com/user-attachments/assets/d9f3d323-1964-4172-92cf-8df6fb8383bb)

![카드 인증 후 SDK 성공 응답 - 결제 ID와 paymentToken 필드](https://github.com/user-attachments/assets/8079a0a7-9e81-4991-b2cb-b190b78cd033)

### 3.2. 01 승인 전 결제 조회

카드 인증 직후, 서버 승인 API를 호출하기 전에 같은 결제 건을 조회했다.

```http
GET https://api.portone.io/payments/mybot-test-001
Authorization: PortOne <PORTONE_API_SECRET>
```

**실제 응답** - HTTP `200`, `status: "READY"`, `id: "mybot-test-001"`.

![01 승인 전 결제 조회 - HTTP 200 및 READY](https://github.com/user-attachments/assets/bff42b5c-3a2e-4644-b7a4-d0e13fe931dd)

### 3.3. 02 카드 결제 수동 승인

Talend에서 SDK가 발급한 `paymentToken`을 전달해 수동 승인 API를 호출했다. 승인 요청의 금액·통화는 결제창 요청과 일치시켰으며, `isTest: true`로 테스트 거래 여부도 검사했다.

```http
POST https://api.portone.io/payments/mybot-test-001/confirm
Authorization: PortOne <PORTONE_API_SECRET>
Content-Type: application/json
```

```json
{
  "paymentToken": "<카드 인증 후 SDK에서 받은 토큰>",
  "totalAmount": 1000,
  "currency": "KRW",
  "isTest": true
}
```

**실제 응답** - HTTP `200`. 응답 본문에 `pgTxId`와 `paidAt`이 반환됐다. [포트원 승인 요청 명세](https://portone-io.github.io/server-sdk/js/types/Payment.ConfirmPaymentBody.html)

![02 카드 결제 수동 승인 - HTTP 200과 paidAt](https://github.com/user-attachments/assets/013a1eaa-8c99-4713-b408-5f65387c5d7e)

### 3.4. 03 승인 후 결제 조회

승인 후 `GET /payments/mybot-test-001`을 다시 호출했다. **HTTP `200`, `status: "PAID"`, `amount.total: 1000`, `amount.paid: 1000`, `currency: "KRW"`**를 확인했다.

![03 승인 후 결제 조회 - HTTP 200 및 PAID](https://github.com/user-attachments/assets/8f1e44af-0ad1-4eba-bebb-751ccd712870)

![03 승인 후 조회 상세 - 결제 금액 1,000원, 통화 KRW](https://github.com/user-attachments/assets/97cda709-f227-4bf4-a293-0c95d5b5589e)

**일반 카드 판정 - 통과.** 카드 인증 직후 `READY`였던 결제가 서버 수동 승인 후 `PAID`로 조회됐다.

### 3.5. 카카오페이 간편결제

같은 `mybot-toss` 채널의 토스페이먼츠 테스트 결제창에서 카카오페이를 선택했다. 일반 카드와 별도의 결제 건으로 인증·수동 승인·조회를 진행했고, 결과는 텍스트로 기록했다.

| 단계 | 확인 결과 |
| --- | --- |
| 01 인증 후·수동 승인 전 결제 조회 | HTTP `200`, `READY` |
| 02 카카오페이 수동 승인 | HTTP `200` |
| 03 수동 승인 후 결제 조회 | HTTP `200`, `PAID`, 결제수단 카카오페이 확인 |

**카카오페이 판정 - 통과.** 검증 범위는 해당 테스트 채널의 카카오페이 인증과 서버 수동 승인이다. [포트원 토스페이먼츠 V2 연동 가이드](https://developers.portone.io/opi/ko/integration/pg/v2/tosspayments?v=v2)

## 4. C-06 일반 카드 부분 취소 검증

### 4.1. 04 부분 취소 요청

승인된 `mybot-test-001` 결제 건에 200원 부분 취소를 요청했다. 첫 취소 요청부터 `Idempotency-Key`를 지정했다.

```http
POST https://api.portone.io/payments/mybot-test-001/cancel
Authorization: PortOne <PORTONE_API_SECRET>
Content-Type: application/json
Idempotency-Key: "<이 취소 요청에 사용할 UUID>"
```

```json
{
  "amount": 200,
  "reason": "#13 부분 취소 및 멱등성 검증"
}
```

**실제 응답** - `cancellation.status: "SUCCEEDED"`, `cancellation.totalAmount: 200`. [포트원 V2 결제 취소 가이드](https://developers.portone.io/opi/ko/integration/cancel/v2/readme?v=v2)

![04 부분 취소 POST 응답 - 200원 취소 성공](https://github.com/user-attachments/assets/5873428b-a9c0-4a50-9369-e811d3a64347)

### 4.2. 05 부분 취소 후 결제 조회

`GET /payments/mybot-test-001`로 같은 거래를 조회해 부분 취소가 결제 내역에 반영된 것을 확인했다.

![05 부분 취소 후 결제 GET 조회](https://github.com/user-attachments/assets/1995f501-6abf-4232-8997-a8d295f2cf4b)

**C-06 판정 - 일반 카드 통과.** 1,000원 중 200원이 취소됐다. 이 조회에서 `amount.paid`는 1,000원, `amount.cancelled`는 200원이므로 취소 후 남은 금액은 800원이다.

## 5. C-07 동일 취소 요청의 멱등성 검증

첫 취소가 완료된 뒤 **같은 POST URL, 같은 JSON 본문, 같은 `Idempotency-Key`**로 요청을 한 번 더 보냈다. 같은 결제 ID를 다시 조회해 누적 취소액과 취소 내역 건수를 확인했다.

| 확인 항목 | 재요청 후 조회 결과 |
| --- | --- |
| `amount.paid` | 1,000원 |
| `amount.cancelled` | 200원 |
| 취소 후 남은 금액 | 800원 |
| `cancellations` 배열 | 1건 |
| 취소 상태와 금액 | `SUCCEEDED`, `totalAmount: 200` |

| 06 재요청 후 금액 조회 | 06-1 재요청 후 취소 내역 |
| --- | --- |
| <img src="https://github.com/user-attachments/assets/ad908940-f4ce-41c5-b2d5-fcfbcf5605a7" width="216" alt="동일 멱등키 재요청 후 누적 취소액 200원" /> | <img src="https://github.com/user-attachments/assets/39593042-090b-44d8-9d7e-affe6a25438c" width="340" alt="동일 멱등키 재요청 후 200원 취소 성공 내역 1건" /> |

**C-07 판정 - 순차 재요청에서 중복 취소 방지 확인.** 판정 근거는 재요청 후 조회에서 누적 취소액 200원과 성공 내역 1건이 유지된 것이다. 두 POST 응답의 취소 ID 비교는 별도 증빙으로 남기지 않았다. 포트원 문서상 멱등성 보장 기간은 3시간이며, 프로젝트의 타임아웃·환불 결과 대조와 재시도는 후속 구현에서 검증한다. [포트원 V2 REST API 멱등키 명세](https://developers.portone.io/api/rest-v2)

## 6. 웹훅 서명 검증 계약

포트원 V2 웹훅은 **수신한 요청 원문, 웹훅 서명 헤더, 환경별 웹훅 시크릿**을 사용해 검증한다. JSON을 파싱하거나 재직렬화하기 전에 수신한 원문으로 서명을 확인한다. 웹훅 시크릿은 `PORTONE_WEBHOOK_SECRET`으로 서버에 주입하고, 웹훅 원문과 인증 정보는 저장하거나 로그에 남기지 않는다. [포트원 V2 웹훅 가이드](https://developers.portone.io/opi/ko/integration/webhook/readme-v2)

서명이 확인된 이벤트는 #38의 공통 결제 확정 경로로 전달한다. 서버가 포트원 거래를 다시 조회해 결제 상태와 주문 정보의 일치를 확인한 뒤 결제를 확정한다.

| 항목 | 상태 |
| --- | --- |
| 서명 검증 입력과 처리 순서 | 공식 가이드 기준으로 기록 |
| 정상 서명 통과와 변조된 본문·서명 거절 | `PortOnePaymentGateway.verifyWebhook(...)` 구현 완료 |
| 실제 포트원 테스트 웹훅 수신 및 결제 확정 | 배포 서버에서 확인 (2026-12-24 점검: 최근 결제 완료 웹훅 모두 정상 처리). 2026-12-27 3차에서도 결제·환불 웹훅을 모두 204로 수신. 승인 전에 도착한 웹훅은 503으로 응답해 포트원이 다시 보냄. 결제창을 닫은 주문의 실패 웹훅은 503이 반복됨(후속) |

## 7. #38 및 후속 환불 연동 반영 사항

- **승인 토큰 전달** - 프런트엔드는 주문 응답의 `pgPaymentId`를 포트원 SDK의 `paymentId`로 전달한다. 신규 수동 승인에서는 고객 `confirm` 요청의 `paymentToken`을 포트원 게이트웨이까지 전달할 수 있도록 `PaymentGateway.confirm(...)` 계약과 Fake 구현을 함께 조정한다. 이미 승인 시작이 기록돼 거래 조회만 수행하는 경로에는 토큰을 요구하지 않는다.
- **승인 시작과 확정** - 서버는 주문 유효시간과 상태를 확인하고 `approval_committed_at`을 커밋한다. DB 잠금 밖에서 포트원 승인을 호출하고, 거래를 다시 조회해 상태·금액·통화·결제 식별자를 검증한다. 고객 `confirm`과 웹훅은 같은 확정 경로를 사용한다.
- **거래 식별자 계약** - 주문의 `pgPaymentId`는 포트원 조회 응답의 결제 ID `id`와 비교한다. 포트원 `transactionId`와 승인 응답의 `pgTxId`는 각각의 의미를 확인해 어떤 필드를 비교·저장할지 구현 전에 정한다.
- **미확정과 커밋 후 신호** - 결과가 미확정이면 `PENDING` 또는 `UNKNOWN`과 주문 슬롯을 유지한다. 제작 결제 최초 확정의 `WORK_CHANGED`는 커밋 성공 후 발행한다. 만료 경계, 지연 웹훅, 동시 확정 및 롤백은 #38의 Fake PG 테스트에서 검증한다.
- **환불 재요청과 복구** - 동일 취소 건을 재요청할 때 같은 멱등키를 재사용한다. 환불 PG 결과 대조·재시도와 취소 조회 계약 보완은 #69, 결제 대조와 지연 결제 복구는 #75에서 다룬다.
- **현재 구현(2026-12-27)** - 환불 결과 대조와 재시도는 구현했다(#69). 지연 결제 복구와 미확정 결제 자동 대조는 아직 없다(#75).

## 8. #13 실연동 완료 전 확인 사항

> 2026-12-27 확인: 아래 ✔ 항목은 코드 또는 통합 테스트 결과로 확인했다. 체크 표시는 담당자가 직접 바꾼다.
>
> - ✔ `PortOnePaymentGateway`(`prod`)와 Fake(`local`·`test`) 분리
> - ✔ 테스트 결제 → 웹훅 → 결제 확정, 전액 환불 (통합 테스트 ⑥·⑪·⑫)
> - 확인 필요: 아래 마지막 항목(API Secret)

- [ ] `PortOnePaymentGateway`를 `@Profile("prod")`로 구현하고 `local`·`test`에서는 Fake를 사용한다.
- [ ] 포트원 응답의 상태 변환, 시간 초과 시 `PgStatus.PENDING` 유지, 웹훅 서명 성공·실패를 단위 테스트한다.
- [ ] 포트원 테스트 모드에서 실제 결제 → 웹훅 수신 → 결제 확정 1건을 확인한다.
- [ ] 별도 승인 건에서 전액 환불 1회를 확인한다.
- [ ] API Secret과 웹훅 시크릿을 환경 변수로 설정하고, 저장소·로그·공개 첨부에 비밀 값이 포함되지 않았는지 확인한다. 이전 요청 화면에 표시된 API Secret의 폐기·교체 여부도 확인한다.

## 참고 링크

- [#13 포트원 연동](https://github.com/Sonice-lab/mybot-studio/issues/13)
- [#38 결제 주문 및 확정](https://github.com/Sonice-lab/mybot-studio/issues/38)
- [#69 환불 후속 작업](https://github.com/Sonice-lab/mybot-studio/issues/69)
- [#75 결제 대조 및 지연 결제 복구](https://github.com/Sonice-lab/mybot-studio/issues/75)
- [포트원 V2 수동 승인 가이드](https://developers.portone.io/opi/ko/extra/manual-confirm/readme-v2?v=v2)
- [포트원 V2 결제 API](https://developers.portone.io/api/rest-v2/payment?v=v2)
