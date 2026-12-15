---
name: 작업 카드
about: 기능 개발·설계·문서 등 작업 카드 1장
title: "[파트] 동사 + 대상"
labels: ''
assignees: ''
---

<!-- 작성 안내: 이런 회색 주석은 등록된 이슈에 보이지 않습니다. 해당 없는 항목은 "—" 또는 "없음"으로 적고, 필요 없는 섹션은 지워도 됩니다. -->

> 담당: 이름 (`GitHub ID`) · 역할: 역할 · 규칙: [git-workflow.md](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/git-workflow.md)

## 한눈에 보기

| 항목 | 내용 |
|---|---|
| 라벨 | `라벨명` |
| 브랜치 | `f/이슈번호-작업-이름` |
| 날짜 | 오른쪽 Projects → `시작일` · `완료예정일` (이슈를 시작하는 사람이 입력)<br>**선행 이슈가 있으면 시작 조건 적기** |
| 패키지 | 경로 (설명) |
| 만들 엔티티 (ERD) | 없음 |
| 함께 쓰는 테이블 | — |
| 사용하는 API | METHOD `/api/v1/...` — [API-00-00](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/api_V2.md) |
| 먼저 읽을 기능 | [F-000-000 기능명](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/functional-spec_V2.md) · 화면 [화면ID 화면명](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/screens_V1.md) |
| 백엔드 | #이슈번호 (연결된 백엔드 작업) |
| Git | [Git 규칙 한 장 요약](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/git-workflow.md) · 커밋 `#이슈번호 feat: 한 줄 설명` · PR 제목 `f/이슈번호-작업 내용`, 본문 `Closes #이슈번호` · 문서 위치 [docs/README.md](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/README.md) |

## 1차 범위

> 이 섹션이 본문보다 우선합니다.

- **만든다:** 
- **만들지 않는다:** (P1 #이슈번호)

## 한 줄 요약
<!-- 이 작업이 끝나면 무엇이 되는지 한 문장으로 -->


## 쉽게 이해하기
- **흐름 1:** 
- **흐름 2:** 
- **꼭 지킬 규칙**
  1. 
  2. 

## 백엔드 확인 (프론트 시작 전)
<!-- 프론트 작업일 때만. 백엔드 작업이면 이 섹션을 지우세요. -->

#이슈번호가 머지된 뒤, 아래를 **PR 본문과 코드**에서 확인하고 타입·호출을 맞춘다. 설계와 다르게 구현된 부분이 있으면 PR 기준을 따른다.

| 확인할 것 | 어디서 | 프론트에 미치는 영향 |
|---|---|---|
|  |  |  |

## 관련 설계 문서
- 기능: 
- 완료 기준: [prd.md 5장](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/prd_V3.md#5-완료-기준) AC-
- 화면: 
- API: 
- 규칙: [conventions.md](https://github.com/Sonice-lab/mybot-studio/blob/dev/docs/conventions_V2.md)

## 구현 항목
- 

## 구현 단계
1. 
2. 
3. 

## 테스트 항목
- 

## 완료 조건
- [ ] 
- [ ] 

## 선행 · 연결
- 선행: #이슈번호
- 연결: 
