# 005. 로컬 인프라 Docker Compose 구성

## 배경

`user-service`는 사용자와 키워드를 MySQL에 저장하고, refresh token 상태를 Redis에 저장한다.
`collector-service`는 수집 뉴스와 수집 실행 기록을 MongoDB에 저장한다.
`notification-service`와 `notification-worker`는 Redis, MongoDB, Kafka를 사용한다.
애플리케이션 설정은 `MYSQL_*`, `REDIS_*`, `MONGO_*` 환경변수를 통해 인프라에 접속하도록 준비되어 있지만, 프로젝트 안에 실행 방법이 없으면 로컬 개발 환경을 재현하기 어렵다.

Kachi는 여러 인프라 컴포넌트를 사용할 수 있지만, 로컬 개발 인프라는 구현된 기능이 실제로 필요로 하는 범위만 제공한다.
notification 모듈이 Kafka 기반 dispatch/outbox/worker 흐름으로 확장되면서 로컬 개발 인프라에는 Kafka도 포함한다.

## 결정

프로젝트에는 user-service 실행에 필요한 MySQL/Redis, collector-service와 notification 실행에 필요한 MongoDB, notification dispatch 흐름에 필요한 Kafka, story-service에 필요한 TEI·Qdrant, 관측성 stack의 Docker Compose를 둔다.

```text
infra/docker-compose.yml
infra/docker-compose.mysql.yml
infra/docker-compose.redis.yml
infra/docker-compose.mongo.yml
infra/docker-compose.kafka.yml
infra/docker-compose.tei.yml
infra/docker-compose.qdrant.yml
infra/docker-compose.observability.yml
```

`scripts/infra.sh`가 이 파일을 모두 한 compose 명령에 합치고 `.env.<profile>`과 `.env`를 읽은 뒤 대상 서비스만 띄우거나 멈춘다. 실행 명령은 README 6장에 있다.

노출 범위와 credential은 다음과 같다.

- 호스트에 publish하는 포트 10개(MySQL `3306`, Redis `6379`, MongoDB `27017`, Kafka `9092`, Qdrant `6333`·`6334`, TEI 임베딩 `8090`, TEI 판정기 `8091`, Prometheus `9094`, Grafana `3000`)는 모두 `127.0.0.1`에 묶는다. 포트 번호 변수(`MYSQL_PORT` 등)는 그대로 두고 바인드 주소는 env로 열지 않는다.
- Redis는 `REDIS_PASSWORD`를 필수로 받아 `--requirepass`로 뜬다.
- MySQL의 `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD`는 기본값이 없는 필수 값이다.
- Grafana 관리자 계정은 `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD`에서 받고 익명 접근을 끈다.
- Grafana의 경보 contact point 주소 `GRAFANA_ALERT_SLACK_WEBHOOK_URL`과 `secret_key`(`GF_SECURITY_SECRET_KEY`)로 넘기는 `GRAFANA_SECRET_KEY`는 기본값이 없는 필수 값이다. 경보 규칙과 contact point는 ADR 019가 정한다.
- Prometheus는 자체 인증을 두지 않는다. 접속 경로는 loopback publish와 `obs-network`뿐이다.
- 필수 값 검사는 compose 보간(`${VAR:?}`)이 아니라 각 컨테이너의 기동 명령이 한다. 값이 비면 컨테이너가 변수 이름을 stderr에 쓰고 종료한다.
- MongoDB, Kafka, Qdrant, TEI는 인증이 없고 loopback에만 publish한다. 네 컴포넌트의 인증은 미구현이다.
- 서비스 7개의 HTTP listener는 `local` 프로파일에서 `server.address: 127.0.0.1`로 loopback에 묶는다. user-service의 `/api/v1/internal/**`는 인증 없이 열려 있고 채널 바인딩 조회가 복호화한 주소를 돌려주므로, 같은 호스트의 서비스만 부를 수 있어야 한다(ADR 026의 전제).

