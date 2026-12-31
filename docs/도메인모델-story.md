# Story 컨텍스트 도메인 모델

story-service의 도메인 모델이다. collector가 발행한 기사를 같은 사건 단위의 story로 조립하고,
기사의 소속과 판정 기록을 정본으로 갖는다.
공통 관례는 [도메인모델.md](도메인모델.md)를 따른다.

기사 사실(제목·발췌문·URL 등)의 정본은 collector다. 이 컨텍스트의 기사는 임베딩 입력과 재처리를 위한 사본이다.

## story 애그리거트

### 스토리(Story)

_Aggregate Root_

#### 속성(Attributes)

- `id`: `StoryId` story 식별자. 첫 기사가 배정받은 id를 그대로 쓴다
- `status`: `StoryStatus` OPEN·CLOSED
- `centroid`: `Embedding` 구성 기사 임베딩의 산술 평균. 정규화하지 않는다
- `articleCount`: 구성 기사 수
- `keywords`: `Set<StoryKeyword>` 구성 기사 `matchedKeywords`의 합집합. 라우팅 속성이다
- `openedAt`: 연 시각
- `lastArticleAt`: 구성 기사 중 가장 늦은 발행 시각. 닫힘 판정 기준이다
- `closedAt`: 닫힌 시각. CLOSED에서만 존재한다
- `parentStoryId`: 닫힌 story의 후속으로 열렸을 때 그 계보
- `mergedInto`: 병합으로 흡수됐을 때 살아남은 story
- `noMergeWith`: `Set<StoryId>` 자동 분리로 갈라진 상대 story. 병합 job이 합치지 않는 쌍이다
- `autoSplitDisabled`: 운영자가 병합한 story인지. true면 분리 요청을 거절한다
- `version`: 전이마다 1 오르는 CAS 기준

#### 행위(Behaviors)

- `static open(first, now, parentStoryId?)`: 첫 기사로 story를 연다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `attach(article, now)`: 기사 한 건을 붙인다. centroid 증분 갱신, keywords 합집합, `lastArticleAt` 갱신
- `close(now)`: 닫는다
- `mergeInto(target, now)` / `absorb(other, now)`: 병합의 두 쪽. 흡수된 쪽은 CLOSED가 되고 `mergedInto`를 남긴다
- `recompose(articles, now)`: 분리 뒤 구성 기사 전체에서 파생 상태를 다시 계산한다
- `recomposeAfterAutoSplit(articles, counterpart, now)`: 자동 분리의 양쪽이 쓰는 전이. `recompose`에 더해 상대 story를 `noMergeWith`에 넣는다
- `absorbByOperator(other, now)`: 운영자 병합. `absorb`에 더해 `autoSplitDisabled`를 남긴다
- `mergeBlockedWith(other, survivorIds)`: 둘 중 한쪽이라도 상대를 `noMergeWith`에 갖는지. `survivorIds`는 흡수된 story의 id에서 `mergedInto`를 끝까지 따라간 story의 id로 가는 대응이다
- `acceptsMore(maxArticles)`: 병합 대상이 될 수 있는지. OPEN이고 상한 아래여야 한다

#### 규칙(Rules)

- 불변이며 전이 메서드는 version을 하나 올린 새 인스턴스를 반환한다.
- 저장소는 직전 version을 조건으로 쓴다(CAS).
- 전이는 OPEN에서만 가능하다. CLOSED는 종단 상태다.
- 닫힌 뒤 온 같은 사건의 기사는 새 story가 되어 `parentStoryId`로 이어진다.
- `attach`·`absorb`는 centroid의 임베딩 모델이 같아야 한다.
- `mergedInto`는 CLOSED에서만, `closedAt`은 CLOSED와 함께만 존재한다.
- 자기 자신을 흡수하거나 자기 자신의 후속일 수 없다.
- 흡수한 story는 흡수된 story의 `noMergeWith`와 `autoSplitDisabled`를 물려받는다.
- 운영자 병합은 그 쌍을 `noMergeWith`에서 지우고 `autoSplitDisabled`를 남긴다.
- 자기 자신을 `noMergeWith`에 둘 수 없다.
- `noMergeWith`의 상대가 다른 story에 흡수됐으면 `mergedInto`를 끝까지 따라간 story가 금지 상대다.

### 스토리 식별자(StoryId)

_Value Object_

- `value`: story 식별 UUID (v7)
- `newId()` / `of()`

### 스토리 상태(StoryStatus)

_Enum_

- `OPEN`: 기사를 받을 수 있다. 후보 색인에 벡터가 있다
- `CLOSED`: 종단. 닫힘(48h 무기사)·병합·분리 원본 소멸로 진입하며 색인에서 빠진다

### 스토리 키워드(StoryKeyword)

_Value Object_

- `value`: canonicalKey. story에 붙는 라우팅 속성이다
- `of()`: trim 정규화. 빈 값 불가

