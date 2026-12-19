# 009. 외부 뉴스 provider 연동 기준

## 배경

`collector-service`는 사용자 관심 키워드를 기준으로 외부 뉴스 provider를 호출한다.

초기 구현에는 다음 provider가 있다.

- Google News RSS
- Naver Search API 뉴스 검색
- Finnhub Company News

각 provider는 인증 방식, 검색 파라미터, 응답 형식, rate limit, 데이터 성격이 다르다.
이 차이를 application/domain 계층에 노출하면 수집 유스케이스가 provider별 구현 세부사항에 오염된다.

## 결정

> 현행: collector-service/README.md

외부 뉴스 provider는 모두 `NewsProviderPort` 구현체로 연결한다.

```text
CollectNewsService
  -> NewsProviderPort
      -> GoogleNewsRssProvider
      -> NaverNewsSearchProvider
      -> FinnhubNewsProvider
```

Provider별 HTTP client는 전용 `WebClient` bean으로 분리한다.
각 provider는 별도 properties를 가진다.

```text
kachi.collector.providers.google
kachi.collector.providers.naver
kachi.collector.providers.finnhub
```

Google News RSS는 API key가 없으므로 기본 활성화한다.
Naver와 Finnhub는 credential이 필요하므로 기본 비활성화한다.

| Provider | 기본 enabled | 인증 | 비고 |
| --- | --- | --- | --- |
| Google News RSS | `true` | 없음 | 초기 수집 흐름 검증용으로 사용 |
| Naver Search API | `true` | `X-Naver-Client-Id`, `X-Naver-Client-Secret` | credential이 비면 기동 실패 |
| Finnhub Company News | `true` | `X-Finnhub-Token` | keyword를 company symbol로 해석 |

Credential이 필요한 provider는 enabled 상태에서 credential이 비어 있으면 애플리케이션 기동 시점에 실패시킨다.
기본값은 세 provider 모두 `enabled=true`다. 수집기가 소스를 끄고 도는 것이 기본이면 로컬 전체 기동에서 파이프라인이 반쪽으로 돈다.
credential이 없는 환경은 test 프로필처럼 그 provider를 명시적으로 끈다.

Provider 응답은 adapter 안에서 `CollectedArticle`로 변환한다.

```text
provider response DTO
  -> CollectedArticle(source, title, url, publishedAt)
```

제목과 URL이 비어 있는 항목은 adapter에서 제외한다.
날짜를 파싱할 수 없거나 제공하지 않는 경우 해당 기사 `publishedAt`만 `null`로 둔다.

## 이유

### 전용 WebClient

Provider마다 base URL, endpoint path, timeout, max body size, 인증 header가 다르다.

하나의 공용 WebClient를 공유하면 설정이 섞이고, 특정 provider의 장애나 성능 특성을 분리해서 조정하기 어렵다.
따라서 provider별 WebClient bean을 두고 `@Qualifier`로 주입 대상을 명시한다.

### Credential provider 기본 비활성화

Naver와 Finnhub는 credential이 없으면 모든 호출이 실패한다.
기본 enabled를 `true`로 두면 로컬 실행, CI context load, credential 없는 배포 검증이 provider 설정 오류로 깨진다.

따라서 credential provider는 명시적으로 켠 경우에만 bean을 생성한다.

```yaml
kachi:
  collector:
    providers:
      naver:
        enabled: false
      finnhub:
        enabled: false
```

### Provider별 데이터 성격 유지

Google/Naver는 검색어 기반 뉴스 검색에 가깝다.
Finnhub Company News는 회사 symbol 기반 뉴스 조회다.

같은 `NewsProviderPort`로 연결하되, keyword 해석의 차이는 adapter 문서와 설정에 명시한다.
현재 Finnhub provider는 collector keyword를 company symbol로 보고 대문자로 정규화해 요청한다.

### 실패 사유는 adapter가 분류한다

provider adapter는 호출과 응답 해석에서 난 예외를 `NewsProviderException`으로 바꿔 던진다.
예외는 `ProviderFailureReason` 하나를 갖는다.
`CollectNewsService`는 그 사유를 수집 실행에 기록하고 WARN 로그를 남긴다. 이 예외가 아닌 실패는 `UNKNOWN`이다.

| 조건 | 사유 |
| --- | --- |
| 원인에 connect·read·write·response timeout이 있다 | `TIMEOUT` |
| 응답 status 429 | `RATE_LIMITED` |
| 그 밖의 4xx | `CLIENT_ERROR` |
| 5xx | `SERVER_ERROR` |
| 본문을 JSON·XML로 읽지 못했거나, 크기 상한을 넘었거나, 오류가 아닌 status 응답의 Content-Type을 지원하지 않는다 | `INVALID_RESPONSE` |
| 연결 실패, 응답 수신 중 연결 끊김 | `NETWORK_ERROR` |
| 위에 없는 예외 | `UNKNOWN` |

- 판정은 위에서 아래 순서다. 200 응답의 본문을 받다가 난 timeout은 status가 아니라 원인으로 `TIMEOUT`이 된다.
- application 계층은 WebClient와 Netty의 예외 타입을 모른다. 분류는 `adapter/outbound/news`의 `NewsProviderFailureClassifier`가 한다.
- 사유는 수집 실행 기록, 로그, provider health API의 실패 응답(502, 응답 메시지에 실패 코드)에 쓴다.
- 사유에 따른 재시도는 없다.

## 결과

- application/domain 계층은 외부 provider의 HTTP 계약을 알지 않는다.
- provider 추가 시 `Properties`, `Config`, `Provider`, DTO, 단위 테스트를 같은 구조로 추가한다.
- credential이 없는 환경에서도 기본 collector-service context load가 가능하다.
- credential provider를 켰는데 설정이 비어 있으면 기동 시점에 명확히 실패한다.
- provider별 timeout과 max body size를 독립적으로 조정할 수 있다.

## 제외한 것

현재는 provider별 retry, 서킷 브레이커, rate limit backoff를 구현하지 않는다.
kachi 프로젝트 전체 파이프라인 구성 이후 개별 서비스별 고도화 단계에서 진행한다.
외부 provider 호출 정책이 실제 운영 데이터로 확인되면 다음 항목을 별도 결정으로 추가한다.

- provider별 retry 조건
- 429 대응 scheduler interval 또는 backoff
- provider별 서킷 브레이커
- provider 응답 품질 평가와 우선순위