`docker-compose.yml`에는 프로젝트 공통 요소를 둔다.

- Compose project name
- 애플리케이션 인프라 network
- 관측성 network
- MySQL volume
- Redis volume
- MongoDB volume
- Kafka volume
- Prometheus volume
- Grafana volume

관측성 stack도 같은 project로 둔다.
`docker-compose.observability.yml`이 자체 project name을 선언하면 volume과 network에 다른 prefix가 붙고
`docker compose -p kachi ps`에 잡히지 않아, 로컬 인프라를 한 단위로 조회하거나 정리할 수 없다.
대신 network는 `app-network`와 `obs-network`로 나눠 관측성 트래픽 경로는 분리한다.

`docker-compose.mysql.yml`에는 MySQL 서비스만 둔다.

```yaml
services:
  mysql:
    image: mysql:8.0
    container_name: kachi-mysql
    environment:
      MYSQL_ROOT_PASSWORD: ${MYSQL_ROOT_PASSWORD:-}
      MYSQL_DATABASE: ${MYSQL_DATABASE:-kachi}
      MYSQL_USER: ${MYSQL_USER:-rgunny}
      MYSQL_PASSWORD: ${MYSQL_PASSWORD:-}
    ports:
      - "127.0.0.1:${MYSQL_PORT:-3306}:3306"
    volumes:
      - mysql-data:/var/lib/mysql
    networks:
      - app-network
    healthcheck:
      test: ["CMD", "mysqladmin", "ping", "-h", "localhost"]
```

기동 명령은 `MYSQL_ROOT_PASSWORD`나 `MYSQL_PASSWORD`가 비면 `<변수 이름> is required`를 stderr에 쓰고 종료한다. 두 값이 있으면 `--character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci`로 mysqld를 띄운다.

`docker-compose.redis.yml`에는 Redis 서비스만 둔다.

```yaml
services:
  redis:
    image: redis:7-alpine
    container_name: kachi-redis
    environment:
      REDIS_PASSWORD: ${REDIS_PASSWORD:-}
      REDISCLI_AUTH: ${REDIS_PASSWORD:-}
    ports:
      - "127.0.0.1:${REDIS_PORT:-6379}:6379"
    volumes:
      - redis-data:/data
    networks:
      - app-network
```

기동 명령은 `REDIS_PASSWORD`가 비면 `REDIS_PASSWORD is required`를 stderr에 쓰고 종료한다. 값이 있으면 `redis-server --appendonly yes --requirepass <값>`을 `exec`로 실행해 PID 1을 넘긴다.

`docker-compose.mongo.yml`에는 MongoDB 서비스만 둔다.
notification의 multi-document transaction 검증을 위해 MongoDB는 standalone이 아니라 단일 노드 replica set으로 실행한다.

```yaml
services:
  mongo:
    image: mongo:7.0
    container_name: kachi-mongo
    command: ["mongod", "--replSet", "${MONGO_REPLICA_SET:-rs0}", "--bind_ip_all"]
    environment:
      MONGO_INITDB_DATABASE: ${MONGO_DATABASE:-kachi_collector}
      TZ: Asia/Seoul
    ports:
      - "127.0.0.1:${MONGO_PORT:-27017}:27017"
    volumes:
      - mongo-data:/data/db
    networks:
      - app-network
    healthcheck:
      test:
        [
          "CMD",
          "mongosh",
          "--quiet",
          "--eval",
          "try { rs.status().ok } catch (e) { rs.initiate({_id: '${MONGO_REPLICA_SET:-rs0}', members: [{ _id: 0, host: 'localhost:27017' }] }).ok }"
        ]
```

MongoDB command 의미와 이유:

| 설정 | 의미 | 이유 |
| --- | --- | --- |
| `mongod` | MongoDB server process 실행 | Docker container의 main process로 MongoDB server를 직접 실행한다. |
| `--replSet ${MONGO_REPLICA_SET:-rs0}` | replica set 이름을 지정해 mongod를 replica set 모드로 실행 | MongoDB multi-document transaction은 standalone에서 동작하지 않으므로 로컬도 replica set topology로 맞춘다. |
| `--bind_ip_all` | 컨테이너 안의 모든 network interface에서 접속 허용 | 포트 publish와 Docker network 접속이 모두 컨테이너의 network interface로 들어온다. 호스트 쪽 노출 범위는 `127.0.0.1` publish가 정한다. |

`--replSet`만으로 replica set이 바로 초기화되지는 않는다.
healthcheck는 `rs.status()`로 초기화 여부를 확인하고, 아직 초기화되지 않았으면 단일 멤버 replica set을 `rs.initiate(...)`로 만든다.
현재 로컬 개발은 애플리케이션을 host에서 실행하는 방식을 기준으로 하므로 replica set member host는 `localhost:27017`로 둔다.
운영 환경에서는 이 command를 그대로 쓰기보다 MongoDB config file, Atlas, Kubernetes Operator, Helm chart, VM/systemd, IaC 등으로 replica set을 구성한다.
현재 설정은 운영 topology 전체를 재현하기 위한 것이 아니라 로컬에서도 transaction 전제를 검증하기 위한 최소 구성이다.

`docker-compose.kafka.yml`에는 Kafka 서비스만 둔다.

```yaml
services:
  kafka:
    image: apache/kafka:3.9.1
    container_name: kachi-kafka
    ports:
      - "127.0.0.1:${KAFKA_PORT:-9092}:9092"
    volumes:
      - kafka-data:/var/lib/kafka/data
    networks:
      - app-network
```

Qdrant, TEI, Prometheus의 `ports`도 같은 `127.0.0.1:` 접두어를 쓴다. `docker-compose.observability.yml`의 Grafana는 관리자 계정을 env에서 받는다.

```yaml
services:
  grafana:
    image: grafana/grafana:11.4.0
    container_name: kachi-grafana
    networks: [obs-network]
    environment:
      GF_SECURITY_ADMIN_USER: ${GRAFANA_ADMIN_USER:-}
      GF_SECURITY_ADMIN_PASSWORD: ${GRAFANA_ADMIN_PASSWORD:-}
      GF_SECURITY_SECRET_KEY: ${GRAFANA_SECRET_KEY:-}
      GRAFANA_ALERT_SLACK_WEBHOOK_URL: ${GRAFANA_ALERT_SLACK_WEBHOOK_URL:-}
      GF_AUTH_ANONYMOUS_ENABLED: "false"
      GF_USERS_ALLOW_SIGN_UP: "false"
    ports:
      - "127.0.0.1:3000:3000"
```

기동 명령은 `GRAFANA_ADMIN_USER`, `GRAFANA_ADMIN_PASSWORD`, `GRAFANA_SECRET_KEY`, `GRAFANA_ALERT_SLACK_WEBHOOK_URL` 중 하나가 비면 `<변수 이름> is required`를 stderr에 쓰고 종료한다.

## 이유

### 구현 단계에 맞춰 필요한 인프라만 추가

초기에는 사용자/키워드 저장소인 MySQL, refresh token 저장소인 Redis, 뉴스/수집 실행 저장소인 MongoDB만 필요했다.
notification 모듈은 요청 접수 후 outbox를 통해 `notification.dispatch`를 발행하고 worker가 이를 consume하는 구조이므로 Kafka가 로컬 필수 인프라가 된다.

따라서 Kafka는 notification-service/worker adapter를 구현하는 시점에 `docker-compose.kafka.yml`로 분리 추가한다.
Kafka가 필요 없는 user/collector 개발에서는 `scripts/infra.sh`의 대상(`user`, `collector`)이 Kafka를 고르지 않는다.

### 공통 compose와 서비스 compose 분리