## 기사 사본 애그리거트

### 기사 사본(StoryArticle)

_Aggregate Root_

#### 속성(Attributes)

- `newsId`: `NewsId` collector가 준 기사 식별자. unique
- `title`, `excerpt`, `url`: 기사 값의 사본
- `source`: `ArticleSource`, `language`: `ArticleLanguage`
- `publishedAt`, `collectedAt`: 시각
- `matchedKeywords`: `List<StoryKeyword>` 기사에 매칭된 키워드
- `embedding`: `Embedding` 이 기사의 벡터. 단위 벡터다. 재임베딩 없이 분리·재구축에 쓴다
- `storyId`: `StoryId` 소속. 이 컨텍스트가 정본인 값이다
- `decision`: `LinkDecision` 붙인 시점의 판정 기록
- `attachedAt`: 붙인 시각

#### 행위(Behaviors)

- `static create(...)`: 조립 판정 직후 생성한다
- `static restore(...)`: 저장소 snapshot을 복원한다
- `reassign(storyId)`: 병합·분리로 소속을 옮긴다. 판정 기록은 그대로다

#### 규칙(Rules)

- 사본이므로 제목·발췌문·URL은 non-blank만 요구하고 collector의 정규화 규칙을 되풀이하지 않는다.
- `matchedKeywords`는 하나 이상이다.
- `decision`은 붙인 시점의 기록이다. 생성 시점에는 merged 판정의 후보 story와 소속이 같아야 하지만, 병합·분리의 `reassign` 뒤에는 소속과 갈라지는 것이 정상이라 복원은 이를 검증하지 않는다.

### 기사 식별자(NewsId)

_Value Object_

- `value`: 기사 식별 UUID. collector의 것을 그대로 받는다
- `of()`

### 기사 출처(ArticleSource)

_Enum_

- `GOOGLE`, `NAVER`, `FINNHUB`. collector-contract의 enum을 경계에서 `when`으로 짝지어 받는다

### 기사 언어(ArticleLanguage)

_Value Object_

- `value`: ISO 639 기본 부호(`ko`, `en`). 지역이 붙은 값은 앞부분만 남긴다
- `of()`: 영문 2~3자가 아니면 거부한다

### 임베딩 텍스트(EmbeddingText)

_Value Object_

- `value`: `"title\nexcerpt"`. 임베딩과 judge에 넣는 텍스트 규칙을 한 곳에 둔다
- `of(title, excerpt)`: 둘 다 non-blank, trim 후 결합

### 판정 기록(LinkDecision)

_Sealed_

기사 한 건을 어느 story에 붙일지 정한 판정의 기록이다. `merged`·`candidateStoryId`·`similarity`가 공통 계약이다.
경우마다 데이터가 달라 enum이 아니라 sealed 타입이다.

- `AutoMergedLinkDecision(storyId, similarity)`: 그 story의 최근 기사 5건, 검색이 돌려준 기사와의 최대 코사인이 θ_high 이상이라 judge 없이 붙였다
- `JudgedLinkDecision(candidateStoryId, similarity, judge, judgeScore, merged)`: 회색 구간에서 judge가 정했다. 거부(merged=false)면 새 story에 남는다
- `NewStoryLinkDecision(candidateStoryId?, similarity?)`: 새 story를 열었다. 최고 후보와 점수를 남겨 미탐 분석에 쓴다

코사인 유사도는 -1과 1 사이, 판정 점수는 0과 1 사이다.

### 분리 판정(AutoSplitDecision)

_Value Object_

분리 요청 하나에 대한 판정이다. 요청된 newsId는 빠짐없이 옮길 집합이나 사유별 거절 집합 중 한 곳에 든다.

- `movedNewsIds`: 새 story로 옮길 기사. 비어 있으면 나누지 않는다
- `rejectedNewsIds`: `Map<SplitRejectionReason, Set<NewsId>>` 사유별 거절 기사
- `static decide(story, articles, requestedNewsIds, thetaHigh)`: 아래 순서로 판정한다

판정 순서는 다음과 같다.

1. story가 흡수됐으면 요청 전부가 `STORY_MERGED`다.
2. story가 닫혔으면 요청 전부가 `STORY_CLOSED`다.
3. 요청 가운데 그 story의 기사가 아닌 것은 `NOT_IN_STORY`다. 남은 요청 기사로 아래를 본다.
4. `autoSplitDisabled`면 `AUTO_SPLIT_DISABLED`다.
5. 남은 요청 기사가 story의 기사 전부면 `ALL_ARTICLES`다.
6. 요청 기사들과 남는 기사들의 기사 쌍 평균 코사인이 θ_high 이상이면 `TOO_SIMILAR`이고, 미만이면 옮긴다.

### 분리 거절 사유(SplitRejectionReason)

_Enum_

