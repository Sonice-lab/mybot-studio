# frontend

mybot-studio의 화면입니다. React 19 · TypeScript · Vite로 만들었습니다. 고객·운영자 화면과, 외부 사이트에 넣는 위젯 화면을 따로 빌드합니다.

## 실행

백엔드(8080)를 먼저 실행합니다. 순서는 [루트 README의 빠른 시작](../README.md#빠른-시작)에 있습니다.

```powershell
npm install
npm run dev
```

<http://localhost:5173>을 엽니다. `/api`, `/ws`, 구글 로그인 요청은 Vite가 백엔드로 전달하므로 CORS 설정이 필요 없습니다 (`vite.config.ts`).

## 명령

| 명령 | 하는 일 |
| --- | --- |
| `npm run dev` | 개발 서버 실행 |
| `npm run lint` | ESLint 검사 |
| `npm run build` | 타입 검사 후 관리 화면과 위젯 화면을 각각 빌드 |
| `npm run format` | Prettier로 코드 정리 |

PR을 올리기 전에 `npm run lint`와 `npm run build`를 확인합니다. CI에서도 같은 검사를 합니다. 자동화된 화면 테스트는 아직 없습니다.

## 폴더

| 폴더 | 내용 |
| --- | --- |
| `src/app/` | 라우터, 공통 레이아웃 |
| `src/pages/` | 화면 (파일 이름 앞의 C는 고객, O는 운영자 화면 번호) |
| `src/features/` | 기능별 컴포넌트와 API 호출 |
| `src/shared/` | 공통 API 클라이언트와 UI |
| `src/widget/` | 외부 사이트에 iframe으로 뜨는 위젯 화면 (`vite.widget.config.ts`로 따로 빌드) |

## 관련 문서

- 화면 번호와 동작: [screens.md](../docs/screens.md)
- 화면 주소와 폴더 구조: [detailed-design.md 15장](../docs/detailed-design.md)
- 코드 규칙: [conventions.md](../docs/conventions.md)