공통 compose에는 project name, network, volume을 두고 컴포넌트마다 서비스 compose 파일 하나를 둔다.
`scripts/infra.sh`는 모든 파일을 한 compose 명령에 합치고 대상 서비스 이름만 골라 실행하므로, 필요한 인프라만 띄울 수 있다.
다른 인프라가 필요해지면 `docker-compose.{component}.yml`을 추가하고 `scripts/infra.sh`의 파일 목록에 더한다.

### `mysql:8.0`

MySQL은 user-service의 JPA 저장소 실행을 위한 로컬 관계형 DB로 사용한다.

MySQL 8.0은 현재 사용하는 `com.mysql:mysql-connector-j`와 호환되고, UUID 문자열 컬럼과 일반 B-tree 인덱스 사용에 충분하다.
버전 차이로 인한 SQL dialect, collation, 인증 방식 차이를 줄이기 위해 로컬 기본 이미지는 명시적으로 `mysql:8.0`으로 고정한다.

### `MYSQL_*` 기본값과 필수 값

compose에는 credential이 아닌 값에만 기본값을 둔다.

| 환경변수 | 기본값 | 이유 |
| --- | --- | --- |
| `MYSQL_DATABASE` | `kachi` | user-service 기본 데이터베이스 |
| `MYSQL_USER` | `rgunny` | user-service 접속 계정 |
| `MYSQL_PASSWORD` | 없음(필수) | user-service 접속 계정의 비밀번호 |
| `MYSQL_ROOT_PASSWORD` | 없음(필수) | 컨테이너 초기화용 root 비밀번호 |
| `MYSQL_PORT` | `3306` | MySQL 표준 포트 |

저장소에 커밋한 비밀번호는 저장소를 읽는 누구나 아는 값이라 인증 구실을 하지 못하므로, 두 비밀번호는 프로파일과 무관하게 env로 받는다.
MySQL 공식 이미지는 빈 volume을 초기화할 때만 root 비밀번호를 요구하고, 그 뒤에는 env가 비어도 기존 volume으로 뜬다. 그래서 기동 명령이 volume 상태와 무관하게 두 값을 검사한다.
비밀번호는 첫 초기화 때 volume에 저장되므로, env의 값을 바꾸면 volume을 지우고 다시 초기화해야 새 값이 적용된다.

### 설정 파일 분리

`application.yaml`에는 환경변수 기반 필수 설정 구조를 둔다.
운영 또는 CI에서 값이 누락되면 애플리케이션 기동 시점에 바로 드러나게 하기 위함이다.

`application-local.yaml`에는 credential이 아닌 로컬 기본값을 둔다.
MySQL, Redis, MongoDB, Kafka의 접속 주소와 OAuth2 callback처럼 로컬에서 반복 실행해야 하는 값은 기본값을 제공한다.
따라서 `REDIS_HOST`, `REDIS_PORT`, `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DATABASE`, `MYSQL_USER`, `MONGO_HOST`, `MONGO_PORT`, `MONGO_DATABASE`, `KAFKA_BOOTSTRAP_SERVERS`의 로컬 기본값은 `application-local.yaml`에만 둔다.

credential은 `local` 프로파일에서도 기본값 없이 env에서 읽고, 값이 없으면 애플리케이션이 기동에 실패한다.

- user-service는 `spring.datasource.password: ${MYSQL_PASSWORD}`, `kachi.jwt.secret: ${KACHI_JWT_SECRET}`, `kachi.user.binding.encryption-key: ${KACHI_USER_BINDING_KEY}`를 읽는다.
- user-service, notification-service, notification-worker는 `spring.data.redis.password: ${REDIS_PASSWORD}`를 읽는다.

커밋된 JWT 서명 키로는 누구나 유효한 access token을 만들 수 있고, 커밋된 바인딩 키로는 DB의 채널 주소 암호문을 누구나 복호화할 수 있다.

### `ddl-auto`

로컬 프로필도 `spring.jpa.hibernate.ddl-auto=validate`를 사용한다.
초기에는 손타이핑하며 빠르게 확인하기 위해 local에서 `update`를 사용했지만, MySQL 인프라와 JPA adapter 통합 테스트를 붙인 뒤부터는 schema를 migration 파일로 명시한다.