- `TOO_SIMILAR`: 요청 기사들과 남는 기사들의 기사 쌍 평균 코사인이 θ_high 이상이다
- `ALL_ARTICLES`: 요청이 story의 기사 전부다
- `AUTO_SPLIT_DISABLED`: 운영자가 병합한 story다
- `STORY_CLOSED`: story가 닫혔다
- `STORY_MERGED`: story가 다른 story에 흡수됐다
- `NOT_IN_STORY`: 그 기사가 요청의 story에 없다

## 임베딩과 judge

### 임베딩(Embedding)

_Value Object_

- `model`: `EmbeddingModel`, `values`: 벡터. 차원은 모델이 정한다
- `cosine(other)`: 코사인 유사도. 같은 모델끼리만. 부동소수 오차로 범위를 벗어난 값은 -1과 1로 자른다
- `meanPairCosine(other)`: 두 묶음 사이 벡터 쌍 코사인의 산술 평균. 두 평균 임베딩의 내적으로 계산하고, 묶음의 벡터는 단위 벡터여야 한다
- `meanWith(other, weight, otherWeight)`: 가중 평균. centroid 증분 갱신과 병합에 쓴다
- `static meanOf(embeddings)`: 산술 평균. 분리 뒤 centroid와 분리 판정이 함께 쓴다. 빈 목록은 실패한다
- 벡터와 모델이 한 타입에 있어, 다른 모델의 벡터를 평균하는 실수를 타입이 막는다

### 임베딩 모델(EmbeddingModel)

_Enum_

- `BGE_M3`: code `bge-m3`, 1024차원
- 정체(code·modelId·차원)는 enum이, 주소·시간은 yaml이 정한다
- `ofCode`는 모르는 코드면 실패한다

### 판정기(StoryJudge)

_Enum_

- `BGE_RERANKER_V2_M3`: cross-encoder
- `THRESHOLD_ONLY`: judge 없이 검색 점수를 그대로 판정 점수로 쓴다. "코사인만" 구성이 설정 한 줄로 재현된다

## outbox 애그리거트

### 스토리 outbox(StoryOutbox)

_Aggregate Root_

- 발행해야 할 story 이벤트 1건과 그 발행 상태. `eventType`·`eventKey`·`partitionKey`·`payload`(생성 시점에 계약 JSON으로 고정)·`status`·`retryCount`·`nextRetryAt`·`claim` 등
- 전이: PENDING -> PUBLISHING(claim) -> PUBLISHED | DEAD, PUBLISHING -> PENDING(재시도), DEAD -> PENDING(운영자 복구). 늦은 결과는 저장소의 claim CAS가 거른다
- 재시도 횟수에 상한이 없다. 다시 보내도 실패가 그대로인 행만 DEAD가 된다
- 발행할 행은 이벤트 종류마다 따로 읽는다. 다시 시도할 실패가 나온 종류의 남은 행은 다음 tick으로 넘어가고, 다른 종류는 그대로 발행된다

### 발행 소유권(StoryOutboxClaim)

_Value Object_

- `claimedBy`, `claimedAt`. PUBLISHING 상태에서만 존재한다

### outbox 식별자(StoryOutboxId) · 상태(StoryOutboxStatus) · 이벤트 종류(StoryOutboxEventType)

- `StoryOutboxId`: UUID v7
- `StoryOutboxStatus`: `PENDING`, `PUBLISHING`, `PUBLISHED`, `DEAD`
- `StoryOutboxEventType`: `ARTICLE_ATTACHED`, `MERGED`, `SPLIT`, `SPLIT_REJECTED`

### 재시도 정책(StoryOutboxRetryPolicy)

_Value Object_

- `baseDelay`, `maxDelay`, `multiplier`, `jitterRatio`
- `backoff(attempts)`: 지수 backoff를 `maxDelay`에서 자른 뒤 ±jitter를 더한 대기 시간

## 실패 모델

실패는 귀속(attribution)과 지속(transient) 두 축으로 분류한다. TEI와 Qdrant는 프로토콜이 달라 코드 표를 따로 둔다.

### 추론 실패(InferenceFailure)

- `code`: `InferenceFailureCode`(귀속·transient 내장), `target`: `InferenceTarget`(`EMBEDDING`·`JUDGE`), `message`, `statusCode?`
- INPUT 귀속(400·413·422)은 기사 결함으로 DLT, 나머지는 재시도 대상이다
- 임베딩 서버가 단위 벡터가 아닌 값을 주면 추론 실패이고 재시도 대상이다

### 후보 색인 실패(CandidateIndexFailure)

- `code`: `CandidateIndexFailureCode`(gRPC status code에서 매핑, 귀속·transient 내장)
- 색인은 MongoDB 저장이 끝난 뒤 쓴다. 쓰기가 실패한 기사는 다시 처리할 때 저장된 임베딩으로 색인만 다시 쓴다
- 색인 실패는 전부 재시도 대상이다. 색인은 파생 캐시라 유실돼도 재구축으로 돌아온다