기본 설정과 로컬 설정을 모두 `validate`로 둔다.
Hibernate가 임의로 schema를 변경하지 않고, entity와 migration schema가 어긋나면 애플리케이션 기동 시점에 드러나게 하기 위함이다.

schema 생성과 변경은 Flyway migration 파일로 관리한다.

### UTF-8 설정

MySQL server character set은 `utf8mb4`, collation은 `utf8mb4_unicode_ci`로 둔다.
키워드와 닉네임에는 한글, 영문, 숫자뿐 아니라 이모지나 다국어 문자가 들어올 수 있으므로 4 byte Unicode까지 저장 가능한 설정을 기본값으로 둔다.

### init.sql 미사용

현재는 `MYSQL_DATABASE` 하나만 필요하다.
MySQL 공식 이미지가 `MYSQL_DATABASE` 값을 기준으로 초기 데이터베이스를 생성하므로 별도 `init.sql`을 두지 않는다.

추가 서비스용 데이터베이스나 초기 권한 부여가 필요해지는 시점에 `infra/config/mysql/init.sql`을 도입한다.

### `redis:7-alpine`

Redis 7은 현재 refresh token 저장소 요구사항인 TTL, key 존재 확인, Lua script 실행을 충분히 지원한다.
`alpine` 이미지는 로컬 개발용으로 가볍고 시작이 빠르다.

### `REDIS_PORT:-6379`

기본값은 Redis 표준 포트인 `6379`로 둔다.
다만 로컬 머신에 이미 Redis가 떠 있거나 다른 프로젝트가 같은 포트를 사용하면 `REDIS_PORT` 환경변수로 변경할 수 있게 한다.

### Redis 인증

Redis에는 user-service의 refresh token과 notification-worker의 수신 주소 캐시(webhook URL, chat id)가 평문으로 있다.
인증이 없으면 포트에 접속한 프로세스가 token을 읽거나 지우고 캐시된 주소를 바꿔 쓸 수 있으므로 `--requirepass`로 인증을 요구한다.
비밀번호는 기동 인자로만 받고 volume(AOF)에 저장되지 않아, env의 값을 바꾸면 컨테이너를 다시 띄우는 것으로 적용된다.

### publish 주소 `127.0.0.1`

포트를 `0.0.0.0`에 publish하면 같은 네트워크의 다른 기기도 접속한다.
서비스는 호스트에서 `localhost`로 인프라에 접속하고, Prometheus는 컨테이너에서 `host.docker.internal`로 나가 서비스를 scrape하므로 loopback 밖에서 받을 연결이 없다.
바인드 주소를 env로 열면 env 파일 한 줄로 인증 없는 MongoDB, Kafka, Qdrant, TEI가 네트워크에 열리므로 compose 파일에 고정한다.

Prometheus의 scrape는 Docker Desktop에서만 성립한다. Docker Desktop의 `host.docker.internal`은 호스트의 loopback으로 이어지지만, Linux Docker Engine의 `host-gateway`는 bridge 주소라 `127.0.0.1`에 묶인 서비스에 닿지 않는다.

### Grafana 관리자 계정과 익명 접근

Grafana는 `GF_SECURITY_ADMIN_USER`, `GF_SECURITY_ADMIN_PASSWORD`가 비면 `admin/admin`으로 초기화하므로, compose 보간이 아니라 기동 명령에서 빈 값을 막는다.
익명 Viewer는 계정 없이 대시보드와 그 패널이 질의한 metric을 보므로 끈다.
관리자 비밀번호는 첫 초기화 때 volume의 DB에 저장되어, env의 값을 바꾸면 volume을 지우고 다시 초기화해야 새 값이 적용된다.

Prometheus는 자체 인증을 두지 않아 같은 호스트의 프로세스는 metric을 인증 없이 조회한다. Grafana는 `obs-network`의 `http://prometheus:9090`으로 접속한다.

### Grafana `secret_key`

Grafana는 DB에 저장하는 secret을 `secret_key`로 암호화하고, contact point의 Slack webhook 주소가 그 secret에 든다.
`secret_key`를 설정하지 않으면 Grafana 배포본에 공개된 기본 키가 쓰여, volume의 DB를 읽은 누구나 webhook 주소를 복호화한다. 그래서 `GRAFANA_SECRET_KEY`를 기본값 없는 필수 값으로 받는다.
키를 처음 넣거나 바꾸면 기존 volume의 암호문을 복호화하지 못하므로 Grafana volume을 지우고 다시 초기화한다. 실행 명령은 [user-intervention.md](../user-intervention.md) 1번에 있다.

### 필수 값 검사는 컨테이너 기동 명령에서

`scripts/infra.sh`는 모든 compose 파일을 한 명령에 합쳐 쓴다.
compose 보간 `${VAR:?}`는 합친 파일 전체를 해석할 때 실패하므로, 값이 없으면 그 변수와 무관한 대상의 `stop`·`reset`까지 실패한다.
그래서 compose는 `${VAR:-}`로 빈 값을 넘기고, 그 값을 쓰는 컨테이너의 기동 명령이 검사해 종료한다.

### `mongo:7.0`

MongoDB는 collector-service의 뉴스와 수집 실행 기록 저장소로 사용한다.

뉴스 원문 URL hash, provider별 수집 결과, 매칭 키워드 목록처럼 문서 단위로 함께 저장하고 조회하는 데이터가 많기 때문에 초기 collector 저장소는 MongoDB로 둔다.

로컬 기본 이미지는 `mongo:7.0`으로 고정한다.
Spring Data MongoDB reactive adapter와 Testcontainers MongoDB 테스트 기준에 맞춰 UUID representation은 `standard`로 사용한다.

MongoDB multi-document transaction은 replica set 또는 sharded cluster에서만 동작한다.
notification의 `Notification + NotificationOutbox` 같은 저장 경계를 실제로 검증하기 위해 로컬 MongoDB도 단일 노드 replica set으로 실행한다.
sharding은 현재 데이터 규모와 운영 복잡도를 고려해 도입하지 않고, 별도 후속 작업으로 검토한다.

### `MONGO_*` 기본값

로컬 compose에는 다음 기본값을 둔다.

| 환경변수 | 기본값 | 이유 |
| --- | --- | --- |
| `MONGO_HOST` | `localhost` | 로컬 collector-service 접속 host |
| `MONGO_PORT` | `27017` | MongoDB 표준 포트 |
| `MONGO_DATABASE` | `kachi_collector` | collector-service 기본 데이터베이스 |
| `MONGO_REPLICA_SET` | `rs0` | 로컬 MongoDB 단일 노드 replica set 이름 |

### `apache/kafka:3.9.1`

Kafka는 notification-service가 `notification.dispatch`를 발행하고 notification-worker가 consume하는 로컬 메시지 broker로 사용한다.

로컬 개발에서는 Zookeeper 없는 KRaft 단일 broker 구성을 사용한다.
운영 다중 broker 복제 구성을 재현하기 위한 목적이 아니라, producer/consumer/retry topic 계약을 로컬에서 확인하기 위한 최소 구성이다.

### `KAFKA_*` 기본값

로컬 compose에는 다음 기본값을 둔다.

| 환경변수 | 기본값 | 이유 |
| --- | --- | --- |
| `KAFKA_HOST` | `localhost` | 로컬 Kafka 접속 host |
| `KAFKA_PORT` | `9092` | Kafka 표준 client port |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Spring Kafka bootstrap servers |

### Volume 사용

Redis 데이터는 컨테이너 재시작 후에도 유지되도록 named volume에 저장한다.
refresh token은 TTL이 있는 데이터라 영구 보존 대상은 아니지만, 로컬에서 컨테이너 재시작만으로 모든 로그인 상태가 사라지는 것을 피할 수 있다.

MySQL 데이터도 컨테이너 재시작 후 유지되도록 named volume에 저장한다.
사용자와 키워드는 로컬 개발 중 반복 확인해야 하는 영속 데이터이므로 컨테이너 재시작만으로 사라지지 않는 편이 좋다.

MongoDB 데이터도 컨테이너 재시작 후 유지되도록 named volume에 저장한다.

Kafka 데이터도 컨테이너 재시작 후 유지되도록 named volume에 저장한다.
로컬 topic과 consumer offset을 유지하면 service/worker 재기동 시 retry, DLT, offset 처리 흐름을 반복 확인하기 쉽다.

Compose 파일 안의 volume key는 `mysql-data`, `redis-data`, `mongo-data`, `kafka-data`로 둔다.
이름은 인프라 컴포넌트와 리소스 성격을 함께 드러내는 `{component}-{resource}` 형식을 따른다.

실제 Docker volume 이름은 Compose project name을 통해 `kachi_mysql-data`, `kachi_redis-data`, `kachi_mongo-data`, `kachi_kafka-data`로 생성된다.
프로젝트 prefix는 Compose에 맡기고, 서비스별 compose 파일에서는 논리 이름만 관리한다.

따라서 로컬 인프라 리소스 이름은 다음 기준을 따른다.

```text
{component}-{resource}
```

예:

```text
redis-data
mysql-data
mongo-data
kafka-data
app-network
```

### AOF 활성화

`redis-server --appendonly yes`로 AOF를 활성화한다.
로컬 개발에서도 Redis 재시작 시 refresh token key가 유지되는 편이 인증 흐름 테스트에 편하다.

다만 refresh token은 TTL을 가진 인증 보조 데이터이므로, 운영 환경에서는 장애 복구 정책과 보안 정책에 맞춰 persistence 수준을 다시 검토해야 한다.

### Healthcheck

MySQL은 `mysqladmin ping`, Redis는 `redis-cli ping`, MongoDB는 `mongosh` 기반 replica set status/init healthcheck를 둔다.
Redis의 `redis-cli`는 컨테이너 env `REDISCLI_AUTH`로 인증해 비밀번호를 명령 인자에 드러내지 않는다. `redis-cli ping`은 `NOAUTH` 응답에도 exit 0이므로 응답이 `PONG`일 때만 통과한다.
로컬에서 컨테이너가 떠 있는지 Docker 상태만으로 빠르게 확인할 수 있고, 나중에 의존 서비스가 늘어날 때 readiness 판단 근거로 확장할 수 있다.

### Resource limit 미적용

현재 compose는 로컬 개발용 최소 구성이라 resource limit은 두지 않는다.

Docker Compose의 `deploy.resources`는 일반 `docker compose up` 로컬 실행에서 기대한 방식으로 강제되지 않는 경우가 있고, 현재 단계에서는 설정 복잡도 대비 이득이 작다.
운영 배포나 CI 리소스 제한이 필요해지는 시점에 별도 프로파일 또는 배포 설정에서 다룬다.

## 결과

- MySQL이 필요한 user-service JPA 저장소를 로컬에서 재현할 수 있다.
- Redis가 필요한 user-service refresh token 저장소를 로컬에서 재현할 수 있다.
- MongoDB가 필요한 collector-service 저장소를 로컬에서 재현할 수 있다.
- 현재 구현 범위에 필요한 인프라만 실행한다.
- 인프라가 publish한 포트와 서비스의 HTTP 포트는 같은 호스트에서만 접속할 수 있다.
- MySQL, Redis, Grafana 컨테이너와 user-service, notification-service, notification-worker는 필수 credential이 없으면 기동하지 않는다.
- 인프라가 늘어날 때 공통 compose에 network/volume을 추가하고, 서비스별 compose를 조합하는 방식으로 확장한다.
- Docker Compose는 로컬 개발 편의용이며 운영 배포 설정과 동일하다고 보지 않는다.
